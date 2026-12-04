package smallthingz.ui.gallery

import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.HorizontalScrollView
import kotlin.math.roundToInt


/** Presentation selected from measured localized text; never shrink text to keep the rail unscrolled. */
enum class GalleryEditorSaveLabelMode { Full, Short, Icon }

data class GalleryEditorSaveLayout(
    val labelMode: GalleryEditorSaveLabelMode,
    val saveWidthPx: Int,
    /** Available rail budget, not its measured width; null means an unbounded parent. */
    val railWidthBudgetPx: Int?,
)

/** Resolve mixed physical and relative margins the same way as the native parent layout. */
fun View.editorActionHorizontalMargins(): Int {
    if (visibility == View.GONE) return 0
    val margins = layoutParams as ViewGroup.MarginLayoutParams
    margins.resolveLayoutDirection(layoutDirection)
    return margins.leftMargin + margins.rightMargin
}

/** Keeps focus reveals synchronous while retaining native touch scrolling and accessibility. */
class GalleryEditorActionRail(context: Context) : HorizontalScrollView(context) {
    companion object {
        private fun targetWidth(density: Float) =
            (GalleryDesign.appearance.toolbars.action.minimumTargetDp * density).roundToInt().coerceAtLeast(1)

        /**
         * Gallery's fixed-edge action policy. [contentWidthPx] excludes the parent's horizontal
         * padding. [fixedStartWidthPx] excludes margins; [gapsAndMarginsPx] charges every margin
         * and the rail-to-Save gap exactly once. Label widths include native button padding.
         *
         * Keep one complete native middle target before choosing full text, short text, then
         * the icon as a genuine width fallback. A budget below that target does not claim a
         * physically fitting toolbar. When the command spans are supplied, prefer to expose all
         * fixed commands, or at least the history group, if using the Save icon makes that possible.
         * [toolbarWidthPx] is the parent's bounded toolbar width before padding, including for
         * AT_MOST. An unconstrained toolbar can use the full localized label.
         * Callers fit Compare against the ACTUAL measured rail,
         * including under AT_MOST, rather than against [GalleryEditorSaveLayout.railWidthBudgetPx].
         */
        @JvmOverloads
        fun idleSaveLayout(
            contentWidthPx: Int?,
            fixedStartWidthPx: Int,
            gapsAndMarginsPx: Int,
            fullLabelWidthPx: Int,
            shortLabelWidthPx: Int,
            density: Float,
            historySpanPx: Int = targetWidth(density),
            fixedCommandsSpanPx: Int = historySpanPx,
            toolbarWidthPx: Int? = null,
            fontScale: Float = 1f,
        ): GalleryEditorSaveLayout {
            require(contentWidthPx == null || contentWidthPx >= 0)
            require(fixedStartWidthPx >= 0)
            require(fullLabelWidthPx >= 0 && shortLabelWidthPx >= 0)
            require(historySpanPx >= 0 && fixedCommandsSpanPx >= 0)
            require(density.isFinite() && density > 0f)
            val target = targetWidth(density)
            val full = fullLabelWidthPx.coerceAtLeast(target)
            val short = shortLabelWidthPx.coerceAtLeast(target)
            val available = contentWidthPx?.let {
                (it.toLong() - fixedStartWidthPx - gapsAndMarginsPx).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            }
            fun fits(width: Int, rail: Int) = available == null || width.toLong() + rail <= available
            // Prefer all fixed actions, then Tools through Redo. If even the icon cannot expose
            // history, keep the prior compact policy and let the native rail scroll.
            val rail = when {
                fits(target, fixedCommandsSpanPx) -> fixedCommandsSpanPx
                fits(target, historySpanPx) -> historySpanPx
                else -> target
            }
            // In the narrow, enlarged editor use the Save copy glyph when the full action
            // name would crowd the command group. Preserve the one-target compact fallback.
            val preferIcon = toolbarWidthPx != null && toolbarWidthPx <= (320f * density).roundToInt() &&
                fontScale >= 2f && rail > target
            val mode = when {
                fits(full, rail) -> GalleryEditorSaveLabelMode.Full
                !preferIcon && fits(short, rail) -> GalleryEditorSaveLabelMode.Short
                else -> GalleryEditorSaveLabelMode.Icon
            }
            val width = when (mode) {
                GalleryEditorSaveLabelMode.Full -> full
                GalleryEditorSaveLabelMode.Short -> short
                GalleryEditorSaveLabelMode.Icon -> target
            }
            return GalleryEditorSaveLayout(mode, width, available?.let { (it - width).coerceAtLeast(0) })
        }
    }

