package app.smallthingz.bettermail

import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import smallthingz.ui.common.ToggleRow
import smallthingz.ui.common.ToggleState
import smallthingz.ui.common.CredentialFieldGroup
import smallthingz.ui.common.CredentialFieldSpec
import smallthingz.ui.common.CredentialFieldState
import smallthingz.ui.common.CredentialKeyboard
import android.widget.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import smallthingz.ui.mail.MailComposerFields
import smallthingz.ui.components.NativeSettingsRow
import smallthingz.ui.components.NativeText
import smallthingz.ui.components.NativeTextRole

internal class Composer(private val ui: MainActivity, private val draft: JSONObject) : DefaultLifecycleObserver {
    private enum class Login(val key: String, val label: String) {
        FROM("from", "From"), HOST("host", "SMTP server · TLS 465"),
        USER("user", "Username"), PASSWORD("password", "App password")
    }
    private val model = ui.model
    private val owner = draft.optJSONObject("composeOwner")?.let { it.optString("host") to it.optString("user") }
        ?: (model.activeHost to model.activeUser)
    private val localOwner = (if (draft.has("localOwner")) draft.optJSONObject("localOwner")
        else model.page.value.optJSONObject("draftOwner"))?.let { JSONObject(it.toString()) }
    private val createToken = draft.optString("localCreateToken").ifEmpty {
        (java.util.UUID.randomUUID().toString() + java.util.UUID.randomUUID().toString()).replace("-", "")
    }
    private var released = false
    private fun current() = !released && ui.editor === this && owner == (model.activeHost to model.activeUser) &&
        (localOwner == null || model.ownsLocalDraft(localOwner))
    private var warnedSubject = draft.optBoolean("warnedSubject")
    private var uncertain = draft.optBoolean("uncertain")
    private var loading: Job? = null
    private val fields = MailComposerFields(ui, ui.controls, "Subject")
    private val subject = fields.subjectEditor
    private val body = ui.field("Message", multiline = true).apply {
        minLines = 4
        gravity = android.view.Gravity.TOP or android.view.Gravity.START
    }
    private val recipients = listOf("to" to "To", "cc" to "Cc", "bcc" to "Bcc", "replyTo" to "Reply to")
        .associate { (key, label) -> key to ui.field(label) }
    private var receipt = ToggleState("Read receipt", draft.optBoolean("receipt"), true)
    private val toggle = ToggleRow(ui, receipt, ui.controls) { checked -> bindReceipt(checked) }
    private fun bindReceipt(checked: Boolean, enabled: Boolean = true) {
        receipt = receipt.copy(checked = checked, enabled = enabled)
        toggle.bind(receipt, ui.controls)
    }
    private var popup: MailSheet? = null
    private val attachments = draft.optJSONArray("attachments") ?: JSONArray()
    private val fileRows = ui.column()
    private val column = ui.column()

    init {
        draft.put("composeOwner", JSONObject().put("host",owner.first).put("user",owner.second))
        draft.put("localOwner", localOwner ?: JSONObject.NULL)
        draft.put("localCreateToken", createToken)
        model.draft = draft
        ui.lifecycle.addObserver(this)
        val extra = recipients.filterKeys { it != "to" }
        val expanded = extra.keys.any { draft.label(it).isNotBlank() } || draft.optBoolean("expanded")
        for ((key, field) in recipients) {
            field.setText(draft.label(key))
            if (key != "to") {
                field.visibility = if (expanded) View.VISIBLE else View.GONE
                fields.addRecipientRow(field, LinearLayout.LayoutParams(-1, -2))
            } else {
                val line = LinearLayout(ui)
                line.addView(field, LinearLayout.LayoutParams(0, -2, 1f))
                if (!expanded) line.addView(NativeText(ui, ui.palette.settingsControls, role = NativeTextRole.ACCENT).apply {
                    text = "Cc / Bcc"
                    contentDescription = "Show Cc, Bcc and reply address"
                    gravity = android.view.Gravity.CENTER
                    minimumHeight = ui.dp(48)
                    setPadding(ui.dp(8), 0, ui.dp(12), 0)
                    setOnClickListener {
                        android.transition.TransitionManager.beginDelayedTransition(fields.view)
                        visibility = View.GONE
                        extra.values.forEach { it.visibility = View.VISIBLE }
                        extra.getValue("cc").requestFocus()
                    }
                })
                fields.addRecipientRow(line, LinearLayout.LayoutParams(-1, -2))
            }
        }
        subject.setText(draft.label("subject"))
        body.setText(draft.label("body"))
        showFiles()
        column.apply {
            addView(fields.view)
            addView(body)
            addView(toggle.view)
            addView(NativeSettingsRow(ui, ui.palette.settingsControls).apply {
                bind("Attach file", icon = ui.getDrawable(R.drawable.ic_attachment)) { if (!model.busy.value) ui.pickFile() }
            })
            addView(fileRows)
        }
        if (localOwner != null) column.addView(NativeSettingsRow(ui, ui.palette.settingsControls).apply {
            bind("Save local draft") { saveLocal(closeAfter = true) }
        })
        ui.showPage("New message", column, action = "Send", submit = { confirm() }, onBack = guardDraft@{
            if (model.busy.value || model.localDraftBusy.value || loading != null) return@guardDraft
            if (!hasContent() && localReceipt() == null && !localSaveUncertain()) close()
            else if (localOwner != null && model.ownsLocalDraft(localOwner)) {
                popup = MailSheet(ui).setTitle("Save or discard message?")
                    .setItems(arrayOf("Save local draft", "Discard")) { _, choice ->
                        if (choice == 0) saveLocal(closeAfter = true) else discardLocal()
                    }.setNegativeButton("Keep editing", null).show()
            } else popup = MailSheet(ui).setTitle("Discard this message?")
                .setMessage("This message hasn't been saved locally.")
                .setNegativeButton("Keep editing", null).setPositiveButton("Discard") { _, _ ->
                    if (ui.editor === this && !model.busy.value) close()
                }.show()
        })
        val sender = model.outgoing()?.label("from").orEmpty().ifBlank { model.activeUser }
        if (sender.contains('@')) ui.toolbar.setHeading("New message", sender)
        if (model.busy.value || model.localDraftBusy.value || owner != (model.activeHost to model.activeUser) ||
            localOwner?.let { !model.ownsLocalDraft(it) } == true) enable(false)
    }

