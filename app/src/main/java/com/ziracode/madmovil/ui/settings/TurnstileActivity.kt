package com.ziracode.madmovil.ui.settings

import androidx.activity.enableEdgeToEdge
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContract
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.ziracode.madmovil.databinding.ActivityTurnstileBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

/**
 * The anti-bot check needed only to CREATE the sync copy. Turnstile cannot
 * run natively, so this loads the web's minimal page
 * (https://www.madmovil.es/app/turnstile), which hands the token back
 * through a message listener limited to that origin. Nothing else is
 * loaded, and the WebView's cookies and storage are wiped on the way out.
 */
class TurnstileActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTurnstileBinding
    private var timeout: Job? = null
    private var finished = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityTurnstileBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.backButton.setOnClickListener { finishWith(null, ERROR_CANCELLED) }

        val web = binding.webView
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(web, BRIDGE, setOf(ORIGIN)) { _, message, sourceOrigin, isMainFrame, _ ->
                if (isMainFrame && sourceOrigin.toString() == ORIGIN) onMessage(message.data)
            }
        } else {
            finishWith(null, ERROR_UNSUPPORTED)
            return
        }
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val host = request.url.host
                // Only the page itself and Cloudflare's challenge; nothing else opens.
                return !(request.url.scheme == "https" && (host == HOST || host == CHALLENGE_HOST))
            }

            override fun onPageFinished(view: WebView, url: String) {
                binding.progress.isVisible = false
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame) finishWith(null, ERROR_LOAD)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) finishWith(null, ERROR_LOAD)
            }

            /** The page's renderer died (memory): give up instead of crashing the app. */
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                finishWith(null, ERROR_LOAD)
                return true
            }
        }
        val lang = if (Locale.getDefault().language == "es") "es" else "en"
        web.loadUrl(Uri.parse("$ORIGIN$PATH").buildUpon().appendQueryParameter("lang", lang).build().toString())
        timeout = lifecycleScope.launch {
            delay(TIMEOUT_MS)
            finishWith(null, ERROR_TIMEOUT)
        }
    }

    private fun onMessage(data: String?) {
        val obj = runCatching { Json.parseToJsonElement(data ?: "") as? JsonObject }.getOrNull()
        val token = (obj?.get("token") as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (!token.isNullOrBlank()) {
            finishWith(token, null)
        } else {
            val error = (obj?.get("error") as? JsonPrimitive)?.content
            finishWith(null, if (error == "load") ERROR_LOAD else ERROR_FAILED)
        }
    }

    private fun finishWith(token: String?, error: String?) {
        if (finished) return
        finished = true
        timeout?.cancel()
        setResult(
            if (token != null) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Intent().putExtra(EXTRA_TOKEN, token).putExtra(EXTRA_ERROR, error),
        )
        finish()
    }

    override fun onDestroy() {
        if (::binding.isInitialized) {
            binding.webView.apply {
                stopLoading()
                destroy()
            }
        }
        // No trace of the check stays on the phone.
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
        super.onDestroy()
    }

    /** Outcome: the token, or why there is none. */
    sealed interface Outcome {
        data class Token(val value: String) : Outcome
        data class Failed(val reason: String) : Outcome
    }

    class Contract : ActivityResultContract<Unit, Outcome>() {
        override fun createIntent(context: Context, input: Unit) = Intent(context, TurnstileActivity::class.java)

        override fun parseResult(resultCode: Int, intent: Intent?): Outcome {
            val token = intent?.getStringExtra(EXTRA_TOKEN)
            return if (resultCode == Activity.RESULT_OK && token != null) {
                Outcome.Token(token)
            } else {
                Outcome.Failed(intent?.getStringExtra(EXTRA_ERROR) ?: ERROR_CANCELLED)
            }
        }
    }

    companion object {
        private const val HOST = "www.madmovil.es"
        private const val ORIGIN = "https://$HOST"
        private const val PATH = "/app/turnstile"
        private const val CHALLENGE_HOST = "challenges.cloudflare.com"
        private const val BRIDGE = "MadMovilTurnstile"
        private const val TIMEOUT_MS = 90_000L
        private const val EXTRA_TOKEN = "token"
        private const val EXTRA_ERROR = "error"

        const val ERROR_CANCELLED = "cancelled"
        const val ERROR_UNSUPPORTED = "unsupported"
        const val ERROR_LOAD = "load"
        const val ERROR_FAILED = "failed"
        const val ERROR_TIMEOUT = "timeout"
    }
}
