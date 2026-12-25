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
import smallthingz.ui.components.NativeText
import smallthingz.ui.components.NativeTextStyle

internal fun JSONObject.originalSourceId(): Long? {
    val source = optJSONObject("original") ?: return null
    val id = source.optLong("id", -1)
    val size = source.optLong("size", -1)
    return id.takeIf { it > 0 && size in 1L..(32L * 1024 * 1024) }
}

/** Use the admitted original and the same engine thread as the selected mailbox. */
internal suspend fun loadMessageSource(page: JSONObject, format: String): JSONObject =
    withContext(MailEngine.worker) {
        val id = requireNotNull(page.originalSourceId())
        val payloads = arrayOfNulls<ByteArray>(3)
        val request = JSONObject().put("action", "message-source").put("id", id).put("path", format)
        val result = JSONObject(MailEngine.page(request.toString(), payloads))
        check(result.optLong("id", -1) == id)
        if (format == "plain") {
            payloads[0]?.let { result.put("body", it.decodeToString()) }
            check(result.has("body"))
        } else check(result.has("headers"))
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
