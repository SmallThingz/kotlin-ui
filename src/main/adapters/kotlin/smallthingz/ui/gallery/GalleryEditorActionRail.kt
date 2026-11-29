package smallthingz.ui.gallery

import android.content.Context
import android.graphics.Rect
import android.view.View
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
    }

    override fun requestChildRectangleOnScreen(child: View, rectangle: Rect, immediate: Boolean): Boolean =
        // This path calls smoothScrollBy directly, independently of isSmoothScrollingEnabled.
        super.requestChildRectangleOnScreen(child, Rect(rectangle), true)
}
