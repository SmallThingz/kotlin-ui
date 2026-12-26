package app.smallthingz.bettermail

import smallthingz.ui.email.ReaderHeaderActions
import smallthingz.ui.email.ReaderSourceJob
import smallthingz.ui.email.ReaderPrintAdmission
import smallthingz.ui.email.ReaderActionScope
import smallthingz.ui.email.admittedReaderPage
import smallthingz.ui.email.RendererLease
import smallthingz.ui.email.ReaderLinkStyle
import smallthingz.ui.email.ReaderPane
import smallthingz.ui.email.ReaderResponsiveReceipt
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.delay
import android.content.Intent
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.webkit.WebResourceResponse
import android.widget.ScrollView
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.Enumeration
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import smallthingz.ui.components.NativeTopBarAction
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import smallthingz.ui.controls.ControlStyle
import androidx.core.view.isVisible
import org.json.JSONObject
import smallthingz.ui.components.NativeText
import smallthingz.ui.components.NativeTextStyle

/** Keep Chromium at viewport size. The native header travels with the same scroll offset. */
internal class MessageReader(private val ui: MainActivity) : FrameLayout(ui) {
    private val colors = ui.palette
    private var viewEpoch = 0L
    private var sourceJobsReady = false
    private fun dp(value: Int) = ui.dp(value)
    private fun label(size: Float, line: Float, weight: Int = 400) =
        NativeText(ui, colors.pageControls, NativeTextStyle(size, line, weight)).apply {
            ellipsize = TextUtils.TruncateAt.END
            maxLines = 1
            setTextColor(if (size < 16f) colors.onSurfaceVariant else colors.onSurface)
        }

