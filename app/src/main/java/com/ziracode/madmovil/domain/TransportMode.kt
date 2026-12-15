package com.ziracode.madmovil.domain

/** How a network moves people: decides the stop's icon. */
enum class TransportMode { BUS, METRO, TRAIN, TRAM;

    companion object {
        fun of(network: Network): TransportMode = when (network) {
            Network.METRO -> METRO
            Network.CERCANIAS -> TRAIN
            Network.LIGHT_RAIL -> TRAM
            Network.EMT, Network.URBAN, Network.INTERURBAN, Network.UNKNOWN -> BUS
        }
    }
}
