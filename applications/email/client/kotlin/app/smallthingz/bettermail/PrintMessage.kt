package app.smallthingz.bettermail

import android.print.PrintAttributes
import android.print.PrintManager
import android.print.PrintDocumentAdapter
import android.print.PrintJob
import android.print.PageRange
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.text.Html
import android.text.TextUtils
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import smallthingz.ui.email.RendererLease
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.coroutines.resume

internal fun MainActivity.printMessage(page: JSONObject, admitted: () -> Boolean) {
    fun eligible() = !isFinishing && !isDestroyed && admitted()
    if (!eligible()) return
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
        if (!eligible()) return@launch
        val session = PrintRendererSession(this@printMessage)
        var handedOff = false
        try {
            if (!session.load(document)) {
                if (eligible()) notice("Printing unavailable")
                return@launch
            }
            if (!eligible()) return@launch
            // Keep private subjects out of spooler job names and default PDF filenames.
            handedOff = session.print(manager, "BetterMail")
            if (!handedOff) notice("Printing unavailable")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            if (eligible()) notice("Printing unavailable")
        } finally {
            if (!handedOff) session.close()
        }
    }
}

/** Main-thread owner of one off-screen print renderer. The adapter's final
 * onFinish is normal release, never the initial print() return. Forward the
 * framework's exact callbacks; Android does not expose their constructors. */
private class PrintRendererSession(private val ui: MainActivity) : DefaultLifecycleObserver {
    private val lease = RendererLease<WebView>()
    private var loading: CancellableContinuation<Boolean>? = null
    private var delegate: PrintDocumentAdapter? = null
    private var job: PrintJob? = null
    private var closed = false

    suspend fun load(document: String): Boolean {
        check(!closed && lease.current == null)
        val renderer = WebView(ui)
        lease.admit(renderer)
        ui.lifecycle.addObserver(this)
        if (lease.current !== renderer) return false
        renderer.settings.apply {
            blockNetworkLoads = true
            allowFileAccess = false
            allowContentAccess = false
        }
        renderer.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                if (lease.current === view) completeLoad(true)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (lease.current === view && request.isForMainFrame) completeLoad(false)
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (lease.current === view) close()
                // This final client remains installed during printing.
                return true
            }
        }
        return withTimeoutOrNull(15_000L) {
            suspendCancellableCoroutine<Boolean> { ready ->
                loading = ready
                renderer.loadDataWithBaseURL(null, document, "text/html", "UTF-8", null)
            }
        } == true && lease.current === renderer
    }

    private fun completeLoad(success: Boolean) {
        val ready = loading
        loading = null
        if (ready?.isActive == true) ready.resume(success)
    }

    fun print(manager: PrintManager, name: String): Boolean {
        val renderer = lease.current ?: return false
        delegate = renderer.createPrintDocumentAdapter(name)
        val wrapper = object : PrintDocumentAdapter() {
            override fun onStart() {
                delegate?.onStart()
            }

            override fun onLayout(oldAttributes: PrintAttributes?, newAttributes: PrintAttributes,
                cancellationSignal: CancellationSignal, callback: LayoutResultCallback, extras: Bundle?) {
                val active = delegate
                if (active == null) callback.onLayoutFailed("Printing unavailable")
                else active.onLayout(oldAttributes, newAttributes, cancellationSignal, callback, extras)
            }

            override fun onWrite(pages: Array<out PageRange>, destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal, callback: WriteResultCallback) {
                val active = delegate
                if (active == null) callback.onWriteFailed("Printing unavailable")
                else active.onWrite(pages, destination, cancellationSignal, callback)
            }

            override fun onFinish() {
                val active = delegate
                delegate = null
                try {
                    active?.onFinish()
                } finally {
                    close(cancelJob = false)
                }
            }
        }
        val submitted = manager.print(name, wrapper, PrintAttributes.Builder().build()) ?: return false
        if (closed || lease.current !== renderer) {
            submitted.cancel()
            return false
        }
        job = submitted
        return true
    }

    fun close(cancelJob: Boolean = true) {
        if (closed) return
        closed = true
        val renderer = lease.current?.let(lease::take)
        delegate = null
        val oldJob = job
        job = null
        ui.lifecycle.removeObserver(this)
        completeLoad(false)
        // Chromium's destroyed native exporter completes any pending write
        // with its own failure callback. Do not invoke that callback twice.
        try {
            renderer?.destroy()
        } finally {
            if (cancelJob) oldJob?.cancel()
        }
    }

    override fun onDestroy(owner: LifecycleOwner) = close()
}
