package smallthingz.ui.zfm

internal data class ZfmHomePaneWidths(val leading: Int, val trailing: Int)

internal fun zfmHomePaneWidths(
    landscape: Boolean,
    contentWidth: Int,
    viewportHeight: Int,
    minimumViewportHeight: Int,
    leadingWidth: Int,
    minimumCategoryWidth: Int,
    gap: Int,
): ZfmHomePaneWidths? {
    if (!landscape || viewportHeight < minimumViewportHeight) return null
    val trailing = contentWidth - leadingWidth - gap
    if (trailing < minimumCategoryWidth * 3) return null
    return ZfmHomePaneWidths(leadingWidth, trailing)
}
