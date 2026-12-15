package com.ziracode.madmovil.ui.settings

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.core.content.getSystemService
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.ziracode.madmovil.R
import com.ziracode.madmovil.appGraph
import com.ziracode.madmovil.data.SyncError
import com.ziracode.madmovil.data.SyncStatus
import com.ziracode.madmovil.databinding.DialogSyncCodeBinding
import com.ziracode.madmovil.databinding.SectionSyncBinding
import com.ziracode.madmovil.domain.Vault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Favourites sync in Settings, with the web's encrypted vault: create a
 * code (after the anti-bot check), use a code from the web or another
 * phone, sync now, show the code again, forget it here or delete the copy.
 * Build it in onCreate (it registers the Turnstile result).
 */
class SyncSection(private val activity: SettingsActivity, slot: FrameLayout) {

    private val engine = activity.appGraph.sync
    private val b = SectionSyncBinding.inflate(LayoutInflater.from(activity), slot, true)

    /** A create/activate/delete in progress (the engine's own status covers syncs). */
    private val busy = MutableStateFlow(false)

    private val turnstile = activity.registerForActivityResult(TurnstileActivity.Contract()) { outcome ->
        when (outcome) {
            is TurnstileActivity.Outcome.Token -> create(outcome.value)
            is TurnstileActivity.Outcome.Failed -> if (outcome.reason != TurnstileActivity.ERROR_CANCELLED) {
                activity.snack(activity.getString(turnstileMessage(outcome.reason)))
            }
        }
    }

