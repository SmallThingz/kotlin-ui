package smallthingz.ui.zfm

/** Physical content coordinates, independent of Android View or any storage/backend identity. */
internal data class ZfmChooserRootBounds(val key: String, val top: Long, val bottom: Long)
internal data class ZfmChooserVisibleRoot(val key: String, val offset: Long)
internal data class ZfmChooserAnchor(val visible: List<ZfmChooserVisibleRoot>, val scrollY: Int)

internal object ZfmChooserAnchors {
    fun <T> physicalOrder(logical: List<T>, bottomFirst: Boolean): List<T> =
        if (bottomFirst) logical.reversed() else logical.toList()

    fun capture(
        rows: List<ZfmChooserRootBounds>, scrollY: Int, viewportHeight: Int, bottomFirst: Boolean,
        clipTop: Int = 0, clipBottom: Int = 0,
    ): ZfmChooserAnchor {
        val start = scrollY.toLong() + clipTop.coerceAtLeast(0)
        val end = scrollY.toLong() + viewportHeight - clipBottom.coerceAtLeast(0)
        val visible = if (end <= start) emptyList() else rows.filter {
            it.bottom > it.top && it.bottom > start && it.top < end
        }.sortedBy { it.top }
        // Prefer the reading edge, but retain every visible candidate in case that key disappears.
        return ZfmChooserAnchor(physicalOrder(visible, bottomFirst).map {
            ZfmChooserVisibleRoot(it.key, it.top - scrollY)
        }, scrollY)
    }

    fun restore(
        anchor: ZfmChooserAnchor, rows: List<ZfmChooserRootBounds>, maximum: Int, viewportHeight: Int,
        clipTop: Int = 0, clipBottom: Int = 0,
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

        // Preserve even a partial intersection. For a hidden row, move just far enough
        // to show the whole row, or fill the viewport from the nearer edge of a tall row.
        val delta = when {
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
