package app.smallthingz.bettermail

import android.util.Patterns
import smallthingz.ui.icons.MaterialRoundedIcon as Glyph
import smallthingz.ui.R as MailUi
import org.json.JSONObject
import smallthingz.ui.common.CredentialFieldGroup
import smallthingz.ui.common.CredentialFieldSpec
import smallthingz.ui.common.CredentialFieldState
import smallthingz.ui.common.CredentialKeyboard
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.components.NativeSettingsRow
import smallthingz.ui.components.NativeUiAppearance

private enum class ServerField { FROM, HOST, USER, PASSWORD }

internal fun MainActivity.serverSettings() {
    val index = model.settingsIndex
    val account = model.settingsAccount() ?: return settings()
    val user = account.user
    val host = account.host
    val automatic = account.automatic
    val outgoing = account.outgoing
    fun valid() = !model.busy.value && model.settingsIndex == index &&
        model.settingsAccount()?.let { it.user == user && it.host == host && it.automatic == automatic && it.pending == account.pending } == true
    val smtp = when {
        !automatic -> outgoing?.label("host").orEmpty()
        host.equals("imap.gmail.com", true) || host.equals("imap.googlemail.com", true) -> "smtp.gmail.com"
        else -> "smtp.office365.com"
    }
    val recipe = NativeUiAppearance.Default.groupSurfaces.settingsGroup
    val group = recipe.create(this)
    recipe.bind(group, palette)
    fun row(title: String, detail: String, edit: (() -> Unit)? = null) {
        val row = NativeSettingsRow(this, palette.settingsControls)
        val icon = when (title) {
            "Incoming server" -> MailUi.drawable.ic_inbox
            "Outgoing server" -> MailUi.drawable.ic_send
            else -> MailUi.drawable.ic_group
        }
        row.bind(title, detail, if (title == "Remove account") glyph(Glyph.Delete) else getDrawable(icon), onClick = edit)
        val divider = group.pointerContent.childCount > 0
        group.addRow(row, NativeGroupLayout.LayoutParams(-1, -2).apply { dividerTop = divider })
    }
    fun edit(sending: Boolean): (() -> Unit)? {
        if (automatic) return null
        return {
            if (valid()) {
                editServer(sending, user, host, outgoing, ::valid)
            }
        }
    }
    if (account.pending) {
        row("Sign in", user) { if (valid()) { mailbox(); model.signIn(index) } }
    } else {
        row(user, if (automatic) "OAuth" else "App password")
        row("Incoming server", "$host · IMAP · TLS · 993", edit(false))
        val security = if (automatic) "STARTTLS · 587" else "TLS · 465"
        row("Outgoing server", if (smtp.isBlank()) "Set up SMTP" else "$smtp · SMTP · $security", edit(true))
    }
    row("Remove account", "") {
        if (valid()) MailSheet(this).setTitle("Remove account?")
            .setMessage("Remove $user and its cached mail from this device?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Remove") { _, _ -> if (valid()) { mailbox(); model.forget(index) } }
            .show()
    }
    showPage("Account settings", group, "servers", onBack = { settings() })
}

private fun MainActivity.editServer(sending: Boolean, user: String, host: String, outgoing: JSONObject?, valid: () -> Boolean) {
    val specs = buildList {
        if (sending) add(CredentialFieldSpec(ServerField.FROM, "From address", CredentialKeyboard.TEXT))
        add(CredentialFieldSpec(ServerField.HOST, if (sending) "SMTP server" else "IMAP server", CredentialKeyboard.URI))
        add(CredentialFieldSpec(ServerField.USER, "Username", CredentialKeyboard.TEXT))
        add(CredentialFieldSpec(ServerField.PASSWORD, "App password"))
    }
    // Keep secrets out of the editable form, including when both servers use the same username.
    val values = mutableMapOf(
        ServerField.HOST to if (sending) outgoing?.label("host").orEmpty() else host,
        ServerField.USER to if (sending) outgoing?.label("user").orEmpty().ifBlank { user } else user,
        ServerField.FROM to outgoing?.label("from").orEmpty().ifBlank { user.takeIf { '@' in it }.orEmpty() },
    )
    var passwordFor: Pair<String, String>? = null
    fun identity() = values.getValue(ServerField.HOST).trim() to values.getValue(ServerField.USER).trim()
    val form = CredentialFieldGroup(this, controls, specs) { id, value ->
        values[id] = value
        if (id == ServerField.PASSWORD) passwordFor = identity()
    }
    fun bind(validate: Boolean): Boolean {
        val fields = specs.map { spec ->
            val value = values[spec.id].orEmpty()
            val error = when {
                !validate -> null
                value.isBlank() -> "Required"
                spec.id == ServerField.FROM && !Patterns.EMAIL_ADDRESS.matcher(value.trim()).matches() -> "Check address"
                spec.id == ServerField.HOST && value.trim().any { it.isWhitespace() || it in "/:@?#" } -> "Enter just the host name"
                spec.id == ServerField.PASSWORD && passwordFor != identity() -> "Re-enter for this server and username"
                else -> null
            }
            if (error != null && spec.id == ServerField.PASSWORD) values.remove(spec.id)
            CredentialFieldState(spec.id, values[spec.id].orEmpty(), error = error)
        }
        form.bind(fields)
        return fields.none { it.error != null }
    }
    bind(false)
    showPage(if (sending) "SMTP · TLS · 465" else "IMAP · TLS · 993", withLocalMailAccess(form.view), "servers",
        onBack = { serverSettings() }, action = if (sending) "Save" else "Connect", submit = submit@{
        if (model.busy.value || !bind(true)) return@submit
        if (!valid()) {
            mailbox()
            notice("Account changed. Reopen settings.")
            return@submit
        }
        val (server, username) = identity()
        val login = JSONObject().put("host", server).put("user", username)
            .put("password", values.getValue(ServerField.PASSWORD))
        if (sending) model.saveOutgoing(login.put("from", values.getValue(ServerField.FROM).trim()))
        else {
            if (server == host && username == user && outgoing != null) login.put("smtp", outgoing)
            model.send("connect", login)
        }
        mailbox()
    }, cleanup = { form.close(); values.clear() })
}
