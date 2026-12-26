package app.smallthingz.bettermail

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import smallthingz.ui.email.ReaderPane
import smallthingz.ui.components.NativeText
import smallthingz.ui.components.NativeTextStyle

internal fun JSONObject.originalSourceId(): Long? {
    val source = optJSONObject("original") ?: return null
    val id = source.optLong("id", -1)
    val size = source.optLong("size", -1)
    return id.takeIf { it > 0 && size in 1L..(32L * 1024 * 1024) }
}

/** Use the admitted original and the same engine thread as the selected mailbox. */
internal fun JSONObject.canForwardOriginal(): Boolean {
    val source=optJSONObject("original") ?: return false
    return originalSourceId()!=null && source.optLong("size",-1) in 1L..(12L*1024*1024)
}

internal suspend fun loadMessageSource(page: JSONObject, format: String,
    pane: ReaderPane? = null, knownLook: String = "default"): JSONObject =
    withContext(MailEngine.worker) {
        val id = requireNotNull(page.originalSourceId())
        val payloads = arrayOfNulls<ByteArray>(3)
        val request = JSONObject().put("action", "message-source").put("id", id).put("path", format)
        if (format == "responsive-html") {
            val target=requireNotNull(pane)
            request.put("width",target.width).put("dark",target.dark).put("look",knownLook)
        }
        val result = JSONObject(MailEngine.page(request.toString(), payloads))
        check(result.optLong("id", -1) == id)
        when (format) {
            "plain" -> {
                payloads[0]?.let { result.put("body", it.decodeToString()) }
                check(result.has("body"))
            }
            "responsive-html" -> {
                check(result.optString("look").length in 1..416 && result.opt("unchanged") is Boolean)
                if (!result.getBoolean("unchanged")) {
                    payloads[0]?.let { result.put("body", it.decodeToString()) }
                    payloads[1]?.let { result.put("rich", it.decodeToString()) }
                    check(result.has("body") && result.has("rich"))
                }
            }
            "headers" -> check(result.has("headers"))
            "forward-attachment" -> {
                payloads[2]?.let { result.put("data", it.decodeToString()) }
                val editor=result.getJSONObject("editor")
                val part=editor.getJSONObject("forwarded")
                val size=part.getLong("size")
                val data=result.getString("data")
                check(part.getString("name")=="message.eml" && part.getString("type")=="message/rfc822" &&
                    part.getString("kind")=="rfc822" && size in 1L..(12L*1024*1024) &&
                    data.length.toLong()==((size+2)/3)*4 && !editor.has("attachments") &&
                    editor.has("subject") && editor.has("body"))
                // The worker supplied an exact admitted original and a
                // validated MIME kind. Retain only one owned attachment
                // payload in the composer, not a second giant body copy.
                val attachment=JSONObject().put("name","message.eml").put("type","message/rfc822")
                    .put("kind","rfc822").put("size",size).put("data",data)
                val fields=JSONObject().put("subject",editor.getString("subject"))
                    .put("body",editor.getString("body")).put("attachments",org.json.JSONArray().put(attachment))
                // Do not adopt any unexpected recipients, sender or
                // transport fields in the source projection response.
                result.put("editor",fields)
                result.remove("data")
            }
            else -> error("Unknown message source format")
        }
        result
    }

/** The original app's selectable, ordered message header page, never a WebView. */
internal fun MainActivity.showMessageHeaders(page: JSONObject) {
    if (model.page.value !== page || !model.reading || page.originalSourceId() == null) return
    val headers = NativeText(this, palette.pageControls, NativeTextStyle(14f, 21f)).apply {
        setTextColor(palette.onSurface)
        setTextIsSelectable(true)
        text = "Loading…"
    }
    var pending: Job? = null
    showPage("Message headers", column().apply { addView(headers, -1, -2) },
        route = "message-headers", cleanup = { pending?.cancel() })
    pending = lifecycleScope.launch {
        try {
            val response = loadMessageSource(page, "headers")
            val fields = response.getJSONArray("headers")
            val formatted = withContext(Dispatchers.Default) { SpannableStringBuilder().apply {
                for (i in 0 until fields.length()) {
                    val field = fields.getJSONObject(i)
                    if (i != 0) append("\n\n")
                    val start = length
                    append(field.getString("name")).append(": ")
                    setSpan(StyleSpan(Typeface.BOLD), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    append(field.getString("value"))
                }
            } }
            if (!headers.isAttachedToWindow || model.route != "message-headers") return@launch
            headers.text = if (model.page.value === page) formatted else "Message changed. Reopen the message."
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (headers.isAttachedToWindow && model.route == "message-headers")
                headers.text = "Message headers unavailable"
        }
    }
}