    private val controls = ControlStyle(ui, colors.pageControls)
    private fun details() { current?.let { ui.messageDetails(it) } }
    internal val senderHeading = ReaderSenderHeading(ui) { details() }
    private val subject = label(20f, 25f, 600).apply {
        maxLines = 3
        setPaddingRelative(0, dp(2), 0, 0)
        gravity = Gravity.CENTER_VERTICAL
        isAccessibilityHeading = true
        minimumWidth = dp(48)
        background = controls.background()
        setOnClickListener { maxLines = if (maxLines == 3) Int.MAX_VALUE else 3 }
        setOnLongClickListener {
            context.getSystemService(android.content.ClipboardManager::class.java)
                ?.setPrimaryClip(android.content.ClipData.newPlainText("Subject", text))
            true
        }
    }
    private val recipient = label(13f, 17f).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
    private val date = label(13f, 17f).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
    private val metadata = LinearLayout(ui).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = controls.background()
        setOnClickListener { details() }
        setPaddingRelative(0, dp(2), 0, dp(3))
        addView(recipient, LinearLayout.LayoutParams(0, -2, 1f))
        addView(date, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
    }
    private val density = resources.displayMetrics.density
    private fun button(icon: Int, title: String, action: (JSONObject) -> Unit) =
        NativeTopBarAction(ui, density, { this }, title, rolePresent = true, initialTint = colors.primary).apply {
            setGlyph(requireNotNull(ui.getDrawable(icon)).mutate().apply { setTint(colors.primary) }, colors.primary)
            accessibilityAction.tooltipText = title
            bindAction(this@MessageReader.density, true, colors.primary, colors.primary) { activePage()?.let(action) }
        }
    private val reply = button(R.drawable.ic_reply, "Reply", ui::reply)
    private val header = LinearLayout(ui).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(dp(16), dp(4), dp(8), dp(6))
        setBackgroundColor(colors.surface)
        addView(ui.column().apply {
            addView(subject, -1, -2)
            addView(metadata, -1, -2)
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        addView(ReaderHeaderActions(ui).apply {
            addView(reply, dp(48), dp(48))
            addView(button(R.drawable.ic_forward, "Forward", ::forward), dp(48), dp(48))
        }, -2, -2)
    }

    private fun activePage(scope: ReaderActionScope = ReaderActionScope.EngineOrCompose) = admittedReaderPage(
        current, ui.model.page.value,
        ui.model.reading && ui.editor == null && !ui.inPage && isShown &&
            ui.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
        ui.model.busy.value, scope
    )

    fun printAdmission(page: JSONObject): (() -> Boolean)? {
        if (activePage(ReaderActionScope.Presentation) !== page) return null
        val receipt = ReaderPrintAdmission(page, viewEpoch)
        return { receipt.admits(activePage(ReaderActionScope.Presentation), viewEpoch) }
    }

    private fun forward(page: JSONObject) {
        val epoch=viewEpoch
        if (!page.canForwardOriginal()) { forwardText(page,epoch); return }
        MailSheet(ui).setTitle("Forward message")
            .setItems(arrayOf("Forward as text","Forward original as attachment")) { _, choice ->
                if (activePage()!==page || epoch!=viewEpoch) return@setItems
                if (choice==0) forwardText(page,epoch) else MailSheet(ui)
                    .setTitle("Forward original as attachment?")
                    .setMessage("The attached .eml includes the original headers and all original attachments. Choose recipients in the composer; nothing is sent now.")
                    .setNegativeButton("Cancel",null)
                    .setPositiveButton("Continue to composer") { _, _ -> forwardAttachment(page,epoch) }.show()
            }.setNegativeButton("Cancel",null).show()
    }

    private fun forwardAttachment(page: JSONObject, epoch:Long) {
        if (activePage()!==page || epoch!=viewEpoch || !page.canForwardOriginal() || forwardPending?.isActive==true) return
        val id=page.originalSourceId()
        forwardPending=ui.lifecycleScope.launch {
            val job=coroutineContext[Job]
            try {
                val source=loadMessageSource(page,"forward-attachment")
                if (activePage()!==page || epoch!=viewEpoch || page.originalSourceId()!=id || source.optLong("id",-1)!=id) return@launch
                ui.editor=Composer(ui,source.getJSONObject("editor"))
            }catch(cancelled:CancellationException){throw cancelled}
            catch(_:Exception){
                if(activePage()===page && epoch==viewEpoch)ui.notice("Original cannot be forwarded losslessly. Save the .eml instead.")
            }finally{
                if(current===page)forwardJobs.clearIf(job,epoch,viewEpoch)
            }
        }
    }

    private fun forwardText(page: JSONObject, epoch:Long) {
        val row = page.getJSONArray("rows").getJSONObject(page.getInt("selected"))
        ui.lifecycleScope.launch {
            val message = withContext(Dispatchers.Default) {
                val plain = page.label("body").substringAfter("\n\n")
                plain.ifBlank {
                    android.text.Html.fromHtml(page.label("rich").substringAfter("</p>"),
                        android.text.Html.FROM_HTML_MODE_COMPACT).toString()
                }
            }
            if (activePage() !== page || epoch!=viewEpoch) return@launch
            val title = row.label("subject")
            val sender = row.label("address").ifBlank { row.label("sender") }
            ui.editor = Composer(ui, JSONObject().put("subject", "Fwd: $title")
                .put("body", "\n\n---------- Forwarded message ----------\nFrom: $sender\nSubject: $title\n\n$message"))
        }
    }

    private var current: JSONObject? = null
    private var imageAction: MenuItem? = null
    private var formatAction: MenuItem? = null
    private val formatJobs = ReaderSourceJob<Job>()
    private val forwardJobs = ReaderSourceJob<Job>()
    private var formatPending: Job?
        get() = formatJobs.current
        set(value) { formatJobs.current=value }
    private var forwardPending: Job?
        get() = forwardJobs.current
        set(value) { forwardJobs.current=value }
    private var showPlain = false
    // One alternate body, never a cache of all looks. A key always describes
    // the retained HTML/fallback, not an in-flight response.
    private var responsiveLook = "default"
    private var responsiveBody: String? = null
    private var responsiveRich = false
    private var responsivePane: ReaderPane? = null
    private var responsivePending: Job? = null
    private var pending: Job? = null
    private var payload: Payload? = null
    private var documentInset = -1
    private var revision = 0L
    private var restoreOffset = 0
    @Volatile private var document: Document? = null

    private val textScale = ui.mailSettings.fontPercent / 100f
    private val text = NativeText(ui, colors.pageControls, NativeTextStyle(16f * textScale, 24f * textScale)).apply {
        setTextColor(colors.onSurface)
        setTextIsSelectable(true)
        breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
        setPadding(dp(16), 0, dp(16), dp(24))
    }
    private val plain = ScrollView(ui).apply {
        isVerticalScrollBarEnabled = false
        addView(text, -1, -2)
        setOnScrollChangeListener { _, _, y, _, _ -> header.translationY = -y.toFloat() }
    }

    private val browserLease = RendererLease<WebView>()
    private val browser get() = browserLease.current
    private fun createBrowser() = WebView(ui).apply {
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        setBackgroundColor(colors.surface)
        settings.apply {
            javaScriptEnabled = false
            blockNetworkLoads = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            builtInZoomControls = true
            displayZoomControls = false
            textZoom = (resources.configuration.fontScale * ui.mailSettings.fontPercent).toInt()
        }
        setOnScrollChangeListener { _, _, y, _, _ ->
            if (browser === this && isVisible && alpha > 0f) header.translationY = -y.toFloat()
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (browser !== view) return true
                if (request.hasGesture() && request.url.scheme in listOf("http", "https")) {
                    MailSheet(ui).setTitle("Open link?").setMessage(request.url.toString())
                        .setNegativeButton("Cancel", null).setPositiveButton("Open") { _, _ ->
                            runCatching { ui.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                        }.show()
                }
                return true
            }
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val source = document
                if (source == null || !request.isForMainFrame || request.url.toString() != source.url)
                    return WebResourceResponse("text/plain", "UTF-8", null)
                return WebResourceResponse("text/html", "UTF-8", 200, "OK",
                    mapOf("Cache-Control" to "no-store"), source.open())
            }

            override fun onPageCommitVisible(view: WebView, url: String?) {
                if (browser !== view || url == null || document?.url != url) return
                view.alpha = 1f
                view.scrollTo(0, restoreOffset)
                header.translationY = -view.scrollY.toFloat()
            }
            override fun onPageFinished(view: WebView, url: String?) {
                if (browser !== view) return
                if (view.alpha == 0f) onPageCommitVisible(view, url)
                if (document?.url == url) view.clearHistory()
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                // A late callback must never touch an independent replacement.
                val lost = browserLease.take(view) ?: return true
                val displaying = payload != null && !plain.isVisible
                if (displaying) {
                    pending?.cancel()
                    pending = null
                    document = null
                    payload = null
                    documentInset = -1
                    restoreOffset = 0
                    imageAction?.isVisible = false
                }
                removeView(lost)
                lost.destroy()
                if (displaying) {
                    header.translationY = 0f
                    text.text = if (!showPlain && current?.originalSourceId() != null && formatAction != null)
                        "Message display stopped. Show plain text or reopen the message to retry."
                    else "Message display stopped. Reopen the message to retry."
                    plain.isVisible = true
                    plain.scrollTo(0, 0)
                    requestLayout()
                }
                return true
            }
        }
    }

