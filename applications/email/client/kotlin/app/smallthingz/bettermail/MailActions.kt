package app.smallthingz.bettermail

import org.json.JSONArray
import org.json.JSONObject

/** Keep a confirmation tied to its original account, folder and message keys. */
internal class MailActions(
    private val ui: MainActivity,
    private val page: JSONObject,
    private val folders: List<JSONObject>,
) {
    private val model = ui.model
    private val user = model.activeUser
    private val host = model.activeHost
    private val folder = page.optInt("folder", -1)
    private val targets = folders.filter { it.optInt("id") != folder }
    private val archive = setOf("archive", "archives", "all mail", "[gmail]/all mail", "[google mail]/all mail")
    private val junk = setOf("spam", "junk", "junk email", "junk e-mail", "[gmail]/spam", "[google mail]/spam")
    private val trash = setOf("trash", "deleted items", "bin", "[gmail]/trash", "[gmail]/bin", "[google mail]/trash")
    private fun JSONObject.name() = label("name").trim().lowercase()
    private val current = folders.getOrNull(folder)?.name()
    private val spamTarget = targets.singleOrNull { it.name() in junk }
    private val archiveTarget = targets.singleOrNull { it.name() in archive }
    val canArchive get() = current !in archive && archiveTarget != null
    val canSpam get() = current !in junk && spamTarget != null

    private fun valid(): Boolean {
        val live = model.page.value
        if (!model.busy.value && user == model.activeUser && host == model.activeHost &&
            (live === page || (live.optBoolean("warmed") && live.opt("folder") == page.opt("folder") &&
                live.getJSONArray("folders").objects().map { it.opt("key") } == folders.map { it.opt("key") } &&
                live.getJSONArray("rows").objects().map { it.opt("key") } ==
                    page.getJSONArray("rows").objects().map { it.opt("key") }))) return true
        ui.notice("Mailbox changed. Choose the messages again.")
        return false
    }

    fun batch(entries: List<JSONObject>, operation: String, destination: Int? = null, next: Int? = null) {
        if (entries.isEmpty() || !valid()) return
        val options = JSONObject().put("destination", destination).put("next", next)
        model.send("batch", JSONArray(entries.map { it.getString("key") }), operation, options)
    }

    fun markPageRead(entries: List<JSONObject>) {
        val count = entries.size
        MailSheet(ui).setTitle("Mark as read?")
            .setMessage(if (count == 1) "One unread message on this page." else "$count unread messages on this page.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Mark read") { _, _ -> batch(entries, "read") }.show()
    }

    fun move(entries: List<JSONObject>, copy: Boolean = false) {
        ui.choose(if (copy) "Copy to" else "Move to", targets.map { it.label("name") }) {
            if (copy) batch(entries, "copy", targets[it].getInt("id"))
            else transfer(entries, targets[it])
        }
    }

    fun archive(entries: List<JSONObject>) = archiveTarget?.let { transfer(entries, it) }

    fun spam(entries: List<JSONObject>) = spamTarget?.let { transfer(entries, it) }

    fun trash(entries: List<JSONObject>, next: Int? = null) {
        confirmMove(entries, "Trash") { batch(entries, "trash", next = next) }
    }

    private fun transfer(entries: List<JSONObject>, target: JSONObject) {
        val move = { batch(entries, "move", target.getInt("id")) }
        if (target.name() in junk || target.name() in trash || entries.any { it.optBoolean("star") }) {
            confirmMove(entries, target.label("name"), move)
        } else move()
    }

    private fun confirmMove(entries: List<JSONObject>, destination: String, move: () -> Unit) {
        val stars = entries.count { it.optBoolean("star") }
        val count = entries.size
        val summary = when {
            count == 1 && stars == 1 -> "this starred message"
            count == 1 -> "this message"
            stars == count -> "$count starred messages"
            stars > 0 -> "$count messages ($stars starred)"
            else -> "$count messages"
        }
        MailSheet(ui).setTitle("Move messages").setMessage("Move $summary to $destination?")
            .setNegativeButton("Cancel", null).setPositiveButton("Move") { _, _ -> move() }.show()
    }
}
