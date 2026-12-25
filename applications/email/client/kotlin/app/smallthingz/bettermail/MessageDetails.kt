package app.smallthingz.bettermail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.ContactsContract
import android.text.format.DateUtils
import org.json.JSONObject
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.components.NativeSettingsRow
import smallthingz.ui.components.NativeUiAppearance
import smallthingz.ui.icons.MaterialRoundedIcon as Glyph

private val roles = linkedMapOf("from" to "From", "to" to "To", "cc" to "Cc", "bcc" to "Bcc", "replyTo" to "Reply-To")
internal fun JSONObject.people(role: String) = optJSONObject("headers")?.optJSONArray(role)?.objects().orEmpty()

internal fun JSONObject.recipientSummary(account: String): String {
    var first = ""
    var count = 0
    var mine = ""
    for (role in listOf("to", "cc", "bcc")) for (person in people(role)) {
        val address = person.label("address")
        if (first.isEmpty()) first = roles.getValue(role) + " " + person.label("name").ifBlank { address }
        if (mine.isEmpty() && account.isNotBlank() && account.equals(address, true)) mine = roles.getValue(role) + " me"
        count++
    }
    if (count == 0) return "Details"
    return mine.ifEmpty { first } + if (count > 1) " +${count - 1}" else ""
}

internal fun MainActivity.messageDetails(page: JSONObject) {
    val envelope = page.getJSONArray("rows").getJSONObject(page.getInt("selected"))
    val recipe = NativeUiAppearance.Default.groupSurfaces.settingsGroup
    val content = recipe.create(this)
    recipe.bind(content, palette)
    fun item(title: String, detail: String, icon: Glyph, action: (() -> Unit)? = null) {
        val row = NativeSettingsRow(this, palette.settingsControls)
        row.bind(title, detail, glyph(icon), onClick = action)
        content.addRow(row, NativeGroupLayout.LayoutParams(-1, -2).apply { dividerTop = content.pointerContent.childCount > 0 })
    }
    val time = envelope.optLong("date", -1L)
    if (time >= 0) item("Date", DateUtils.formatDateTime(this, time,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY), Glyph.Info)
    val folder = page.optJSONArray("folders")?.optJSONObject(page.optInt("folder", -1))?.label("name")
    if (!folder.isNullOrBlank()) item(folder, model.activeUser, Glyph.Folder)
    val sheet = MailSheet(this).setTitle("Message details").setView(content)
    for ((role, label) in roles) {
        val people = page.people(role).ifEmpty {
            if (role == "from") listOf(JSONObject().put("address", envelope.label("address")).put("name", envelope.label("sender")))
            else emptyList()
        }
        for (person in people) {
            val address = person.label("address")
            val name = person.label("name").takeUnless { it.equals(address, true) }.orEmpty()
            val display = listOf(name, address).filter(String::isNotBlank).joinToString("\n")
            if (display.isBlank()) continue
            val me = address.isNotBlank() && address.equals(model.activeUser, true)
            item(if (me) "$label · me" else label, display, Glyph.ContentCopy,
                if (address.isBlank()) null else ({
                    sheet.dismiss()
                    choose(address, listOf("Copy address", "New message", "Add to contacts")) { index ->
                        when (index) {
                            0 -> getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Email", address))
                            1 -> if (model.page.value === page && !model.busy.value)
                                editor = Composer(this, JSONObject().put("to", address))
                            2 -> runCatching {
                                startActivity(Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)
                                    .putExtra(ContactsContract.Intents.Insert.EMAIL, address)
                                    .putExtra(ContactsContract.Intents.Insert.NAME, name))
                            }.onFailure { notice("No contacts app available") }
                        }
                    }
                }))
        }
    }
    sheet.show()
}
