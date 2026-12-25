package smallthingz.ui.zfm

/** A laid-out grid item's index and vertical bounds in viewport-local pixels. */
data class ZfmGridViewportRow(val index: Int, val top: Int, val bottom: Int)

/** Geometry only; the caller supplies eligible file indices and owns any restoration decision. */
object ZfmGridViewportAnchor {
    /**
     * Prefer a fully visible eligible item nearest the logical starting edge: bottom for
     * [reverseLayout], top otherwise. If none fits, prefer the greatest visible intersection,
     * then that same edge. Equal geometry chooses the smallest index, independent of input order.
     *
     * [viewportTop] and [viewportBottom] are the already clipped content edges, in the same local
     * coordinates as [rows]. Negative edges clamp to zero; an empty/reversed viewport returns
     * null. Invalid indices/bounds, ineligible items and items only touching an edge are ignored.
     */
    fun select(
        rows: List<ZfmGridViewportRow>,
        eligibleIndices: Set<Int>,
        viewportTop: Int,
        viewportBottom: Int,
        reverseLayout: Boolean,
    ): Int? {
        val start = viewportTop.coerceAtLeast(0)
        val end = viewportBottom.coerceAtLeast(0)
        if (end <= start) return null

        var selected: ZfmGridViewportRow? = null
        var selectedFull = false
        var selectedIntersection = 0L
        var selectedEdge = 0
        for (row in rows) {
            if (row.index < 0 || row.index !in eligibleIndices || row.bottom <= row.top) continue
            val visibleTop = maxOf(start, row.top)
            val visibleBottom = minOf(end, row.bottom)
            if (visibleBottom <= visibleTop) continue
            val full = row.top >= start && row.bottom <= end
            val intersection = visibleBottom.toLong() - visibleTop.toLong()
            val edge = if (reverseLayout) visibleBottom else visibleTop
            val previous = selected
            val better = when {
                previous == null -> true
                full != selectedFull -> full
                !full && intersection != selectedIntersection -> intersection > selectedIntersection
                edge != selectedEdge -> if (reverseLayout) edge > selectedEdge else edge < selectedEdge
                else -> row.index < previous.index
            }
            if (better) {
                selected = row
                selectedFull = full
                selectedIntersection = intersection
                selectedEdge = edge
            }
        }
        return selected?.index
    }
}
