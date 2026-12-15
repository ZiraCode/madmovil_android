package com.ziracode.madmovil.ui.settings

import androidx.activity.enableEdgeToEdge
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.ziracode.madmovil.ui.common.ReadingWidth
import com.ziracode.madmovil.BuildConfig
import com.ziracode.madmovil.R
import com.ziracode.madmovil.appGraph
import com.ziracode.madmovil.data.ThemeChoice
import com.ziracode.madmovil.databinding.ActivitySettingsBinding
import com.ziracode.madmovil.domain.Favorites
import com.ziracode.madmovil.domain.ImportPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** Settings: favourites backup file, sync, theme, privacy, prices and about. */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let(::export) }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(::import) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ReadingWidth.padding(binding.content)

        binding.backButton.setOnClickListener { finish() }
        binding.clearRecentsButton.setOnClickListener {
            appGraph.recents.clear()
            com.google.android.material.snackbar.Snackbar
                .make(binding.root, R.string.settings_recents_cleared, com.google.android.material.snackbar.Snackbar.LENGTH_SHORT)
                .show()
        }
        binding.versionText.text = getString(R.string.settings_version, BuildConfig.VERSION_NAME)
        binding.exportButton.setOnClickListener {
            if (appGraph.favorites.favorites.value.isEmpty()) {
                snack(getString(R.string.export_empty))
            } else {
                exportLauncher.launch(EXPORT_NAME)
            }
        }
        binding.importButton.setOnClickListener {
            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        }
        binding.faresButton.setOnClickListener {
            startActivity(com.ziracode.madmovil.ui.fares.FaresActivity.intent(this))
        }
        binding.privacyPolicyButton.setOnClickListener { openPrivacyPolicy() }
        binding.sourceCodeButton.setOnClickListener { openInBrowser(SOURCE_URL) }
        SyncSection(this, binding.syncSlot)
        bindTheme()
    }

    private fun bindTheme() {
        val ids = mapOf(
            ThemeChoice.SYSTEM to R.id.themeSystem,
            ThemeChoice.LIGHT to R.id.themeLight,
            ThemeChoice.DARK to R.id.themeDark,
        )
        // Checked before the listener: restoring the state must not re-apply the theme.
        binding.themeGroup.check(ids.getValue(appGraph.theme.choice))
        binding.themeGroup.setOnCheckedChangeListener { _, checkedId ->
            val choice = ids.entries.firstOrNull { it.value == checkedId }?.key ?: return@setOnCheckedChangeListener
            if (choice != appGraph.theme.choice) appGraph.theme.set(choice)
        }
    }

    private fun export(uri: Uri) {
        val json = appGraph.favorites.exportJson()
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toByteArray(Charsets.UTF_8)) } != null
                } catch (_: IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            }
            snack(getString(if (ok) R.string.export_done else R.string.export_error))
        }
    }

    private fun import(uri: Uri) {
        lifecycleScope.launch {
            val raw = withContext(Dispatchers.IO) {
                try {
                    contentResolver.openInputStream(uri)?.use { stream ->
                        val bytes = stream.readNBytesCompat(MAX_IMPORT_BYTES + 1)
                        if (bytes.size > MAX_IMPORT_BYTES) null else String(bytes, Charsets.UTF_8)
                    }
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            }
            if (raw == null) {
                snack(getString(R.string.import_invalid))
                return@launch
            }
            val incoming = try {
                Favorites.parseBackup(raw)
            } catch (e: Favorites.UnsupportedVersion) {
                snack(getString(R.string.import_unsupported, e.version))
                return@launch
            } catch (_: Favorites.InvalidBackup) {
                snack(getString(R.string.import_invalid))
                return@launch
            }
            confirmImport(appGraph.favorites.planImport(incoming))
        }
    }

    private fun confirmImport(plan: ImportPlan) {
        val summary = summary(plan)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.import_title)
            .setMessage(getString(R.string.import_question, summary))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.import_button) { _, _ ->
                appGraph.favorites.applyImport(plan)
                snack(getString(R.string.import_done, summary))
            }
            .show()
    }

    private fun summary(plan: ImportPlan) = listOf(
        resources.getQuantityString(R.plurals.import_new, plan.added.size, plan.added.size),
        resources.getQuantityString(R.plurals.import_replaced, plan.replaced.size, plan.replaced.size),
        resources.getQuantityString(R.plurals.import_unchanged, plan.unchanged.size, plan.unchanged.size),
    ).joinToString(" · ")

    fun snack(text: String) = Snackbar.make(binding.root, text, Snackbar.LENGTH_LONG).show()

    /** Privacy policy on GitHub Pages, in the app's language (English as fallback, like the resources). */
    private fun openPrivacyPolicy() {
        val page = if (resources.configuration.locales[0].language == "es") "privacidad.html" else "privacy.html"
        openInBrowser("$PRIVACY_BASE_URL/$page")
    }

    /** The user's own visit in their browser, not the app's traffic. */
    private fun openInBrowser(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            snack(url)
        }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (out.size() < limit) {
            val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    companion object {
        /** Same file name as the web's export. */
        private const val EXPORT_NAME = "madmovil-favoritos.json"
        private const val MAX_IMPORT_BYTES = 512 * 1024

        /** Privacy policy (privacidad.html / privacy.html), published on GitHub Pages. */
        private const val PRIVACY_BASE_URL = "https://ziracode.github.io/madmovil"
        private const val SOURCE_URL = "https://github.com/ZiraCode/madmovil_android"

        fun intent(context: Context) = Intent(context, SettingsActivity::class.java)
    }
}
