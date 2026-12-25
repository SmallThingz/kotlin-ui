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
    private val centerBar: View,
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

    private class GroupSize(var naturalWidth: Int = 0, var width: Int = 0, var height: Int = 0)
    private val leading = GroupSize()
    private val trailing = GroupSize()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        // Measure the retained groups by their actual action sizes. Main's
        // merged surface can contain variable-width actions and stacks itself.
        // A single natural cell is enough to request that existing stack path.
        val unbounded = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        fun size(group: NativeMergedActionLayout, result: GroupSize) {
            if (group.visibility == GONE) {
                result.naturalWidth = 0
                result.width = 0
                result.height = 0
                return
            }
            group.measure(unbounded, unbounded)
            val naturalWidth = group.measuredWidth
            val rows = group.actionSurface.pointerContent
            var widest = 0
            for (index in 0 until rows.childCount) {
                val child = rows.getChildAt(index)
                if (child.visibility != GONE) widest = maxOf(widest, child.measuredWidth)
            }
            val assignedWidth = if (naturalWidth <= width) naturalWidth else minOf(width, widest)
            group.measure(MeasureSpec.makeMeasureSpec(assignedWidth, MeasureSpec.EXACTLY), unbounded)
            result.naturalWidth = naturalWidth
            result.width = assignedWidth
            result.height = group.measuredHeight
        }
        size(leadingGroup, leading)
        size(trailingGroup, trailing)
        centerBar.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), unbounded)
        val actualBarHeight = maxOf(barHeightPx, centerBar.measuredHeight)
        leadingParams.width = leading.width
        trailingParams.width = trailing.width
        fun insetFor(rowWidth: Int) = ((width - rowWidth) / 2).coerceIn(0, edgeInsetPx)
        // Absolute symmetric margins avoid stale resolved relative margins on RTL relayout.
        leadingParams.leftMargin = insetFor(leading.width)
        leadingParams.rightMargin = leadingParams.leftMargin
        trailingParams.leftMargin = insetFor(trailing.width)
        trailingParams.rightMargin = trailingParams.leftMargin
        fun fitsBesideCenter(group: GroupSize) =
            group.height <= actualBarHeight &&
                width >= 2L * (edgeInsetPx + group.naturalWidth) + centerTargetWidthPx

        val leadingInline = fitsBesideCenter(leading)
        leadingParams.topMargin = if (leadingInline) (actualBarHeight - leading.height) / 2 else actualBarHeight
        trailingParams.topMargin = when {
            fitsBesideCenter(trailing) -> (actualBarHeight - trailing.height) / 2
            !leadingInline && leading.width > 0 &&
                width < leadingParams.leftMargin + leading.width + trailing.width + trailingParams.rightMargin ->
                actualBarHeight + leading.height
            else -> actualBarHeight
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
