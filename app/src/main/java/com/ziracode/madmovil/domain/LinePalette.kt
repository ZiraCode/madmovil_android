package com.ziracode.madmovil.domain

/**
 * Official line colours from the line catalogues (/lines for EMT,
 * /crtm/lines for the rest), indexed for the chips. Colours are 0xRRGGBB.
 *
 * EMT labels come in several spellings: `27` in arrivals, `014/2` (leading
 * zeros + direction suffix) in stop lists. [emtKey] resolves them like the
 * web does: the base before `/`, exact first (`001` is a real line), then
 * without leading zeros. CRTM labels repeat across networks ('1' is metro
 * line 1 and many town buses), so they are keyed by network; a label with
 * two different colours in the same network is left to the network tone.
 */
class LinePalette private constructor(
    private val emt: Map<String, Int>,
    private val crtm: Map<String, Int>,
) {

    fun colorFor(label: String, network: Network): Int? = when (network) {
        Network.EMT -> emtKey(label, emt.keys)?.let(emt::get)
        else -> crtm[crtmKey(network, label)]
    }

    val isEmpty: Boolean get() = emt.isEmpty() && crtm.isEmpty()

    data class EmtLine(val label: String, val color: String?)
    data class CrtmLine(val network: Network, val label: String, val color: String?)

    companion object {
        val EMPTY = LinePalette(emptyMap(), emptyMap())

        fun build(emtLines: List<EmtLine>, crtmLines: List<CrtmLine>): LinePalette {
            val emt = emtLines.mapNotNull { line -> parseHex(line.color)?.let { line.label to it } }.toMap()
            val crtm = mutableMapOf<String, Int>()
            val ambiguous = mutableSetOf<String>()
            for (line in crtmLines) {
                val color = parseHex(line.color) ?: continue
                val key = crtmKey(line.network, line.label)
                val previous = crtm.putIfAbsent(key, color)
                if (previous != null && previous != color) ambiguous += key
            }
            ambiguous.forEach(crtm::remove)
            return LinePalette(emt, crtm)
        }

        /** The catalogue label an EMT label refers to, or null if unknown. */
        fun emtKey(label: String, known: Set<String>): String? {
            val base = label.substringBefore('/')
            if (base in known) return base
            val stripped = base.trimStart('0')
            return stripped.takeIf { it.isNotEmpty() && it != base && it in known }
        }

        /** How an EMT label is shown: `014/2` → `14`, `001` stays `001`, `N24` stays. */
        fun emtDisplayLabel(label: String, known: Set<String>): String =
            emtKey(label, known) ?: label.substringBefore('/').let { base ->
                if (base.length > 1 && base.all(Char::isDigit)) base.trimStart('0').ifEmpty { base } else base
            }

        private fun crtmKey(network: Network, label: String) = "${network.name}|$label"

        /** `RRGGBB` (no `#`) → int; null if missing or malformed. */
        fun parseHex(hex: String?): Int? =
            hex?.removePrefix("#")?.takeIf { it.length == 6 }?.toIntOrNull(16)
    }

    /** Known EMT labels, for [emtDisplayLabel]. */
    val emtLabels: Set<String> get() = emt.keys
}
