package smallthingz.ui.gallery

import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.view.View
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

/** Keeps focus reveals synchronous while retaining native touch scrolling and accessibility. */
class GalleryEditorActionRail(context: Context) : HorizontalScrollView(context) {
    companion object {
        /**
         * Gallery's fixed-edge action policy. [contentWidthPx] excludes the parent's horizontal
         * padding. [fixedStartWidthPx] excludes margins; [gapsAndMarginsPx] charges every margin
         * and the rail-to-Save gap exactly once. Label widths include native button padding.
         *
         * Keep one complete native middle target before choosing full text, short text, then
         * the icon as a genuine width fallback. A budget below that target does not claim a
         * physically fitting toolbar. Callers fit Compare against the ACTUAL measured rail,
         * including under AT_MOST, rather than against [GalleryEditorSaveLayout.railWidthBudgetPx].
         */
        fun idleSaveLayout(
            contentWidthPx: Int?,
            fixedStartWidthPx: Int,
            gapsAndMarginsPx: Int,
            fullLabelWidthPx: Int,
            shortLabelWidthPx: Int,
            density: Float,
        ): GalleryEditorSaveLayout {
            require(contentWidthPx == null || contentWidthPx >= 0)
            require(fixedStartWidthPx >= 0 && gapsAndMarginsPx >= 0)
            require(fullLabelWidthPx >= 0 && shortLabelWidthPx >= 0)
            require(density.isFinite() && density > 0f)
            val target = (GalleryDesign.appearance.toolbars.action.minimumTargetDp * density)
                .roundToInt().coerceAtLeast(1)
            val full = fullLabelWidthPx.coerceAtLeast(target)
            val short = shortLabelWidthPx.coerceAtLeast(target)
            val available = contentWidthPx?.let {
                (it.toLong() - fixedStartWidthPx - gapsAndMarginsPx).coerceAtLeast(0L).toInt()
            }
            fun fits(width: Int) = available == null || width.toLong() + target <= available
            val mode = when {
                fits(full) -> GalleryEditorSaveLabelMode.Full
                fits(short) -> GalleryEditorSaveLabelMode.Short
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
