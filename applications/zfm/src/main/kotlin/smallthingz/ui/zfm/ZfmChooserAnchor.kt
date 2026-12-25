package smallthingz.ui.zfm

/** Physical content coordinates, independent of Android View or any storage/backend identity. */
internal data class ZfmChooserRootBounds(val key: String, val top: Long, val bottom: Long)
internal data class ZfmChooserVisibleRoot(val key: String, val offset: Long)
internal data class ZfmChooserAnchor(
    val visible: List<ZfmChooserVisibleRoot>, val scrollY: Int, val fullyVisibleFocusKey: String? = null,
)

internal object ZfmChooserAnchors {
    fun <T> physicalOrder(logical: List<T>, bottomFirst: Boolean): List<T> =
        if (bottomFirst) logical.reversed() else logical.toList()

    fun capture(
        rows: List<ZfmChooserRootBounds>, scrollY: Int, viewportHeight: Int, bottomFirst: Boolean,
        clipTop: Int = 0, clipBottom: Int = 0, focusedKey: String? = null,
    ): ZfmChooserAnchor {
        val start = scrollY.toLong() + clipTop.coerceAtLeast(0)
        val end = scrollY.toLong() + viewportHeight - clipBottom.coerceAtLeast(0)
        val visible = if (end <= start) emptyList() else rows.filter {
            it.bottom > it.top && it.bottom > start && it.top < end
        }.sortedBy { it.top }
        val candidates = ArrayList<ZfmChooserVisibleRoot>(visible.size)
        var fullyVisibleFocusKey: String? = null
        for (row in physicalOrder(visible, bottomFirst)) {
            val candidate = ZfmChooserVisibleRoot(row.key, row.top - scrollY)
            if (row.key == focusedKey) {
                candidates.add(0, candidate)
                if (row.top >= start && row.bottom <= end) fullyVisibleFocusKey = row.key
            } else candidates.add(candidate)
        }
        return ZfmChooserAnchor(candidates, scrollY, fullyVisibleFocusKey)
    }

    fun restore(
        anchor: ZfmChooserAnchor, rows: List<ZfmChooserRootBounds>, maximum: Int, viewportHeight: Int,
        clipTop: Int = 0, clipBottom: Int = 0, currentFocusKey: String? = null,
    ): Int {
        val limit = maximum.coerceAtLeast(0)
        val live = rows.filter { it.bottom > it.top }.associateBy { it.key }
        val survivor = anchor.visible.firstOrNull { it.key in live }
            ?: return anchor.scrollY.coerceIn(0, limit)
        val row = live.getValue(survivor.key)
        val target = (row.top - survivor.offset).coerceIn(0L, limit.toLong())
        val start = target + clipTop.coerceAtLeast(0)
        val end = target + viewportHeight - clipBottom.coerceAtLeast(0)
        if (end <= start) return target.toInt()

        // Preserve full visibility for the same focus owner when it fits. Other anchors
        // keep even a partial intersection, or reveal the nearer edge when wholly hidden.
        val delta = when {
            survivor.key == anchor.fullyVisibleFocusKey && survivor.key == currentFocusKey &&
                row.bottom - row.top <= end - start -> 0L.coerceIn(row.bottom - end, row.top - start)
            row.top >= end -> minOf(row.bottom - end, row.top - start)
            row.bottom <= start -> maxOf(row.top - start, row.bottom - end)
            else -> 0L
        }
        return (target + delta).coerceIn(0L, limit.toLong()).toInt()
    }
}

/** One opening only. Reattachment and input can never rearm its initial placement. */
internal class ZfmChooserPlacementGate(private val opening: Long) {
    internal data class Ticket(val opening: Long, val attachment: Long, val window: Long, val input: Long)
    private var attachment = 0L
    private var window = 0L
    private var input = 0L
    private var attached = false
    private var closed = false
    private var initial = true
    val awaitsInitialPlacement get() = initial

    fun attach() { if (!closed) { attachment++; attached = true } }
    fun detach() { attachment++; attached = false; initial = false }
    fun windowChanged(focused: Boolean) { window++; if (!focused) initial = false }
    fun input() { input++; initial = false }
    fun close() { closed = true; detach() }
    fun ticket(): Ticket? = if (attached && !closed) Ticket(opening, attachment, window, input) else null
    fun accepts(candidate: Ticket?): Boolean = candidate != null && candidate == ticket()

    /** Called exactly at the first usable committed layout, even when its ticket was retired. */
    fun commitInitial(ticket: Ticket?): Boolean {
        val place = initial && accepts(ticket)
        initial = false
        return place
    }
}
