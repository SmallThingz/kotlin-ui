package smallthingz.ui.email

import org.json.JSONObject

/** Visible page projection and selection ownership, independent of toolbar/reader state. */
class MessageListProjection {
    var items: List<JSONObject> = emptyList()
        private set
    private var previousPage: JSONObject? = null
    private var previousQuery = ""
    private var previousLabels: List<String> = emptyList()
    private var previousOrderKey: Any? = null
    private var previousSelection: Set<Int> = emptySet()

    private data class Account(val host: String, val user: String)
    private data class Scope(val owner: Account, val folder: String)

    private fun account(host: Any?, user: Any?): Account? {
        val h = host as? String ?: return null
        val u = user as? String ?: return null
        // Compare the exact account tuple, not a normalized spelling.
        return if (h.isBlank() || u.isBlank()) null else Account(h, u)
    }

    // The protocol emits integer indices, not JSON strings or floating
    // point numbers. Never let JSONObject.optInt coerce a malformed record
    // into a valid selection identity (or truncate/wrap a large Long).
    private fun strictKey(raw: Any?): String? = (raw as? String)?.takeIf { it.isNotBlank() }

    private fun scope(page: JSONObject): Scope? {
        if (page.optBoolean("unified")) return null
        val folderIndex = strictId(page.opt("folder")) ?: return null
        val folder = strictKey(page.optJSONArray("folders")?.optJSONObject(folderIndex)?.opt("key"))
            ?: return null
        // The backend can emit the explicit draft owner or the cached account
        // tuple. Both contain host + user. A signed-in username alone cannot
        // distinguish two servers; contradictory or malformed supplied owners
        // must not authorize retaining a selection across page revisions.
        val draft = page.optJSONObject("draftOwner")?.let { account(it.opt("host"), it.opt("user")) }
        val cached = page.optJSONArray("owner")?.takeIf { it.length() == 2 }
            ?.let { account(it.opt(0), it.opt(1)) }
        if ((page.has("draftOwner") && draft == null) || (page.has("owner") && cached == null) ||
            (draft != null && cached != null && draft != cached)) return null
        val owner = draft ?: cached ?: return null
        return Scope(owner, folder)
    }

    private fun rows(page: JSONObject) = page.optJSONArray("rows")?.let { array ->
        List(array.length()) { array.optJSONObject(it) }.filterNotNull()
    }.orEmpty()

    private fun label(row: JSONObject, name: String) =
        if (row.isNull(name)) "" else row.optString(name)

    private fun uniqueIdentities(rows: List<JSONObject>): Map<Int, String> {
        val pairs = rows.mapNotNull { row ->
            val id = strictId(row.opt("id"))
            val key = strictKey(row.opt("key"))
            if (id != null && key != null) id to key else null
        }
        // An incomplete or coercible malformed row still makes a repeated
        // ID or key ambiguous. Count both broad identity domains before
        // discarding invalid pairs; broad counts never authorize retention.
        val idCounts = rows.map { it.optInt("id", -1) }.filter { it >= 0 }.groupingBy { it }.eachCount()
        val keyCounts = rows.map { label(it, "key") }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount()
        return pairs.filter { idCounts[it.first] == 1 && keyCounts[it.second] == 1 }.toMap()
    }