    init {
        sourceJobsReady = true
        addView(plain)
        addView(header, -1, -2)
    }

    fun images() {
        val source = payload ?: return
        if (!source.missing || pending?.isActive == true) return
        fetch(source, true)
    }

    // The image worker needs only the placeholders, never the message or its inline data.
    private fun fetch(source: Payload, enabled: Boolean) {
        imageAction?.isEnabled = false
        pending = ui.lifecycleScope.launch {
            val updated = withContext(Dispatchers.IO) {
                runCatching {
                    val request = JSONObject().put("action", "images").put("id", source.markers)
                        .put("enabled", enabled).put("path", ui.cacheDir.resolve("images").absolutePath)
                    val result = JSONObject(MailEngine.request(request.toString()))
                    if (!result.has("html")) source else source.copy(
                        images = result.getString("html").takeIf { it.contains("<img ") },
                        missing = result.optBoolean("missing", true))
                }.getOrDefault(source)
            }
            if (payload !== source) return@launch
            payload = updated
            imageAction?.isEnabled = true
            imageAction?.isVisible = updated.missing
            if (updated.images != null && updated.images !== source.images) navigate(true)
            if (enabled && updated.missing) ui.notice("Some images were unavailable")
        }
    }

    private fun timestamp(millis: Long): String {
        val time = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val flags = when (java.time.temporal.ChronoUnit.DAYS.between(time, java.time.LocalDate.now())) {
            0L -> DateUtils.FORMAT_SHOW_TIME
            in 1L..6L -> DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
            else -> DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
        }
        return DateUtils.formatDateTime(ui, millis, flags)
    }

    private fun updateFormatAction() {
        formatAction?.title = if (showPlain) "Show HTML" else "Show plain text"
        formatAction?.isEnabled = formatPending?.isActive != true
    }

