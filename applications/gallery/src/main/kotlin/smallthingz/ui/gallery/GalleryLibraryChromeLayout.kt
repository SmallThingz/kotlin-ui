package smallthingz.ui.gallery

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import smallthingz.ui.common.nativeSurfaceInputAllowed
import smallthingz.ui.components.NativeMaterialButtonView
import kotlin.math.roundToInt

/** One command row. Optional commands keep their views and move to the caller's More menu. */
open class GalleryLibraryChromeLayout(context: Context) : ViewGroup(context) {
    private lateinit var leading: View
    private lateinit var heading: View
    private lateinit var overflow: View
    private var search: View? = null
    private var optionalActions: List<View> = emptyList()
    private val unavailable = mutableSetOf<View>()
    private var optionalLeading = false
    private var centered = false
    private var visibleStart: View? = null
    private var visibleEnd: List<View> = emptyList()
    private var laneWidth = 0

    protected fun bindChromeViews(leading: View, heading: View, overflow: View, search: View?,
        optionalActions: List<View>, optionalLeading: Boolean, centered: Boolean) {
        check(childCount == 0)
        this.leading = leading
        this.heading = heading
        this.overflow = overflow
        this.search = search
        this.optionalActions = optionalActions.toList()
        this.optionalLeading = optionalLeading
        this.centered = centered
        bindPadding()
        unavailable += optionalActions.filter { it.visibility == GONE }
        addView(leading)
        addView(heading)
        optionalActions.forEach(::addView)
        search?.let(::addView)
        addView(overflow)
    }

    protected fun setOptionalActionAvailable(action: View, available: Boolean) {
        require(action in optionalActions)
        val changed = if (available) unavailable.remove(action) else unavailable.add(action)
        if (changed) requestLayout()
    }

    protected fun isInChromeOverflow(action: View): Boolean =
        action !in unavailable && action.visibility == GONE

    private fun dp(value: Float) = (value * resources.displayMetrics.density).roundToInt()

    override fun generateDefaultLayoutParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    private fun bindPadding() {
        setPadding(dp(4f), dp(2f), dp(4f), dp(2f))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::leading.isInitialized) bindPadding()
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (!::leading.isInitialized) {
            setMeasuredDimension(resolveSize(suggestedMinimumWidth, widthMeasureSpec),
                resolveSize(suggestedMinimumHeight, heightMeasureSpec))
            return
        }

        val target = dp(48f)
        val horizontalPadding = paddingLeft + paddingRight
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        fun exact(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)

        val candidates = optionalActions.filterNot { it in unavailable }
        heading.measure(free, free)
        candidates.forEach { it.measure(free, free) }
        val headingWidth = heading.measuredWidth
        val iconsWidth = target * if (search == null) 2 else 3
        val naturalWidth = iconsWidth + headingWidth + candidates.sumOf { it.measuredWidth } + horizontalPadding
        val maximum = dp(GalleryDesign.appearance.modals.sheet.maxWidthDp)
        val width = resolveSize(minOf(naturalWidth, maximum), widthMeasureSpec)
        laneWidth = minOf(width, maximum)
        val available = (laneWidth - horizontalPadding).coerceAtLeast(0)
        val tabWidth = (heading as? GalleryLibraryTabs)?.minimumRowWidth ?: 0

        // Search stays direct while two complete tab targets and More can share the lane.
        // Below that width it remains available through More.
        val showSearch = search != null && available >= tabWidth + 2 * target
        var room = (available - target - if (showSearch) target else 0).coerceAtLeast(0)
        val showLeading = !optionalLeading || room - target >= headingWidth
        if (showLeading) room = (room - target).coerceAtLeast(0)

        val inline = candidates.filter { action ->
            val actionWidth = maxOf(target, action.measuredWidth)
            if (actionWidth > room - headingWidth) false else {
                action.measure(exact(actionWidth), free)
                room -= actionWidth
                true
            }
        }
        val headingRoom = if (centered) minOf(headingWidth, room) else room
        heading.measure(exact(headingRoom), free)

        visibleStart = leading.takeIf { showLeading }
        visibleEnd = inline + listOfNotNull(search?.takeIf { showSearch }, overflow)
        listOfNotNull(visibleStart, search?.takeIf { showSearch }, overflow).forEach {
            it.measure(exact(target), exact(target))
        }
        val row = listOfNotNull(visibleStart, heading) + visibleEnd
        val oldFocus = focusedChild
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val visibility = if (child in row) VISIBLE else GONE
            if (child.visibility != visibility) {
                if (visibility == GONE) {
                    child.cancelPendingInputEvents()
                    (child as? NativeMaterialButtonView)?.cancelInput()
                }
                child.visibility = visibility
            }
        }
        if (oldFocus != null && oldFocus !in row && canFocusOverflow()) overflow.requestFocus()
        row.forEachIndexed { index, child ->
            child.accessibilityTraversalAfter = row.getOrNull(index - 1)?.id ?: View.NO_ID
        }
        val height = maxOf(target, row.maxOf { it.measuredHeight }) + paddingTop + paddingBottom
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
    }

    private fun canFocusOverflow(): Boolean =
        isEnabled && overflow.isAttachedToWindow && overflow.isShown && overflow.windowVisibility == VISIBLE &&
            overflow.hasWindowFocus() && overflow.isEnabled && overflow.isFocusable &&
            (!overflow.isInTouchMode || overflow.isFocusableInTouchMode) && nativeSurfaceInputAllowed(overflow)

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (!::heading.isInitialized) return
        val laneStart = (width - laneWidth) / 2
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        fun place(view: View, start: Int) {
            val x = if (rtl) width - laneStart - start - view.measuredWidth else laneStart + start
            val y = paddingTop + (height - paddingTop - paddingBottom - view.measuredHeight) / 2
            view.layout(x, y, x + view.measuredWidth, y + view.measuredHeight)
        }

        visibleStart?.let { place(it, paddingStart) }
        val start = paddingStart + (visibleStart?.measuredWidth ?: 0)
        val end = laneWidth - paddingEnd - visibleEnd.sumOf { it.measuredWidth }
        val headingStart = if (centered) ((laneWidth - heading.measuredWidth) / 2)
            .coerceIn(start, maxOf(start, end - heading.measuredWidth)) else start
        place(heading, headingStart)
        var next = end
        visibleEnd.forEach { action ->
            place(action, next)
            next += action.measuredWidth
        }
    }
}
