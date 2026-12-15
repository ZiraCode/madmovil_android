package com.ziracode.madmovil.ui.common

import android.content.Context
import android.content.res.ColorStateList
import android.widget.TextView
import com.ziracode.madmovil.R
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.domain.Arrival
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.domain.LineColors
import com.ziracode.madmovil.domain.LinePalette
import com.ziracode.madmovil.domain.Network
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Small display helpers shared by screens. */
object Display {

    /** Transport times are always Madrid times, whatever the phone's time zone. */
    private val MADRID: ZoneId = ZoneId.of("Europe/Madrid")
    private val CLOCK = DateTimeFormatter.ofPattern("HH:mm").withZone(MADRID)
    private val CLOCK_SECONDS = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(MADRID)

    fun clock(instant: Instant): String = CLOCK.format(instant)

    /** Place name as people write it (sources often send capitals). */
    fun place(text: String): String = com.ziracode.madmovil.domain.Names.tidy(text)

    fun clockWithSeconds(instant: Instant): String = CLOCK_SECONDS.format(instant)

    /** "May 2026" / "mayo de 2026", in the app's language. */
    fun month(context: Context, date: java.time.LocalDate): String {
        val locale = androidx.core.os.ConfigurationCompat.getLocales(context.resources.configuration)[0]
            ?: java.util.Locale.getDefault()
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMMyyyy")
        // java.text, not java.time: month names from the system on Android 7 too.
        val calendar = java.util.GregorianCalendar(date.year, date.monthValue - 1, date.dayOfMonth)
        return java.text.SimpleDateFormat(pattern, locale).format(calendar.time)
    }