    fun toggleFormat() {
        val page = activePage(ReaderActionScope.Presentation) ?: return
        val epoch=viewEpoch
        val rich = page.label("rich")
        if ((rich.isEmpty() && !page.optBoolean("responsive")) || page.originalSourceId() == null || formatPending?.isActive == true) return
        if (showPlain) {
            resetBody()
            showPlain = false
            updateFormatAction()
            val body=responsiveBody ?: rich.ifEmpty { page.label("body") }
            renderBody(body, if(responsiveBody!=null)responsiveRich else rich.isNotEmpty(), true)
            scheduleResponsiveLook()
            return
        }
        // Switching back to the already retained HTML is presentation-only.
        // Loading the original plain text still requires the engine receipt.
        if (activePage() !== page) {
            ui.notice("Another mail operation is in progress. Try again when it finishes.")
            return
        }
        formatAction?.isEnabled = false
        formatPending = ui.lifecycleScope.launch {
            val job=coroutineContext[Job]
            try {
                val result = loadMessageSource(page, "plain")
                if (activePage() !== page || epoch!=viewEpoch) return@launch
                retireResponsiveRequest()
                resetBody()
                showPlain = true
                renderBody(result.getString("body"), false, false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (activePage() === page && epoch==viewEpoch) ui.notice("Plain text unavailable")
            } finally {
                if (current === page && formatJobs.clearIf(job,epoch,viewEpoch)) updateFormatAction()
            }
        }
    }

    fun display(page: JSONObject, images: MenuItem, format: MenuItem?) {
        val row = page.getJSONArray("rows").getJSONObject(page.getInt("selected"))
        val previous = current
        current = page
        imageAction = images
        formatAction = format
        reply.bindAction(density, page.optBoolean("reply"), colors.primary, colors.primary) {
            activePage()?.let(ui::reply)
        }
        if (previous === page || (previous != null && previous.opt("rich") === page.opt("rich") &&
                previous.opt("body") === page.opt("body") && previous.originalSourceId() == page.originalSourceId() &&
                previous.opt("folder") == page.opt("folder") &&
                previous.optJSONArray("rows")?.optJSONObject(previous.optInt("selected", -1))?.opt("key") == row.opt("key"))) {
            if (previous !== page) {
                formatPending?.cancel(); formatPending = null
                forwardPending?.cancel(); forwardPending = null
                retireResponsiveRequest()
            }
            updateFormatAction()
            images.isVisible = !showPlain && payload?.missing == true
            images.isEnabled = pending?.isActive != true
            scheduleResponsiveLook()
            return
        }
        reset()
        updateFormatAction()
        val from = page.people("from").firstOrNull()
        val email = from?.label("address").orEmpty().ifBlank { row.label("address") }.trim()
        val name = from?.label("name").orEmpty().ifBlank { row.label("sender") }.trim()
            .ifBlank { email.ifBlank { "Unknown sender" } }
        recipient.text = page.recipientSummary(ui.model.activeUser)
        subject.maxLines = 3
        subject.text = row.label("subject").ifBlank { "(No subject)" }
        senderHeading.bindSender(name, if (name.equals(email, true)) "" else email)
        date.isVisible = !row.isNull("date")
        date.text = if (date.isVisible) timestamp(row.getLong("date")) else ""
        metadata.contentDescription = listOf(recipient.text, date.text, "Message details").filter { it.isNotEmpty() }.joinToString(", ")
        val rich = page.label("rich")
        renderBody(rich.ifEmpty { page.label("body") }, rich.isNotEmpty(), true)
        scheduleResponsiveLook()
    }

    private fun pane(): ReaderPane? = if (width <= dp(32)) null else ReaderPane(
        (width / density - 32f).toInt().coerceIn(1, 16384),
        ColorUtils.calculateLuminance(colors.surface) < 0.5)

    // Coalesce drag-resize/repeated layouts. The engine work is passive local
    // projection, and is never queued while a real mail operation is busy.
    internal fun scheduleResponsiveLook() {
        if (!sourceJobsReady || showPlain || formatPending?.isActive == true ||
            !ui.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val page=activePage() ?: return
        if (!page.optBoolean("responsive")) return
        val id=page.originalSourceId() ?: return
        val target=pane() ?: return
        if (target==responsivePane) return
        retireResponsiveRequest()
        responsivePane=target
        val receipt=ReaderResponsiveReceipt(page,id,viewEpoch,target,responsiveLook)
        responsivePending=ui.lifecycleScope.launch {
            val job=coroutineContext[Job]
            // A discarded response/failure only releases the exact in-flight
            // owner. A later natural layout/display/resume may try again.
            // Never schedule a timer or clear the replacement's pane latch.
            fun releaseFailed(){
                if(receipt.ownsRequest(current,viewEpoch,responsivePane,responsivePending,job)){
                    responsivePane=null
                    responsivePending=null
                }
            }
            delay(100)
            fun admits()=receipt.admits(activePage(),current?.originalSourceId(),viewEpoch,pane(),responsiveLook,
                !showPlain && formatPending?.isActive!=true && ui.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
            if (!admits()) {
                releaseFailed()
                return@launch
            }
            try {
                val result=loadMessageSource(page,"responsive-html",target,receipt.look)
                if (!admits()) {
                    releaseFailed()
                    return@launch
                }
                val look=result.getString("look")
                if (result.getBoolean("unchanged")) {
                    check(look==responsiveLook)
                    return@launch
                }
                check(look!=responsiveLook)
                val rich=result.label("rich")
                val body=rich.ifEmpty { result.getString("body") }
                val isRich=rich.isNotEmpty()
                val previousRich=page.label("rich")
                val retained=responsiveBody ?: previousRich.ifEmpty { page.label("body") }
                val sameBody=body==retained && isRich==(if(responsiveBody!=null)responsiveRich else previousRich.isNotEmpty())
                responsiveLook=look
                // Reuse the original/previous String if it represents this look. No
                // second decoded body or WebView load for an identical projection.
                responsiveBody=if(look=="default" && isRich==previousRich.isNotEmpty() &&
                    body==previousRich.ifEmpty { page.label("body") }) null else if(sameBody)retained else body
                responsiveRich=isRich
                if(sameBody)return@launch
                // Preserve reading position and never carry remote-image consent
                // over to URLs from a different responsive look.
                val offset=if(plain.isVisible) plain.scrollY else browser?.let {
                    if(it.alpha>0f)it.scrollY else restoreOffset
                } ?: 0
                resetBody()
                restoreOffset=offset
                renderBody(body,isRich,true)
            }catch(cancelled:CancellationException){throw cancelled}
            catch(_:Exception){releaseFailed() /* Keep the last admitted passive presentation. */}
            finally{
                if(receipt.ownsRequest(current,viewEpoch,responsivePane,responsivePending,job))
                    responsivePending=null
            }
        }
    }

    private fun retireResponsiveRequest() {
        responsivePending?.cancel()
        responsivePending=null
        responsivePane=null
    }

    private fun renderBody(body: String, rich: Boolean, hasHeaderPrefix: Boolean) {
        imageAction?.isVisible = false
        // Short text goes straight to the native view, without starting Chromium.
        if (!rich && body.length <= 8192) {
            text.text = if (hasHeaderPrefix) body.substringAfter("\n\n") else body
            plain.isVisible = true
            val offset=restoreOffset
            val owner=current
            val epoch=viewEpoch
            val look=responsiveLook
            val plainFormat=showPlain
            plain.scrollTo(0, 0)
            requestLayout()
            if(offset>0)plain.post {
                if(current===owner && viewEpoch==epoch && responsiveLook==look && showPlain==plainFormat &&
                    plain.isVisible && payload==null && restoreOffset==offset)plain.scrollTo(0,offset)
            }
            return
        }
        pending = ui.lifecycleScope.launch {
            val source = withContext(Dispatchers.Default) { Payload.prepare(body, rich, hasHeaderPrefix) }
            payload = source
            val web = browser ?: createBrowser().also { browserLease.admit(it); addView(it, 0) }
            web.alpha = 0f
            web.isVisible = true
            requestLayout()
            if (source.missing) fetch(source, false)
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        scheduleResponsiveLook()
        if (width == 0 || (!plain.isVisible && payload == null) || header.height == documentInset) return
        documentInset = header.height
        if (plain.isVisible) {
            if (text.paddingTop != documentInset) text.setPadding(dp(16), documentInset, dp(16), dp(24))
        } else if (payload != null) navigate(document != null)
    }

    private fun navigate(keepPosition: Boolean) {
        val web = browser ?: return
        val source = payload ?: return
        if (documentInset < 0) return
        if (keepPosition && web.alpha > 0f) restoreOffset = web.scrollY
        val inset = documentInset / resources.displayMetrics.density
        fun color(value: Int) = "#%06x".format(value and 0xffffff)
        val prefix = """<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
          <meta http-equiv="Content-Security-Policy" content="default-src 'none';style-src 'unsafe-inline';img-src data:">
          <style>body{background:${color(colors.surface)};color:${color(colors.onSurface)};font:16px/1.5 sans-serif;
          margin:0 16px 24px;padding-top:${inset}px;overflow-wrap:anywhere}${ReaderLinkStyle.css(colors.primary)}
          img{max-width:100%;height:auto}table{max-width:100%;border-collapse:collapse}td,th{padding:5px 9px;text-align:start}
          th{background:${color(colors.surfaceContainerHigh)}}</style><body>"""
        revision++
        val url = "https://reader.invalid/message/$revision"
        document = Document(url, prefix, source)
        web.loadUrl(url)
    }

    // The same selected JSONObject can survive a compact/page/background
    // transition. Retire source receipts even if the reader is later shown
    // again with exactly that object. Modal sheets do not hide the reader.
    fun retireView() {
        viewEpoch++
        retireResponsiveRequest()
        val oldForward=forwardJobs.retire()
        val oldFormat=formatJobs.retire()
        oldForward?.cancel()
        oldFormat?.cancel()
        updateFormatAction()
    }

    override fun onVisibilityChanged(changedView:View,visibility:Int) {
        super.onVisibilityChanged(changedView,visibility)
        if(sourceJobsReady && visibility!=View.VISIBLE)retireView()
    }

    private fun reset() {
        retireView()
        showPlain = false
        responsiveLook="default"
        responsiveBody=null
        responsiveRich=false
        resetBody()
    }

    private fun resetBody() {
        pending?.cancel()
        pending = null
        document = null
        payload = null
        documentInset = -1
        restoreOffset = 0
        browser?.apply { stopLoading(); isVisible = false }
        plain.isVisible = false
        text.text = ""
        header.translationY = 0f
    }

    fun clear() {
        current = null
        imageAction = null
        formatAction = null
        reset()
    }

    fun destroy() {
        val old = browser?.let(browserLease::take)
        clear()
        old?.let { removeView(it); it.destroy() }
    }
}

private const val IMAGE = "<!--bm-image:"

private data class Payload(val body: String, val start: Int, val rich: Boolean,
                           val markers: String, val images: String? = null, val missing: Boolean = markers.isNotEmpty()) {
    companion object {
        fun prepare(body: String, rich: Boolean, hasHeaderPrefix: Boolean): Payload {
            val separator = if (rich) "</p>" else "\n\n"
            val boundary = if (hasHeaderPrefix) body.indexOf(separator) else -1
            val start = if (boundary < 0) 0 else boundary + separator.length
            val markers = if (!rich) "" else buildString {
                var at = start
                repeat(32) {
                    val next = body.indexOf(IMAGE, at)
                    if (next < 0) return@buildString
                    val end = body.indexOf("-->", next + IMAGE.length)
                    if (end < 0) return@buildString
                    at = end + 3
                    append(body, next, at).append('\n')
                }
            }
            return Payload(body, start, rich, markers)
        }
    }
}

/** WebView consumes this stream on its own worker. Keep only a bounded UTF-8 chunk in flight. */
private class Document(val url: String, val prefix: String, val source: Payload) {
    fun open(): InputStream {
        val parts = sequence<InputStream> {
            yield(prefix.byteInputStream())
            with(source) {
                if (!rich) yield("<div style='white-space:pre-wrap'>".byteInputStream())
                var offset = start
                var imageOffset = 0
                while (offset < body.length) {
                    val marker = if (images != null && imageOffset < images.length) body.indexOf(IMAGE, offset) else -1
                    val limit = if (marker < 0) body.length else marker
                    yieldChunks(body, offset, limit, !rich)
                    if (marker < 0 || images == null) break
                    val end = body.indexOf("-->", marker + IMAGE.length)
                    val next = images.indexOf('\n', imageOffset)
                    if (end < 0 || next < 0) break
                    yieldChunks(images, imageOffset, next, false)
                    imageOffset = next + 1
                    offset = end + 3
                }
            }
        }.iterator()
        return SequenceInputStream(object : Enumeration<InputStream> {
            override fun hasMoreElements() = parts.hasNext()
            override fun nextElement() = parts.next()
        })
    }

    private suspend fun SequenceScope<InputStream>.yieldChunks(value: String, start: Int, end: Int, escape: Boolean) {
        var offset = start
        while (offset < end) {
            var next = minOf(offset + 16384, end)
            if (next < end && value[next - 1].isHighSurrogate()) next--
            val chunk = value.substring(offset, next)
            yield((if (escape) TextUtils.htmlEncode(chunk) else chunk).byteInputStream())
            offset = next
        }
    }
}
