package com.ziracode.madmovil.domain

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Colours of the line chips: the line colour when it is known, otherwise the
 * network tone, always with an accessible text colour (port of the web's
 * `contrast.ts` and `crtm.ts`). Colours are 0xRRGGBB ints.
 *
 * The official colour comes from the line catalogue ([LinePalette]); these
 * fallbacks, the same the web uses, cover the time before it loads and the
 * lines it does not know.
 */
object LineColors {

    data class Chip(val background: Int, val text: Int)

    /** Warm ink of the web (never pure black) and white. */
    const val INK = 0x1C1814
    const val WHITE = 0xFFFFFF

    private val LIGHT_RAIL = mapOf(
        "ML1" to 0x3A7DDA, "ML2" to 0xA60084, "ML3" to 0xED1C24, "ML4" to 0x7DB713,
    )

    /** Only usable when the context is known to be metro: '1'..'12' collide with town buses. */
    private val METRO = mapOf(
        "1" to 0x2DBEF0, "2" to 0xED1C24, "4" to 0xB65518, "5" to 0x8FD400,
        "6" to 0x98989B, "7" to 0xEE7518, "8" to 0xEC82B1, "9" to 0xA60084,
        "10" to 0x005AA9, "11" to 0x009B3A, "12" to 0xA49800, "R" to 0xFFFFFF,
    )

    private val CERCANIAS = mapOf(
        "C1" to 0x75B6E0, "C2" to 0x00943D, "C3" to 0x952585, "C4" to 0x2C2A86,
        "C4a" to 0x2C2A86, "C4b" to 0x2C2A86, "C5" to 0xFECB00, "C7" to 0xE5202A,
        "C8a" to 0x868584, "C8b" to 0x868584, "C9" to 0x915419, "C10" to 0xBCCF00,
    )

    /** Network tones: CRTM bus colours are uniform per network; EMT blue before /lines loads. */
    private val NETWORK = mapOf(
        Network.EMT to 0x0067B1,
        Network.URBAN to 0xE60003,
        Network.INTERURBAN to 0x8EBF42,
        Network.LIGHT_RAIL to 0x3A7DDA,
        Network.METRO to 0x005AA9,
        Network.CERCANIAS to 0xE5202A,
        Network.UNKNOWN to 0x6B6B6B,
    )

    /** The network's own tone (RGB), e.g. for its stops on a map. */
    fun network(network: Network): Int = NETWORK.getValue(network)

    /** Chip colours for a line label in a known network. */
    fun chip(label: String, network: Network, palette: LinePalette = LinePalette.EMPTY): Chip {
        val color = palette.colorFor(label, network)
            ?: LIGHT_RAIL[label]
            ?: CERCANIAS[label]
            ?: (if (network == Network.METRO) METRO[label] else null)
            ?: NETWORK.getValue(network)
        return accessible(color)
    }

    /**
     * White or ink text with at least 4.5:1 contrast. In the middle band where
     * neither passes, the background moves the least possible (1 % steps)
     * towards white (ink text) or black (white text).
     */
    fun accessible(color: Int): Chip {
        val y = luminance(color)
        val yInk = luminance(INK)
        if (ratio(1.0, y) >= 4.5) return Chip(color, WHITE)
        if (ratio(y, yInk) >= 4.5) return Chip(color, INK)
        for (step in 1..25) {
            val t = step / 100.0
            val lighter = mix(color, 255, t)
            if (ratio(luminance(lighter), yInk) >= 4.5) return Chip(lighter, INK)
            val darker = mix(color, 0, t)
            if (ratio(1.0, luminance(darker)) >= 4.5) return Chip(darker, WHITE)
        }
        return Chip(color, INK)
    }

    fun contrastRatio(a: Int, b: Int): Double = ratio(luminance(a), luminance(b))

    private fun channel(c: Int): Double {
        val v = c / 255.0
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Int): Double =
        0.2126 * channel(color shr 16 and 0xFF) +
            0.7152 * channel(color shr 8 and 0xFF) +
            0.0722 * channel(color and 0xFF)

    private fun ratio(a: Double, b: Double): Double = (max(a, b) + 0.05) / (min(a, b) + 0.05)

    private fun mix(color: Int, target: Int, t: Double): Int {
        fun f(c: Int) = (c + (target - c) * t).roundToInt()
        return (f(color shr 16 and 0xFF) shl 16) or (f(color shr 8 and 0xFF) shl 8) or f(color and 0xFF)
    }
}
