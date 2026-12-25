package app.smallthingz.bettermail

import org.json.JSONObject

/** The server still owns pagination. This setting orders only the visible page. */
internal enum class MailPageOrder(val title: String) {
    Server("Server order"), Newest("Newest first"), Oldest("Oldest first"),
    Sender("Sender A–Z"), Subject("Subject A–Z")
}

internal fun orderMailPage(rows: List<JSONObject>, order: MailPageOrder): List<JSONObject> {
    // Keep existing account/thread blocks intact; stable sorting changes only
    // the order of those blocks, never message IDs or order inside a thread.
    val groups = rows.groupBy { it.optInt("accountIndex", -1) to it.label("thread").ifEmpty { it.optInt("id", -1) } }.values
    val ordered = when (order) {
        MailPageOrder.Server -> groups.toList()
        MailPageOrder.Newest, MailPageOrder.Oldest -> groups.sortedWith(Comparator { a, b ->
            val left = a.first()
            val right = b.first()
            val missing = left.isNull("date").compareTo(right.isNull("date"))
            if (missing != 0) missing else {
                val l = left.optLong("date")
                val r = right.optLong("date")
                if (order == MailPageOrder.Newest) r.compareTo(l) else l.compareTo(r)
            }
        })
        MailPageOrder.Sender, MailPageOrder.Subject -> groups.sortedWith(Comparator { a, b ->
            val key = if (order == MailPageOrder.Sender) "sender" else "subject"
            val l = a.first().label(key)
            val r = b.first().label(key)
            val missing = l.isBlank().compareTo(r.isBlank())
            if (missing != 0) missing else l.compareTo(r, ignoreCase = true)
        })
    }
    return ordered.flatten()
}