    private fun snapshot() = JSONObject().apply {
        for ((key, field) in recipients) put(key, field.text.toString())
        put("subject", subject.text.toString())
        put("body", body.text.toString())
        put("parent", draft.label("parent"))
        put("returnUnified", draft.optBoolean("returnUnified"))
        put("receipt", receipt.checked)
        put("warnedSubject", warnedSubject)
        put("uncertain", uncertain)
        put("expanded", recipients.getValue("cc").visibility == View.VISIBLE)
        put("attachments", JSONArray().apply { attachments.objects().forEach { put(it) } })
        put("composeOwner", JSONObject().put("host",owner.first).put("user",owner.second))
        put("localOwner", localOwner ?: JSONObject.NULL)
        put("localCreateToken", createToken)
        put("localSaveUncertain", localSaveUncertain())
        localReceipt()?.let { put("localDraft", it) }
    }

    private fun localReceipt(): JSONObject? {
        val retained = model.draft
        return if (retained?.optString("localCreateToken") == createToken) retained?.optJSONObject("localDraft")
            else draft.optJSONObject("localDraft")
    }
    private fun localSaveUncertain(): Boolean {
        val retained=model.draft
        return if (retained?.optString("localCreateToken")==createToken) retained?.optBoolean("localSaveUncertain") == true
            else draft.optBoolean("localSaveUncertain")
    }
    private fun hasContent() = body.text.isNotEmpty() || subject.text.isNotEmpty() ||
        attachments.length() != 0 || recipients.values.any { it.text.isNotEmpty() }

    fun retain() { model.draft = snapshot() }

    fun persistOnStop() {
        if (!current() || model.localDraftBusy.value) return
        // Attachment loading is cancelled on rotation; retain all edits and
        // already owned attachments even when the next file isn't ready.
        retain()
        if (model.busy.value || loading != null) return
        val owner = localOwner ?: return
        if (!model.ownsLocalDraft(owner) || localSaveUncertain() || (!hasContent() && localReceipt() == null)) return
        model.draft?.let { model.persistLocalDraftOnStop(owner, it) }
    }

    private fun saveLocal(closeAfter: Boolean, beforeSend: (() -> Unit)? = null) {
        val owner = localOwner ?: return failure("Local drafts unavailable")
        if (!current() || !model.ownsLocalDraft(owner) || model.busy.value || model.localDraftBusy.value || loading != null) return
        val previous = localReceipt()
        val fields = snapshot()
        if (beforeSend != null) fields.put("uncertain", true)
        model.draft = fields
        enable(false)
        if (!model.runLocalDraft("draft-save", owner, previous, fields) { outcome ->
            outcome.onSuccess { result ->
                val saved = result.getJSONObject("draft")
                if (model.draft === fields) fields.put("localDraft", saved).put("localSaveUncertain",false)
                // A rotated composer retains this exact model snapshot. Never
                // resend or close the replacement activity automatically.
                if (current()) {
                    uncertain = saved.optBoolean("uncertain")
                    if (beforeSend != null) beforeSend()
                    else if (closeAfter) {
                        close()
                        ui.notice(if (result.optString("durability") == "platform-limited")
                            "Local draft saved; power-loss durability is limited" else "Saved to Local drafts")
                    } else enable()
                }
            }.onFailure { error ->
                if (previous == null && model.draft === fields) fields.put("localSaveUncertain",true)
                if (current()) failure(if (previous==null) "Local draft save unconfirmed. Reopen Local drafts before discarding." else
                    error.message ?: "Local draft could not be saved")
                else if (model.draft === fields) model.events.trySend(JSONObject().put("error","Local draft could not be saved"))
            }
        }) enable()
    }

