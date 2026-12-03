package smallthingz.ui.reverb

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import kotlin.math.roundToInt
import smallthingz.ui.components.NativeMergedActionLayout
import smallthingz.ui.components.NativeToolbarBackground

/** Ready for FrameLayout.addView(view). Retains the supplied controls, callbacks and focus. */
fun ReverbTheme.compactProductHeader(
    centerBar: ReverbTopBar,
    leadingGroup: NativeMergedActionLayout,
    trailingGroup: NativeMergedActionLayout,
): View {
    val appearance = ReverbDesign.appearance
    val toolbar = appearance.toolbars
    val scale = density.density
    return CompactProductHeaderLayout(
        centerBar = centerBar,
        leadingGroup = leadingGroup,
        trailingGroup = trailingGroup,
        edgeInsetPx = (toolbar.compactEdgeInsetDp * scale).roundToInt(),
        actionSizePx = (appearance.buttons.raisedIcon.surface.minimumWidthDp * scale).roundToInt(),
        barHeightPx = toolbar.compactHeightPx(scale),
        centerTargetWidthPx = (toolbar.action.minimumTargetDp * scale).roundToInt(),
    ).also { header -> NativeToolbarBackground(header, toolbar, palette) }
}

private class CompactProductHeaderLayout(
    centerBar: View,
    private val leadingGroup: NativeMergedActionLayout,
    private val trailingGroup: NativeMergedActionLayout,
    private val edgeInsetPx: Int,
    private val actionSizePx: Int,
    private val barHeightPx: Int,
    private val centerTargetWidthPx: Int,
) : FrameLayout(centerBar.context) {
    private val leadingParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, Gravity.START)
    private val trailingParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, Gravity.END)

    init {
        require(actionSizePx > 0 && centerTargetWidthPx > 0)
        require(edgeInsetPx >= 0 && barHeightPx >= actionSizePx)
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(centerBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(leadingGroup, leadingParams)
        addView(trailingGroup, trailingParams)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val leadingWidth = visibleActionWidth(leadingGroup)
        val trailingWidth = visibleActionWidth(trailingGroup)
        // A one-cell width lets each merged surface stack its own retained buttons.
        val leadingHeight = if (leadingWidth > width) leadingWidth else actionSizePx
        leadingParams.width = if (leadingWidth > width) actionSizePx else leadingWidth
        trailingParams.width = if (trailingWidth > width) actionSizePx else trailingWidth
        fun insetFor(rowWidth: Int) = ((width - rowWidth) / 2).coerceIn(0, edgeInsetPx)
        // Absolute symmetric margins avoid stale resolved relative margins on RTL relayout.
        leadingParams.leftMargin = insetFor(leadingParams.width)
        leadingParams.rightMargin = leadingParams.leftMargin
        trailingParams.leftMargin = insetFor(trailingParams.width)
        trailingParams.rightMargin = trailingParams.leftMargin
        val inlineTop = (barHeightPx - actionSizePx) / 2
        fun fitsBesideCenter(groupWidth: Int) =
            width >= 2 * (edgeInsetPx + groupWidth) + centerTargetWidthPx

        val leadingInline = fitsBesideCenter(leadingWidth)
        leadingParams.topMargin = if (leadingInline) inlineTop else barHeightPx
        trailingParams.topMargin = when {
            fitsBesideCenter(trailingWidth) -> inlineTop
            !leadingInline && leadingWidth > 0 && width < 2 * edgeInsetPx + leadingWidth + trailingWidth ->
                barHeightPx + leadingHeight
            else -> barHeightPx
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun visibleActionWidth(group: NativeMergedActionLayout): Int {
        if (group.visibility == GONE) return 0
        val rows = group.actionSurface.pointerContent
        var width = 0
        for (index in 0 until rows.childCount) {
            if (rows.getChildAt(index).visibility != GONE) width += actionSizePx
        }
        return width
    }
}
