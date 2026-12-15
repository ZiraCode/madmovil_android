package com.ziracode.madmovil.ui.common

import android.content.res.ColorStateList
import android.widget.ImageView
import androidx.annotation.DrawableRes
import com.ziracode.madmovil.R
import com.ziracode.madmovil.domain.LineColors
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.domain.TransportMode

/** The icon of a stop: its mode of transport on its network's tone. */
object ModeIcon {

    @DrawableRes
    fun icon(network: Network): Int = when (TransportMode.of(network)) {
        TransportMode.BUS -> R.drawable.ic_mode_bus
        TransportMode.METRO -> R.drawable.ic_mode_metro
        TransportMode.TRAIN -> R.drawable.ic_mode_train
        TransportMode.TRAM -> R.drawable.ic_mode_tram
    }

    /** Paints a `view_mode_icon` box (glyph white or ink, whichever reads on the tone). */
    fun paint(view: ImageView, network: Network) {
        val colors = LineColors.accessible(LineColors.network(network))
        view.setImageResource(icon(network))
        view.backgroundTintList = ColorStateList.valueOf(colors.background or OPAQUE)
        view.imageTintList = ColorStateList.valueOf(colors.text or OPAQUE)
    }

    /**
     * Letter of a station network (M, ML, C), the same as on the map; null for
     * bus networks, which use the bus glyph. Our own sign, not an operator's logo.
     */
    fun letter(network: Network): String? = when (network) {
        Network.METRO -> "M"
        Network.CERCANIAS -> "C"
        Network.LIGHT_RAIL -> "ML"
        else -> null
    }

    /** Glyph only (small icons next to text), tinted by the caller. */
    fun paintGlyph(view: ImageView, network: Network) = view.setImageResource(icon(network))

    /**
     * Network of a stop for its icon. CRTM bus stops do not say whether they
     * are urban or interurban: [hint] (from its arrivals or the search) decides.
     */
    fun networkOf(stop: StopRef, hint: Network? = null): Network = when (stop) {
        is StopRef.Emt -> Network.EMT
        is StopRef.Crtm -> Network.fromCrtmStopCode(stop.code).takeIf { it != Network.UNKNOWN }
            ?: hint?.takeIf { it != Network.UNKNOWN }
            ?: Network.UNKNOWN
    }

    private const val OPAQUE = 0xFF shl 24
}
