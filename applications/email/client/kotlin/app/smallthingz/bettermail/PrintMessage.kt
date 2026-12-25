package app.smallthingz.bettermail

import android.print.PrintAttributes
import android.print.PrintManager
import android.text.Html
import android.text.TextUtils
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.coroutines.resume

internal fun MainActivity.printMessage(page: JSONObject) {
    val manager = getSystemService(PrintManager::class.java)
        ?: return notice("Printing unavailable")
    lifecycleScope.launch {
        val document = withContext(Dispatchers.Default) {
            // Both reader formats include the subject and sender. Discard links,
            // inline images and tracking markers before handing text to Chromium.
            val text = page.label("body").ifBlank {
                Html.fromHtml(page.label("rich"), Html.FROM_HTML_MODE_COMPACT)
                    .toString().replace("\uFFFC", "")
            }
            """<!doctype html><meta charset="utf-8">
                <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'">
                <style>body{font:11pt/1.45 sans-serif;white-space:pre-wrap;overflow-wrap:anywhere;
                unicode-bidi:plaintext}body::first-line{font-weight:bold}</style>
                <body>${TextUtils.htmlEncode(text.trimEnd())}</body>"""
        }
        if (model.page.value !== page || isFinishing || isDestroyed) return@launch
        val renderer = WebView(this@printMessage)
        var printing = false
        try {
            renderer.settings.apply {
                blockNetworkLoads = true
                allowFileAccess = false
                allowContentAccess = false
            }
            suspendCancellableCoroutine<Unit> { ready ->
                renderer.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        if (ready.isActive) ready.resume(Unit)
                    }
                }
                renderer.loadDataWithBaseURL(null, document, "text/html", "UTF-8", null)
            }
            renderer.webViewClient = WebViewClient()
            if (model.page.value !== page || isFinishing || isDestroyed) return@launch
            // Keep private subjects out of spooler job names and default PDF filenames.
            val name = "BetterMail"
            val adapter = renderer.createPrintDocumentAdapter(name)
            printing = runCatching { manager.print(name, adapter, PrintAttributes.Builder().build()) }
                .getOrNull() != null
            if (!printing) notice("Printing unavailable")
        } finally {
            // The print adapter needs its renderer throughout preview and export.
            if (!printing) renderer.destroy()
        }
    }
}
