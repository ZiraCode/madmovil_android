package com.ziracode.madmovil.domain

/**
 * "Every N minutes" from [fromMin] to [toMin], in minutes since midnight of
 * the service day: they may pass 24 h (GTFS 25:00 = 01:00 the next day).
 */
data class FrequencyBand(val fromMin: Int, val toMin: Int, val headwayMin: Int)

/**
 * Approximate headways of one set of days. [days] holds the days it runs,
 * 0 = Monday … 6 = Sunday, in order.
 */
data class FrequencyPattern(val days: List<Int>, val bands: List<FrequencyBand>)

/** Approximate frequencies (metro without official timetables). Pure. */
object Frequencies {

    /** GTFS "HH:MM" (hours may pass 23) → minutes; null if broken. */
    fun parseTime(text: String): Int? {
        val parts = text.trim().split(':')
        if (parts.size < 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h < 0 || m !in 0..59) return null
        return h * 60 + m
    }

    /** Minutes of the service day → "HH:MM" on the clock (25:00 → 01:00). */
    fun clock(minutes: Int): String {
        val m = ((minutes % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        return "%02d:%02d".format(m / 60, m % 60)
    }

    /**
     * Pattern from the API's `days` (Monday..Sunday, 1 = runs) and raw
     * bands. Broken bands are dropped; touching bands with the same
     * headway become one (07:00–07:30 and 07:30–09:30 every 4 min →
     * 07:00–09:30). null when nothing usable is left.
     */
    fun pattern(days: List<Int>, bands: List<Triple<String, String, Int>>): FrequencyPattern? {
        val dayIndexes = days.take(7).mapIndexedNotNull { i, v -> if (v == 1) i else null }
        if (dayIndexes.isEmpty()) return null
        val parsed = bands.mapNotNull { (from, to, headway) ->
            val f = parseTime(from) ?: return@mapNotNull null
            val t = parseTime(to) ?: return@mapNotNull null
            if (t <= f || headway <= 0) null else FrequencyBand(f, t, headway)
        }
        val merged = merge(parsed)
        return if (merged.isEmpty()) null else FrequencyPattern(dayIndexes, merged)
    }

    /** Joins neighbours that touch and share the headway; keeps the order. */
    fun merge(bands: List<FrequencyBand>): List<FrequencyBand> {
        val out = ArrayList<FrequencyBand>(bands.size)
        for (band in bands) {
            val last = out.lastOrNull()
            if (last != null && last.toMin == band.fromMin && last.headwayMin == band.headwayMin) {
                out[out.lastIndex] = last.copy(toMin = band.toMin)
            } else {
                out += band
            }
        }
        return out
    }

    /** Runs of consecutive days: [0,1,2,3,5] → [0..3, 5..5]. */
    fun dayRuns(days: List<Int>): List<IntRange> {
        val runs = ArrayList<IntRange>()
        for (d in days.sorted()) {
            val last = runs.lastOrNull()
            if (last != null && d == last.last + 1) runs[runs.lastIndex] = last.first..d else runs += d..d
        }
        return runs
    }

    private const val MINUTES_PER_DAY = 24 * 60
}
