package com.ziracode.madmovil.domain

/** Transport networks served by api.madmovil.es. */
enum class Network {
    EMT,
    URBAN,
    INTERURBAN,
    LIGHT_RAIL,
    METRO,
    CERCANIAS,
    UNKNOWN;

    companion object {
        /** Maps the `network` field of the API (`emt|interurban|urban|ml|metro|cercanias`). */
        fun fromApi(value: String?): Network = when (value) {
            "emt" -> EMT
            "urban" -> URBAN
            "interurban" -> INTERURBAN
            "ml" -> LIGHT_RAIL
            "metro" -> METRO
            "cercanias" -> CERCANIAS
            else -> UNKNOWN
        }

        /**
         * Network of a CRTM routeId by its prefix, as /crtm/lines publishes them:
         * `8__151___` interurban, `9__1__013_` urban, `4__2___` metro,
         * `10__ML1___` light rail, `10T_C1` Cercanías.
         */
        fun fromRouteId(routeId: String?): Network {
            val prefix = routeId?.substringBefore('_', missingDelimiterValue = "") ?: return UNKNOWN
            return when (prefix) {
                "4" -> METRO
                "10T" -> CERCANIAS
                "8" -> INTERURBAN
                "9" -> URBAN
                "10" -> LIGHT_RAIL
                else -> UNKNOWN
            }
        }

        /** Network of a CRTM stop code: `r_` Cercanías, `4_` metro, `10_` light rail, digits = bus. */
        fun fromCrtmStopCode(code: String): Network = when {
            code.startsWith("r_") -> CERCANIAS
            code.startsWith("4_") -> METRO
            code.startsWith("10_") -> LIGHT_RAIL
            else -> UNKNOWN
        }
    }
}