    private fun discardLocal() {
        val receipt = localReceipt()
        if (receipt == null) {
            if (localSaveUncertain()) popup = MailSheet(ui).setTitle("Close editor?")
                .setMessage("A previous save may have completed. Closing does not remove an unconfirmed local draft. Check Local drafts.")
                .setNegativeButton("Keep editing",null).setPositiveButton("Close") { _, _ -> if(current())close() }.show()
            else close()
            return
        }
        val owner = localOwner ?: return failure("Local draft account changed")
        if (model.localDraftBusy.value || loading != null || !current()) return
        popup = MailSheet(ui).setTitle("Delete saved local draft?")
            .setMessage("This removes the saved draft and its attachments from this device.")
            .setNegativeButton("Keep editing", null).setPositiveButton("Discard") { _, _ ->
                removeLocal(owner, receipt, sent = false)
            }.show()
    }

    fun completeSend() {
        val owner = localOwner
        val receipt = localReceipt()
        if (owner == null || receipt == null) { close(); ui.notice("Accepted by SMTP server"); return }
        removeLocal(owner, receipt, sent = true)
    }

    private fun removeLocal(owner: JSONObject, receipt: JSONObject, sent: Boolean) {
        if (!current() || model.localDraftBusy.value) return
        val fields = snapshot()
        model.draft = fields
        enable(false)
        if (!model.runLocalDraft("draft-delete", owner, receipt) { outcome ->
            val remove = outcome.isSuccess || sent
            val message = when {
                outcome.isSuccess && sent -> "Accepted by SMTP server"
                outcome.isSuccess -> "Local draft discarded"
                sent -> "Message sent; local draft could not be removed"
                else -> outcome.exceptionOrNull()?.message ?: "Local draft could not be discarded"
            }
            if (current()) {
                if (remove) { close(); ui.notice(message) } else failure(message)
            } else if (model.draft === fields) {
                if (remove) {
                    model.draft = null
                    model.events.trySend(JSONObject().put("localDraftClosed",message))
                } else model.events.trySend(JSONObject().put("error",message))
            }
        }) {
            if (sent) { close(); ui.notice("Message sent; local draft remains") }
            else failure("Local draft could not be discarded")
        }
    }

    private fun showFiles() {
        fileRows.removeAllViews()
        attachments.objects().forEachIndexed { index, file ->
            fileRows.addView(NativeSettingsRow(ui, ui.palette.settingsControls).apply {
                bind(file.getString("name"), value = if(file.optString("kind")=="rfc822")
                    "Original message · Remove" else "Remove") {
                    if (!model.busy.value) { attachments.remove(index); showFiles() }
                }
            })
        }
    }

