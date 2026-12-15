package com.ziracode.madmovil.alert

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ziracode.madmovil.appGraph
import com.ziracode.madmovil.data.AlertStore
import com.ziracode.madmovil.data.StopsRepository
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.domain.AlertStep
import com.ziracode.madmovil.domain.AlertTracker
import com.ziracode.madmovil.domain.ArrivalAlert
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Follows the vehicles the user asked about (at most [AlertTracker.MAX_ACTIVE])
 * with the app closed and the screen off: asks the board every 30 s like the
 * stop screen, keeps a countdown notification and rings at the threshold.
 * Foreground service of type specialUse ("tracking an arrival the user asked
 * for"); stops by itself when the last alert ends, after 60 minutes at most.
 *
 * A partial wake lock keeps the 30 s timer honest with the screen off (the
 * CPU would sleep through it); it never outlives the alerts.
 */
class ArrivalAlertService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val trackers = mutableMapOf<Int, Job>()

    private lateinit var store: AlertStore
    private lateinit var stops: StopsRepository
    private lateinit var notifier: AlertNotifier

    private var wakeLock: PowerManager.WakeLock? = null

    /** Alert whose notification is the foreground one. */
    private var foregroundId: Int? = null

    override fun onCreate() {
        super.onCreate()
        store = appGraph.alerts
        stops = appGraph.stops
        notifier = AlertNotifier(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val canceled = if (intent?.action == ACTION_CANCEL) intent.getIntExtra(EXTRA_ID, -1) else null
        if (canceled != null) {
            store.remove(canceled)
            trackers.remove(canceled)?.cancel()
        }
        // ACTION_SYNC, a cancel, or a restart by the system (null intent): match the store.
        sync(restarted = intent == null)
        canceled?.let(notifier::cancelOngoing)
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun sync(restarted: Boolean = false) {
        val alerts = store.active()
        (trackers.keys - alerts.map { it.id }.toSet()).forEach { trackers.remove(it)?.cancel() }
        if (alerts.isEmpty()) {
            stopAll()
            return
        }
        if (!promote(alerts.first())) {
            // Android 12+ may refuse to come back to the foreground after a kill.
            if (restarted) alerts.forEach { notifier.restartFailed(it); store.remove(it.id) }
            stopAll()
            return
        }
        alerts.drop(1).forEach { notifier.update(it) }
        acquireWakeLock()
        alerts.forEach { alert ->
            if (alert.id !in trackers) trackers[alert.id] = scope.launch { track(alert) }
        }
    }

    /** Makes [alert]'s notification the foreground one; false if the system refuses. */
    private fun promote(alert: ArrivalAlert): Boolean {
        val previous = foregroundId
        try {
            ServiceCompat.startForeground(
                this,
                alert.id,
                notifier.ongoing(alert),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                },
            )
        } catch (_: IllegalStateException) {
            return false
        } catch (_: SecurityException) {
            return false
        }
        foregroundId = alert.id
        // The old foreground notification stays posted after the switch: drop it if its alert is gone.
        if (previous != null && previous != alert.id && store.active().none { it.id == previous }) {
            notifier.cancelOngoing(previous)
        }
        return true
    }

    private suspend fun track(start: ArrivalAlert) {
        var alert = start
        while (true) {
            val result = stops.board(alert.stop)
            val now = Instant.now()
            val arrivals = (result as? ApiResult.Success)?.data?.arrivals
            when (val step = AlertTracker.step(alert, arrivals, now)) {
                is AlertStep.Track -> {
                    if (step.alert != alert) {
                        alert = step.alert
                        store.update(alert)
                        if (foregroundId == alert.id) promote(alert) else notifier.update(alert)
                    }
                }
                else -> {
                    notifier.finished(step, now)
                    finish(alert.id)
                    return
                }
            }
            val notBefore = when (result) {
                is ApiResult.RateLimited -> result.retryAt
                is ApiResult.Unavailable -> result.retryAt
                else -> null
            }
            delay(AlertTracker.nextCheck(alert, Instant.now(), notBefore).toMillis())
        }
    }

    private fun finish(id: Int) {
        trackers.remove(id)
        store.remove(id)
        sync()
        notifier.cancelOngoing(id)
    }

    private fun stopAll() {
        foregroundId = null
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** (Re)arms the lock for the maximum life of an alert, counted from the newest one. */
    private fun acquireWakeLock() {
        val lock = wakeLock ?: (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "madmovil:arrival-alert")
            .apply { setReferenceCounted(false) }
            .also { wakeLock = it }
        lock.acquire(AlertTracker.MAX_DURATION.toMillis())
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    companion object {
        const val ACTION_SYNC = "com.ziracode.madmovil.alert.SYNC"
        const val ACTION_CANCEL = "com.ziracode.madmovil.alert.CANCEL"
        const val EXTRA_ID = "id"

        /** Starts (or wakes) the service after the store changed. Call from a visible screen. */
        fun sync(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ArrivalAlertService::class.java).setAction(ACTION_SYNC),
            )
        }

        fun cancel(context: Context, id: Int) {
            context.startService(
                Intent(context, ArrivalAlertService::class.java).setAction(ACTION_CANCEL).putExtra(EXTRA_ID, id),
            )
        }
    }
}