    /** Width needed to expose fixed-size actions through [last] at the logical start, in LTR or RTL. */
    fun fixedCommandSpan(last: View): Int {
        if (visibility == GONE) return 0
        val row = getChildAt(0) as ViewGroup
        var width = paddingLeft + paddingRight
        if (row.visibility == GONE) return width
        width += row.editorActionHorizontalMargins() + row.paddingLeft + row.paddingRight
        val end = row.indexOfChild(last)
        require(end >= 0)
        var hasFixedAction = false
        for (index in 0 until row.childCount) {
            val action = row.getChildAt(index)
            if (action.visibility == GONE) continue
            if (index > end) {
                if (!hasFixedAction) {
                    // Only later actions remain. Keep one reachable native target.
                    width += action.editorActionHorizontalMargins() + targetWidth(resources.displayMetrics.density)
                } else if (isHorizontalFadingEdgeEnabled) width += horizontalFadingEdgeLength
                break
            }
            val params = action.layoutParams as MarginLayoutParams
            // These cells have exact native allocations before their first layout.
            require(params.width >= 0)
            width += action.editorActionHorizontalMargins() + params.width
            hasFixedAction = true
        }
        return width.coerceAtLeast(0)
    }

    init {
        // A size-change focus scroll must not outlive a later immediate action reveal.
        // Native focus navigation still chooses the target and reveals its full bounds.
        isSmoothScrollingEnabled = false
        isHorizontalScrollBarEnabled = true
        // Keep the overflow cue transient without changing the inset or action geometry.
        isScrollbarFadingEnabled = true
        scrollBarStyle = SCROLLBARS_INSIDE_INSET
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength((12f * resources.displayMetrics.density).roundToInt())
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                val forward = when (action) {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,
                    android.R.id.accessibilityActionScrollRight -> true
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
                    android.R.id.accessibilityActionScrollLeft -> false
                    else -> return super.performAccessibilityAction(host, action, args)
                }
                if (isNestedScrollingEnabled && dispatchNestedPrePerformAccessibilityAction(action, args)) return true
                if (!isEnabled) return false
                val child = getChildAt(0) ?: return false
                val viewport = width - paddingLeft - paddingRight
                val range = (child.width - viewport).coerceAtLeast(0)
                val target = if (forward) minOf(scrollX + viewport, range) else maxOf(0, scrollX - viewport)
                if (target == scrollX) return false
                // Native AX scrolling ignores isSmoothScrollingEnabled. Its pending animation
                // must not displace an action revealed by a subsequent focus request.
                scrollTo(target, 0)
                return true
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val content = getChildAt(0)
        if (content == null || content.visibility == GONE ||
            MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        // MATCH_PARENT content must not consume the scrollbar's reserved strip. First
        // measure its natural height, including scaled Compare text and full action targets.
        measureChildWithMargins(content, widthMeasureSpec, 0,
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), 0)
        val margins = content.layoutParams as MarginLayoutParams
        val desiredHeight = maxOf(suggestedMinimumHeight, content.measuredHeight +
            margins.topMargin + margins.bottomMargin + paddingTop + paddingBottom)
        val resolvedHeight = resolveSizeAndState(desiredHeight, heightMeasureSpec, 0)
        super.onMeasure(widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(resolvedHeight and MEASURED_SIZE_MASK, MeasureSpec.EXACTLY))
        setMeasuredDimension(measuredWidthAndState,
            resolvedHeight or (measuredHeightAndState and MEASURED_STATE_MASK))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val content = getChildAt(0)
        val previousWidth = content?.width ?: 0
        super.onLayout(changed, left, top, right, bottom)
        if (content == null || getChildAt(0) !== content || previousWidth <= 0 ||
            content.width == previousWidth || isInTouchMode || !hasWindowFocus()) return
        val focused = findFocus() ?: return
        if (focused === this || !focused.isEnabled || !focused.isShown) return
        // Removing Compare can move a surviving RTL action while the rail keeps its size.
        // Native layout clamps scrollX but does not reveal that already-focused descendant.
        focused.requestRectangleOnScreen(Rect().also(focused::getDrawingRect), true)
    }

    override fun requestChildRectangleOnScreen(child: View, rectangle: Rect, immediate: Boolean): Boolean =
        // This path calls smoothScrollBy directly, independently of isSmoothScrollingEnabled.
        super.requestChildRectangleOnScreen(child, Rect(rectangle), true)
}