    fun attach(uri: Uri) {
        if (model.busy.value || loading != null || !current()) return
        if (attachments.length() >= 16) return failure("Attach up to 16 files")
        val limit = 12 * 1024 * 1024 - attachments.objects().sumOf { it.optInt("size") }
        enable(false)
        loading = ui.lifecycleScope.launch {
            val job = coroutineContext[Job]
            val progress = launch {
                delay(300)
                if (current()) popup = MailSheet(ui).setTitle("Preparing attachment")
                    .setMessage("Waiting for the file to finish loading.")
                    .setOnDismissListener { if (loading === job) cancelAttachment() }
                    .setNegativeButton("Cancel", null).show()
            }
            val part = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = ui.contentResolver
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "attachment"
                    val bytes = requireNotNull(resolver.openInputStream(uri)).use { source ->
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(32768)
                        while (true) {
                            ensureActive()
                            val n = source.read(buffer)
                            if (n < 0) break
                            require(n > 0 && output.size() + n <= limit)
                            output.write(buffer, 0, n)
                        }
                        output.toByteArray()
                    }
                    JSONObject().put("name", name).put("type", resolver.getType(uri).orEmpty())
                        .put("size", bytes.size).put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
                }.getOrNull()
            }
            progress.cancel()
            loading = null
            popup?.dismiss()
            if (ui.editor !== this@Composer) return@launch
            enable()
            if (!current()) return@launch
            if (part == null) failure("Cannot attach file. Total limit is 12 MiB.")
            else { attachments.put(part); showFiles() }
        }
    }

    private fun cancelAttachment() {
        val pending = loading ?: return
        loading = null
        pending.cancel()
        if (current()) enable()
    }

    private fun confirm(retry: Boolean = false) {
        if (model.busy.value || model.localDraftBusy.value || loading != null) return
        if (!current()) return failure("The sending account changed. Reopen the composer.")
        if (localReceipt() == null && localSaveUncertain())
            return failure("Local draft save unconfirmed. Save again or reopen Local drafts before sending.")
        if (subject.text.isBlank() && !warnedSubject) {
            warnedSubject = true
            popup = MailSheet(ui).setMessage("Continue without a subject?")
                .setNegativeButton("Edit subject") { _, _ -> subject.requestFocus() }
                .setPositiveButton("Continue") { _, _ -> confirm() }.show()
            return
        }
        if (listOf("to", "cc", "bcc").all { recipients.getValue(it).text.isBlank() }) {
            recipients.getValue("to").requestFocus()
            return failure("Add a recipient before sending.")
        }
        uncertain = uncertain || localReceipt()?.optBoolean("uncertain") == true
        if (uncertain && !retry) {
            popup = MailSheet(ui).setTitle("Send another copy?")
                .setMessage("The previous attempt may have succeeded. Check Sent before trying again.")
                .setNegativeButton("Cancel", null).setPositiveButton("Continue") { _, _ ->
                    confirm(retry = true)
                }.show()
            return
        }
        val signed = model.page.value.label("signedIn")
        val saved = model.outgoing()
        val builder = MailSheet(ui).setTitle("Send message").setNegativeButton("Cancel", null)
        val login = saved ?: JSONObject()
        var group: CredentialFieldGroup<Login>? = null
        if (signed.isNotEmpty() || saved != null) {
            builder.setMessage("Send from " + signed.ifEmpty { saved?.label("from").orEmpty() } + "?")
        } else {
            val specs = Login.entries.map {
                CredentialFieldSpec(it, it.label, if (it == Login.PASSWORD) CredentialKeyboard.PASSWORD else CredentialKeyboard.TEXT)
            }
            val credentials = CredentialFieldGroup(ui, ui.controls, specs) { id, text -> login.put(id.key, text) }
            group = credentials
            credentials.bind(Login.entries.map { CredentialFieldState(it, "") })
            builder.setView(ui.withLocalMailAccess(credentials.view))
        }
        popup = builder.setOnDismissListener { group?.close() }.setPositiveButton("Send") { _, _ ->
            if (current() && !model.busy.value && !model.localDraftBusy.value && loading == null) {
                if (localReceipt() == null && localSaveUncertain()) {
                    failure("Local draft save unconfirmed. Save again or reopen Local drafts before sending.")
                    return@setPositiveButton
                }
                val submit = {
                    uncertain = true
                    enable(false)
                    retain()
                    model.send("submit", login, changes = model.draft)
                }
                if (localReceipt() != null) saveLocal(closeAfter = false, beforeSend = submit)
                else submit()
            }
        }.show()
    }

    fun enable(enabled: Boolean = true) {
        fun bind(view: android.view.View) {
            view.isEnabled = enabled
            if (view is ViewGroup) for (i in 0 until view.childCount) bind(view.getChildAt(i))
        }
        if (enabled && (loading != null || model.localDraftBusy.value || !current())) return
        if (enabled) uncertain = uncertain || localReceipt()?.optBoolean("uncertain") == true
        bind(column)
        bindReceipt(receipt.checked, enabled)
    }

    fun failure(message: String) {
        enable()
        if (message.startsWith("Delivery uncertain")) uncertain = true
        popup = MailSheet(ui).setMessage(message).setPositiveButton("OK", null).show()
    }

    fun close() {
        // True close/discard retires the composer token. Activity recreation
        // only releases the view and deliberately does not retire it.
        if (model.draft?.optString("localCreateToken") == createToken)
            model.draft?.remove("localCreateToken")
        draft.remove("localCreateToken")
        model.draft = null
        ui.editor = null
        release()
        if (draft.optBoolean("returnUnified")) model.finishUnifiedCompose()
        ui.mailbox()
    }

    override fun onDestroy(owner: LifecycleOwner) = release()

    private fun release() {
        released = true
        ui.lifecycle.removeObserver(this)
        loading?.cancel()
        loading = null
        popup?.dismiss()
        toggle.close()
    }
}