    /** Return true only when one adapter notification is needed. */
    fun update(
        page: JSONObject, query: String, labels: List<String>, selection: MutableSet<Int>,
        orderKey: Any? = null,
        refreshOrigin: JSONObject? = null,
        order: (List<JSONObject>) -> List<JSONObject> = { rows ->
            rows.groupBy {
                it.optInt("accountIndex", -1) to label(it, "thread").ifEmpty { it.optInt("id", -1) }
            }.values.flatten()
        },
    ): Boolean {
        val oldPage = previousPage
        val reproject = oldPage !== page || previousQuery != query || previousLabels != labels ||
            previousOrderKey != orderKey
        if (reproject) {
            val samePage = oldPage === page
            val sameWarmScope = oldPage != null && page.optBoolean("warmed") &&
                scope(oldPage)?.let { it == scope(page) } == true
            // Only a host-owned exact preceding page receipt permits a
            // refresh (not arbitrary new JSON) to retain selections.
            fun pageNumber(raw: Any?): Long? = when (raw) {
                is Int -> raw.toLong().takeIf { it > 0 }
                is Long -> raw.takeIf { it > 0 }
                else -> null
            }
            val sameRefreshScope = oldPage != null && oldPage === refreshOrigin &&
                scope(oldPage)?.let { it == scope(page) } == true &&
                pageNumber(oldPage.opt("number"))?.let { it == pageNumber(page.opt("number")) } == true
            val retain = selection.isNotEmpty() && !page.optBoolean("unified") &&
                (samePage || sameWarmScope || sameRefreshScope)
            val sourceRows = rows(page)
            val oldIdentities = if (retain) uniqueIdentities(if (samePage) sourceRows else rows(oldPage!!))
                else emptyMap()
            val selectedKeys = if (retain) {
                val visibleOldIds = items.mapTo(hashSetOf()) { it.optInt("id", -1) }
                selection.mapNotNullTo(hashSetOf()) { id -> oldIdentities[id]?.takeIf { id in visibleOldIds } }
            } else emptySet()
            items = order(sourceRows.filter {
                label(it, "sender").contains(query, true) || label(it, "subject").contains(query, true) ||
                    label(it, "preview").contains(query, true) ||
                    labels.getOrNull(it.optInt("accountIndex", -1)).orEmpty().contains(query, true)
            })
            selection.clear()
            if (selectedKeys.isNotEmpty()) {
                val nextIdentities = if (samePage) oldIdentities else uniqueIdentities(sourceRows)
                for (row in items) {
                    val id = row.optInt("id", -1)
                    if (nextIdentities[id]?.let { it in selectedKeys } == true) selection.add(id)
                }
            }
            previousPage = page
            previousQuery = query
            previousLabels = labels.toList()
            previousOrderKey = orderKey
        }
        val selectionChanged = previousSelection != selection
        if (selectionChanged) previousSelection = selection.toSet()
        return reproject || selectionChanged
    }

    /** An on-screen row owns the exact page and row objects used to bind it.
     * A recycled numeric ID is not a message identity. */
    class ActionBinding internal constructor(internal val page: JSONObject, internal val row: JSONObject) {
        override fun equals(other: Any?) = other is ActionBinding && page === other.page && row === other.row
        override fun hashCode() = 31 * System.identityHashCode(page) + System.identityHashCode(row)
    }

    fun actionBinding(row: JSONObject): ActionBinding? =
        previousPage?.takeIf { items.any { it === row } }?.let { ActionBinding(it, row) }

    fun admitsAction(binding: ActionBinding?, page: JSONObject, id: Int): Boolean =
        binding != null && binding.page === page && previousPage === page &&
            exactActionRow(page, binding.row, id) && items.any { it === binding.row }

    companion object {
        private fun strictId(raw: Any?): Int? = when (raw) {
            is Byte -> raw.toInt()
            is Short -> raw.toInt()
            is Int -> raw
            is Long -> raw.takeIf { it in 0L..Int.MAX_VALUE.toLong() }?.toInt()
            else -> null
        }?.takeIf { it >= 0 }

        private fun exactActionRow(page: JSONObject, row: JSONObject, id: Int): Boolean {
            if (id < 0 || page.optJSONArray("rows")?.optJSONObject(id) !== row) return false
            return strictId(row.opt("id")) == id && (row.opt("key") as? String)?.isNotBlank() == true
        }

        fun admitsReaderAction(bound: JSONObject, live: JSONObject, row: JSONObject): Boolean {
            if (bound !== live) return false
            val selected = strictId(live.opt("selected")) ?: return false
            return exactActionRow(live, row, selected)
        }
    }

    fun emptyMessage(query: String): String? =
        if (items.isNotEmpty()) null else if (query.isBlank()) "No messages" else "No matches"
}
