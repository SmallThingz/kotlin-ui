package app.smallthingz.bettermail

import android.text.format.DateUtils
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject
import smallthingz.ui.components.NativeSettingsRow
import smallthingz.ui.components.NativeText
import smallthingz.ui.components.NativeTextStyle

/** Local device-only drafts, deliberately separate from an account's IMAP Drafts folder. */
internal fun MainActivity.showLocalDrafts(owner: JSONObject) {
    if (model.busy.value || model.localDraftBusy.value || !model.ownsLocalDraft(owner)) return
    val rows = column()
    val summary = NativeText(this, palette.pageControls, NativeTextStyle(14f,20f)).apply {
        text = "Saved on this device only. These drafts are not synced to your mail server."
        setTextColor(palette.onSurfaceVariant)
        setPadding(0,0,0,dp(12))
    }
    val status = NativeText(this, palette.pageControls, NativeTextStyle(14f,20f)).apply {
        text = "Loading…"
        setTextColor(palette.onSurfaceVariant)
    }
    rows.addView(summary,-1,-2)
    rows.addView(status,-1,-2)
    var job: Job? = null
    showPage("Local drafts",rows,route="local-drafts",cleanup={job?.cancel()})
    fun current() = rows.isAttachedToWindow && model.route=="local-drafts" && model.ownsLocalDraft(owner)
    fun load() {
        if (job?.isActive == true) return
        job = lifecycleScope.launch {
            try {
                val result=model.localDraftRequest("draft-list",owner)
                if (!current()) return@launch
                while (rows.childCount>2) rows.removeViewAt(2)
                val entries=result.getJSONArray("drafts")
                status.text=if(entries.length()==0) "No local drafts" else ""
                for(i in 0 until entries.length()){
                    val item=entries.getJSONObject(i)
                    val title=item.optString("subject").ifBlank { "(No subject)" }
                    val updated=DateUtils.getRelativeTimeSpanString(item.optLong("updated"),
                        System.currentTimeMillis(),DateUtils.MINUTE_IN_MILLIS).toString()
                    val detail=listOf(item.optString("to").ifBlank{"No recipient"},updated,
                        "Delivery uncertain".takeIf{item.optBoolean("uncertain")}).filterNotNull().joinToString(" · ")
                    rows.addView(NativeSettingsRow(this@showLocalDrafts,palette.settingsControls).apply{
                        bind(title,value=detail){
                            if(job?.isActive==true || !current()) return@bind
                            job=lifecycleScope.launch {
                                try {
                                    val opened=model.localDraftRequest("draft-read",owner,item)
                                    if(!current())return@launch
                                    val exact=opened.getJSONObject("draft")
                                    check(exact.getString("id")==item.getString("id"))
                                    val fields=opened.getJSONObject("editor").put("localDraft",exact)
                                    editor=Composer(this@showLocalDrafts,fields)
                                }catch(cancelled:CancellationException){throw cancelled}
                                catch(error:Exception){if(current())notice(error.message?:"Cannot open local draft")}
                            }
                        }
                    },-1,-2)
                }
            }catch(cancelled:CancellationException){throw cancelled}
            catch(error:Exception){if(current())status.text=error.message?:"Local drafts unavailable"}
        }
    }
    load()
}
