package com.ziracode.madmovil.domain

/**
 * A stop of one of the two API families. EMT and CRTM codes can collide
 * (68 short CRTM codes are also EMT stop ids), so the family always travels
 * with the code. CRTM codes are kept RAW: `07301` is not `7301`.
 */
sealed class StopRef {
    abstract val code: String

    data class Emt(override val code: String) : StopRef()
    data class Crtm(override val code: String) : StopRef()

    /** Id used by the web favourites format: CRTM codes carry the `crtm:` prefix. */
    val favoriteId: String
        get() = when (this) {
            is Emt -> code
            is Crtm -> "$CRTM_PREFIX$code"
        }

    companion object {
        const val CRTM_PREFIX = "crtm:"

        fun fromFavoriteId(id: String): StopRef =
            if (id.startsWith(CRTM_PREFIX)) Crtm(id.removePrefix(CRTM_PREFIX)) else Emt(id)
    }
}
