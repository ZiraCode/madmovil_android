package com.ziracode.madmovil.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import androidx.core.content.ContextCompat
import com.ziracode.madmovil.domain.LatLon
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Positions from the system LocationManager (no Google Play Services): one
 * when the user asks for stops near them, or a stream while a stop map is
 * on screen (only if permission was already given). Never stored: it only
 * travels as the lat/lon of a nearby query, and the stop map only draws it.
 */
class LocationSource(context: Context) {

    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    fun hasPermission(): Boolean = PERMISSIONS.any {
        ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED
    }

    fun isEnabled(): Boolean = providers().isNotEmpty()

    /** A recent last-known fix, or a fresh one (up to [TIMEOUT_MS]); null if none. */
    @SuppressLint("MissingPermission")
    suspend fun current(): LatLon? {
        if (!hasPermission()) return null
        val providers = providers()
        if (providers.isEmpty()) return null
        val now = System.currentTimeMillis()
        val lastKnown = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        if (lastKnown != null && now - lastKnown.time < FRESH_MS) return lastKnown.toLatLon()

        val fresh = withTimeoutOrNull(TIMEOUT_MS) { requestOne(providers.first()) }
        return (fresh ?: lastKnown?.takeIf { now - it.time < STALE_OK_MS })?.toLatLon()
    }

    /**
     * Positions while collected (a stop map on screen): a recent last-known fix
     * first, then every few seconds from every provider allowed. Fixes vaguer
     * than [maxAccuracyM] are dropped (an approximate location would put you in
     * the wrong street), and a vaguer fix never replaces a sharper recent one.
     * Updates stop as soon as the collector goes away. Nothing leaves the phone.
     */
    @SuppressLint("MissingPermission")
    fun updates(maxAccuracyM: Float): Flow<LatLon> = callbackFlow {
        val providers = providers()
        if (!hasPermission() || providers.isEmpty()) {
            close()
            return@callbackFlow
        }
        var last: Location? = null
        fun offer(location: Location) {
            if (!location.hasAccuracy() || location.accuracy > maxAccuracyM) return
            val prev = last
            if (prev != null && location.time < prev.time) return
            if (prev != null && location.accuracy > prev.accuracy * 1.5f && location.time - prev.time < KEEP_SHARP_MS) return
            last = location
            trySend(location.toLatLon())
        }
        val now = System.currentTimeMillis()
        providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .filter { now - it.time < FRESH_MS }
            .sortedBy { it.time }
            .forEach(::offer)
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) = offer(location)

            @Deprecated("Deprecated in API 29")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }
        providers.forEach {
            runCatching { manager.requestLocationUpdates(it, UPDATE_MS, UPDATE_M, listener, Looper.getMainLooper()) }
        }
        awaitClose { manager.removeUpdates(listener) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestOne(provider: String): Location? = suspendCancellableCoroutine { cont ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val signal = CancellationSignal()
            cont.invokeOnCancellation { signal.cancel() }
            manager.getCurrentLocation(provider, signal, appContext.mainExecutor) { location ->
                if (cont.isActive) cont.resume(location)
            }
        } else {
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    manager.removeUpdates(this)
                    if (cont.isActive) cont.resume(location)
                }

                @Deprecated("Deprecated in API 29")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) = Unit
            }
            cont.invokeOnCancellation { manager.removeUpdates(listener) }
            @Suppress("DEPRECATION")
            manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
        }
    }

    /** Network first (fast, enough for "near me"), then GPS. */
    private fun providers(): List<String> = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        .filter { it != LocationManager.GPS_PROVIDER || fineGranted() || it == LocationManager.NETWORK_PROVIDER }

    private fun fineGranted() = ContextCompat.checkSelfPermission(
        appContext,
        Manifest.permission.ACCESS_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED

    private fun Location.toLatLon() = LatLon(latitude, longitude)

    companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        private const val FRESH_MS = 2 * 60_000L
        private const val STALE_OK_MS = 30 * 60_000L
        private const val TIMEOUT_MS = 15_000L
        private const val UPDATE_MS = 5_000L
        private const val UPDATE_M = 5f
        private const val KEEP_SHARP_MS = 30_000L
    }
}