    /** "1 January 2027" / "1 de enero de 2027", in the app's language. */
    fun date(context: Context, date: java.time.LocalDate): String {
        val locale = androidx.core.os.ConfigurationCompat.getLocales(context.resources.configuration)[0]
            ?: java.util.Locale.getDefault()
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "dMMMMyyyy")
        val calendar = java.util.GregorianCalendar(date.year, date.monthValue - 1, date.dayOfMonth)
        return java.text.SimpleDateFormat(pattern, locale).format(calendar.time)
    }

    /** Today in Madrid: prices change on Madrid dates, whatever the phone's time zone. */
    fun madridToday(): java.time.LocalDate = java.time.LocalDate.now(MADRID)

    /** "€1.50" / "1,50 €": euros in the format of the app's language. */
    fun price(context: Context, cents: Int): String {
        val locale = androidx.core.os.ConfigurationCompat.getLocales(context.resources.configuration)[0]
            ?: java.util.Locale.getDefault()
        val format = java.text.NumberFormat.getCurrencyInstance(locale)
        format.currency = java.util.Currency.getInstance("EUR")
        format.minimumFractionDigits = 2
        format.maximumFractionDigits = 2
        return format.format(cents / 100.0)
    }

    /** A price or a range ("1,50 €–2,00 €"). */
    fun priceRange(context: Context, minCents: Int, maxCents: Int?): String =
        if (maxCents == null || maxCents <= minCents) {
            price(context, minCents)
        } else {
            context.getString(R.string.fare_range, price(context, minCents), price(context, maxCents))
        }

    /** Stop header: "Single €1.50", "Single €1.50–€2.00" or "Single from €1.50". */
    fun stopFare(context: Context, fare: com.ziracode.madmovil.domain.StopFare): String =
        if (fare.several) {
            context.getString(R.string.fare_single_from, price(context, fare.minCents))
        } else {
            context.getString(R.string.fare_single, priceRange(context, fare.minCents, fare.maxCents))
        }

    fun networkName(context: Context, network: Network): String = context.getString(
        when (network) {
            Network.EMT -> R.string.network_emt
            Network.URBAN -> R.string.network_urban
            Network.INTERURBAN -> R.string.network_interurban
            Network.LIGHT_RAIL -> R.string.network_light_rail
            Network.METRO -> R.string.network_metro
            Network.CERCANIAS -> R.string.network_cercanias
            Network.UNKNOWN -> R.string.network_crtm
        },
    )

    /** Network name, with "CRTM" when unknown (bus stops of the Consorcio). */
    fun networkNameOrCrtm(context: Context, network: Network): String =
        if (network == Network.UNKNOWN) context.getString(R.string.network_crtm) else networkName(context, network)

    /** Family of a stop for its subtitle: "EMT bus", "Metro"... */
    fun stopFamily(context: Context, stop: StopRef): String = when (stop) {
        is StopRef.Emt -> networkName(context, Network.EMT)
        is StopRef.Crtm -> networkNameOrCrtm(context, Network.fromCrtmStopCode(stop.code))
    }

    /** "3 min", "Due", "+45 min", "Cancelled". */
    fun timeLeft(context: Context, arrival: Arrival, now: Instant): String {
        val minutes = arrival.minutesUntil(now)
        return when {
            arrival.canceled -> context.getString(R.string.canceled)
            arrival.beyondHorizon -> context.getString(R.string.beyond_horizon)
            minutes == 0L -> context.getString(R.string.arriving)
            else -> context.getString(R.string.minutes_short, minutes.toInt())
        }
    }

    /** Next time of a row, big: the number at full size, the unit smaller ("3 min"). */
    fun timeBig(context: Context, arrival: Arrival, now: Instant): CharSequence {
        val text = timeLeft(context, arrival, now)
        if (arrival.canceled || (!arrival.beyondHorizon && arrival.minutesUntil(now) == 0L)) return text
        val unit = text.indexOf(' ')
        if (unit < 0) return text
        return android.text.SpannableString(text).apply {
            setSpan(android.text.style.RelativeSizeSpan(UNIT_SCALE), unit, text.length, 0)
        }
    }

    /** The time after it, number only ("11", "+45", "Due"). */
    fun timeCompact(context: Context, arrival: Arrival, now: Instant): String {
        val minutes = arrival.minutesUntil(now)
        return when {
            arrival.canceled -> context.getString(R.string.canceled)
            arrival.beyondHorizon -> "+45"
            minutes == 0L -> context.getString(R.string.arriving)
            else -> minutes.toString()
        }
    }

    /** The same for TalkBack: "in 3 minutes". */
    fun timeLeftA11y(context: Context, arrival: Arrival, now: Instant): String {
        val minutes = arrival.minutesUntil(now)
        return when {
            arrival.canceled -> context.getString(R.string.canceled)
            arrival.beyondHorizon -> context.getString(R.string.beyond_horizon_a11y)
            minutes == 0L -> context.getString(R.string.arriving_a11y)
            else -> context.resources.getQuantityString(R.plurals.minutes_a11y, minutes.toInt(), minutes.toInt())
        }
    }

    /** Full problem text (stop screen, panels). */
    fun problemText(context: Context, problem: ApiResult.Failure): String = when (problem) {
        ApiResult.Offline -> context.getString(R.string.problem_offline)
        is ApiResult.RateLimited -> context.getString(R.string.problem_rate_limited, clock(problem.retryAt))
        is ApiResult.Unavailable -> context.getString(R.string.problem_unavailable, clock(problem.retryAt))
        is ApiResult.NotFound -> context.getString(R.string.problem_not_found)
        is ApiResult.ServerError -> context.getString(R.string.problem_server)
        is ApiResult.BadResponse -> context.getString(R.string.problem_bad_response)
    }

    /** Short problem text for a card that has no data: just "No data" unless it is offline or gone. */
    fun problemShort(context: Context, problem: ApiResult.Failure): String = when (problem) {
        ApiResult.Offline -> context.getString(R.string.problem_offline_short)
        is ApiResult.NotFound -> context.getString(R.string.problem_not_found)
        else -> context.getString(R.string.no_data)
    }

    /** Fills a chip row with line chips (deduplicated, at most [max] plus "+N"). */
    fun fillLineChips(group: android.view.ViewGroup, lines: List<String>, network: Network, palette: LinePalette, max: Int = 8) {
        val labels = lines.map { lineLabel(it, network, palette) }.distinct()
        group.removeAllViews()
        labels.take(max).forEach { group.addView(lineChipView(group, it, network, palette)) }
        if (labels.size > max) {
            group.addView(lineChipView(group, group.context.getString(R.string.more_lines, labels.size - max), Network.UNKNOWN, palette))
        }
    }

    /** Paints a line chip with its colour (catalogue first) and an accessible text colour. */
    fun paintLineChip(chip: TextView, label: String, network: Network, palette: LinePalette = LinePalette.EMPTY) {
        val colors = LineColors.chip(label, network, palette)
        chip.text = label
        chip.backgroundTintList = ColorStateList.valueOf(opaque(colors.background))
        chip.setTextColor(opaque(colors.text))
    }

    /** Line label as shown: EMT stop lists say `014/2` for line 14. */
    fun lineLabel(label: String, network: Network, palette: LinePalette): String =
        if (network == Network.EMT) LinePalette.emtDisplayLabel(label, palette.emtLabels) else label

    /** Small non-interactive line chip for chip rows (transfers, nearby stops). */
    fun lineChipView(parent: android.view.ViewGroup, label: String, network: Network, palette: LinePalette): TextView {
        val chip = android.view.LayoutInflater.from(parent.context)
            .inflate(R.layout.view_line_chip, parent, false) as TextView
        paintLineChip(chip, label, network, palette)
        return chip
    }

    private fun opaque(rgb: Int): Int = rgb or (0xFF shl 24)

    private const val UNIT_SCALE = 0.7f
}
