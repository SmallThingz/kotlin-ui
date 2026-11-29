package smallthingz.ui.gallery

import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.HorizontalScrollView
import kotlin.math.roundToInt

/** Keeps focus reveals synchronous while retaining native touch scrolling and accessibility. */
class GalleryEditorActionRail(context: Context) : HorizontalScrollView(context) {
    init {
        // A size-change focus scroll must not outlive a later immediate action reveal.
        // Native focus navigation still chooses the target and reveals its full bounds.
        isSmoothScrollingEnabled = false
        isHorizontalScrollBarEnabled = true
        isScrollbarFadingEnabled = false
        scrollBarStyle = SCROLLBARS_INSIDE_OVERLAY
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
