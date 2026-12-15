package com.ziracode.madmovil.alert

import android.content.Context
import android.view.LayoutInflater
import androidx.core.view.isVisible
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.ziracode.madmovil.R
import com.ziracode.madmovil.databinding.SheetAlertBinding
import com.ziracode.madmovil.domain.AlertTracker
import com.ziracode.madmovil.domain.Arrival
import com.ziracode.madmovil.domain.ArrivalAlert
import com.ziracode.madmovil.domain.LinePalette
import com.ziracode.madmovil.ui.common.Display
import java.time.Instant

/**
 * Bottom sheet of a board row: pick how many minutes before to be told, or
 * see and cancel the alert already set for that vehicle.
 */
object AlertSheet {

    fun show(
        context: Context,
        arrival: Arrival,
        palette: LinePalette,
        existing: ArrivalAlert?,
        activeCount: Int,
        lastThreshold: Int?,
        onStart: (thresholdMin: Int) -> Unit,
        onCancel: (ArrivalAlert) -> Unit,
    ) {
        val dialog = BottomSheetDialog(context)
        val b = SheetAlertBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(b.root)
        val now = Instant.now()

        Display.paintLineChip(b.lineChip, arrival.line, arrival.network, palette)
        val destination = arrival.destination ?: context.getString(R.string.no_destination)
        b.summary.text = context.getString(R.string.stop_result_subtitle, destination, Display.timeLeft(context, arrival, now))
        b.summary.contentDescription = context.getString(
            R.string.stop_result_subtitle,
            context.getString(R.string.alert_title, arrival.line, destination),
            Display.timeLeftA11y(context, arrival, now),
        )

        if (existing != null) {
            b.body.text = context.resources.getQuantityString(R.plurals.alert_active, existing.thresholdMin, existing.thresholdMin)
            b.thresholds.isVisible = false
            b.primary.isVisible = false
            b.secondary.setText(R.string.alert_cancel)
            b.secondary.setOnClickListener {
                dialog.dismiss()
                onCancel(existing)
            }
            dialog.show()
            return
        }

        if (activeCount >= AlertTracker.MAX_ACTIVE) {
            b.body.text = context.resources.getQuantityString(R.plurals.alert_full, activeCount, activeCount)
            b.thresholds.isVisible = false
            b.primary.isVisible = false
            b.secondary.setText(android.R.string.ok)
            b.secondary.setOnClickListener { dialog.dismiss() }
            dialog.show()
            return
        }

        val minutesLeft = arrival.minutesUntil(now)
        val preferred = AlertTracker.preferredThreshold(minutesLeft, lastThreshold)
        AlertTracker.thresholdsFor(minutesLeft).forEach { minutes ->
            b.thresholds.addView(
                (LayoutInflater.from(context).inflate(R.layout.view_choice_chip, b.thresholds, false) as Chip).apply {
                    id = minutes
                    text = context.getString(R.string.alert_threshold, minutes)
                    contentDescription = context.resources.getQuantityString(R.plurals.alert_threshold_a11y, minutes, minutes)
                    isCheckable = true
                    isChecked = minutes == preferred
                },
            )
        }
        b.secondary.setOnClickListener { dialog.dismiss() }
        b.primary.setOnClickListener {
            val chosen = b.thresholds.checkedChipId.takeIf { it > 0 } ?: return@setOnClickListener
            dialog.dismiss()
            onStart(chosen)
        }
        dialog.show()
    }
}