    init {
        b.createButton.setOnClickListener { turnstile.launch(Unit) }
        b.enterButton.setOnClickListener { askCode() }
        b.syncNowButton.setOnClickListener { engine.syncNow() }
        b.showCodeButton.setOnClickListener { engine.code?.let { showCode(it, justCreated = false) } }
        b.forgetButton.setOnClickListener { confirmForget() }
        b.deleteButton.setOnClickListener { confirmDelete() }

        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(engine.status, busy) { status, working -> status to working }
                    .collect { (status, working) -> render(status, working) }
            }
        }
    }

    private fun render(status: SyncStatus, working: Boolean) {
        b.setupGroup.isVisible = !status.active
        b.activeGroup.isVisible = status.active
        b.progress.isVisible = working || status.syncing
        listOf(b.createButton, b.enterButton, b.syncNowButton, b.forgetButton, b.deleteButton)
            .forEach { it.isEnabled = !working && !status.syncing }
        b.statusText.isVisible = status.active
        if (!status.active) return
        val last = status.lastSyncAt?.let {
            activity.getString(
                R.string.sync_last,
                DateUtils.formatDateTime(activity, it.toEpochMilli(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME),
            )
        } ?: activity.getString(R.string.sync_last_never)
        val parts = mutableListOf(activity.getString(R.string.sync_active), last)
        when {
            status.syncing -> parts += activity.getString(R.string.sync_syncing)
            status.error != null -> parts += activity.getString(R.string.sync_error_line, activity.getString(errorShort(status.error)))
        }
        b.statusText.text = parts.joinToString("\n")
    }

    private fun create(token: String) {
        activity.lifecycleScope.launch {
            busy.value = true
            val result = engine.create(token)
            busy.value = false
            result.fold(
                onSuccess = { showCode(it, justCreated = true) },
                onFailure = { e ->
                    val error = (e as? com.ziracode.madmovil.data.SyncEngine.SyncFailure)?.error ?: SyncError.ERROR
                    activity.snack(activity.getString(R.string.sync_create_failed, activity.getString(errorShort(error))))
                },
            )
        }
    }

    private fun askCode() {
        val d = DialogSyncCodeBinding.inflate(LayoutInflater.from(activity))
        d.message.setText(R.string.sync_enter_body)
        d.inputLayout.isVisible = true
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.sync_enter)
            .setView(d.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.sync_activate, null)
            .show()
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val code = Vault.normalize(d.input.text?.toString().orEmpty())
            if (code == null) {
                d.inputLayout.error = activity.getString(R.string.sync_invalid_code)
                return@setOnClickListener
            }
            d.inputLayout.error = null
            dialog.dismiss()
            activate(code)
        }
        d.input.requestFocus()
    }

    private fun activate(code: String) {
        activity.lifecycleScope.launch {
            busy.value = true
            val error = engine.activate(code)
            busy.value = false
            activity.snack(
                if (error == null) activity.getString(R.string.sync_activated) else activity.getString(errorLong(error)),
            )
        }
    }

    private fun showCode(code: String, justCreated: Boolean) {
        val formatted = Vault.format(code)
        val d = DialogSyncCodeBinding.inflate(LayoutInflater.from(activity))
        d.message.setText(if (justCreated) R.string.sync_created_body else R.string.sync_code_body)
        d.code.isVisible = true
        d.code.text = formatted
        d.code.contentDescription = formatted.toCharArray().joinToString(" ")
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.sync_code_title)
            .setView(d.root)
            .setPositiveButton(R.string.close, null)
            .setNeutralButton(R.string.sync_copy, null)
            .setNegativeButton(R.string.sync_share, null)
            .setCancelable(!justCreated)
            .show()
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener { copy(formatted) }
        dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).setOnClickListener {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, formatted)
            activity.startActivity(Intent.createChooser(send, activity.getString(R.string.sync_share)))
        }
    }

    /** Marked as sensitive so the keyboard and clipboard previews do not show it (Android 13+). */
    private fun copy(text: String) {
        val clip = ClipData.newPlainText(activity.getString(R.string.sync_code_label), text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        }
        activity.getSystemService<ClipboardManager>()?.setPrimaryClip(clip)
        // Android 13+ confirms copies itself.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) activity.snack(activity.getString(R.string.sync_copied))
    }

    private fun confirmForget() {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.sync_forget)
            .setMessage(R.string.sync_forget_confirm)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.sync_forget_button) { _, _ -> engine.forget() }
            .show()
    }

    private fun confirmDelete() {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.sync_delete_remote)
            .setMessage(R.string.sync_delete_confirm)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.sync_delete_button) { _, _ ->
                activity.lifecycleScope.launch {
                    busy.value = true
                    val error = engine.deleteRemote()
                    busy.value = false
                    activity.snack(
                        activity.getString(if (error == null) R.string.sync_deleted else R.string.sync_delete_error),
                    )
                }
            }
            .show()
    }

    private fun turnstileMessage(reason: String) = when (reason) {
        TurnstileActivity.ERROR_UNSUPPORTED -> R.string.turnstile_unsupported
        TurnstileActivity.ERROR_LOAD, TurnstileActivity.ERROR_TIMEOUT -> R.string.turnstile_load_error
        else -> R.string.turnstile_failed
    }

    private fun errorShort(error: SyncError) = when (error) {
        SyncError.NETWORK -> R.string.sync_err_network
        SyncError.NOT_FOUND -> R.string.sync_err_not_found
        SyncError.EXISTS -> R.string.sync_err_exists
        SyncError.CORRUPT -> R.string.sync_err_corrupt
        SyncError.TOO_BIG -> R.string.sync_err_too_big
        SyncError.FORBIDDEN -> R.string.sync_err_forbidden
        SyncError.RATE_LIMITED -> R.string.sync_err_rate_limited
        SyncError.ERROR -> R.string.sync_err_error
    }

    /** Full sentences for the result of typing a code. */
    private fun errorLong(error: SyncError) = when (error) {
        SyncError.NOT_FOUND -> R.string.sync_not_found
        SyncError.CORRUPT -> R.string.sync_corrupt
        SyncError.TOO_BIG -> R.string.sync_too_big
        SyncError.NETWORK -> R.string.sync_network_error
        else -> R.string.sync_unexpected
    }
}
