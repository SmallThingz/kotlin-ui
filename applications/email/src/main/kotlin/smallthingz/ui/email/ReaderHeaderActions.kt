package smallthingz.ui.email

import android.content.Context

import android.util.AttributeSet
import android.view.ViewGroup

/** Keeps actions together in reading order, wrapping whole controls in narrow panes. */
class ReaderHeaderActions(ui: Context) : ViewGroup(ui) {
    override fun generateDefaultLayoutParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    override fun generateLayoutParams(attrs: AttributeSet) = LayoutParams(context, attrs)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        measureChildren(widthMeasureSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val naturalWidth = (0 until childCount).sumOf { index ->
            getChildAt(index).let { if (it.visibility == GONE) 0 else it.measuredWidth }
        } + paddingLeft + paddingRight
        val width = resolveSize(naturalWidth, widthMeasureSpec)
        val height = arrange(width, layout = false)
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        arrange(right - left, layout = true)
    }

    private fun arrange(width: Int, layout: Boolean): Int {
        val available = width - paddingStart - paddingEnd
        var used = 0
        var top = paddingTop
        var rowHeight = 0
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility == GONE) continue
            val childWidth = child.measuredWidth
            if (used > 0 && used + childWidth > available) {
                top += rowHeight
                used = 0
                rowHeight = 0
            }
            if (layout) {
                val left = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - paddingStart - used - childWidth
                    else paddingStart + used
                child.layout(left, top, left + childWidth, top + child.measuredHeight)
            }
            used += childWidth
            rowHeight = maxOf(rowHeight, child.measuredHeight, (48 * resources.displayMetrics.density).toInt())
        }
        return top + rowHeight + paddingBottom
    }
}
