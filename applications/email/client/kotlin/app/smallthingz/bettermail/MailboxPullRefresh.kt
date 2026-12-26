package app.smallthingz.bettermail

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.lifecycle.lifecycleScope
import smallthingz.ui.components.NativePullRefreshArrowView
import smallthingz.ui.components.NativePullRefreshSurface
import smallthingz.ui.components.NativeUiAppearance
import kotlin.math.abs
import kotlin.math.roundToInt

/** Only an intentional downwards drag starting at the top of the mailbox
 * can take ownership from its list. Row swipes and ordinary scrolling win
 * their own gestures; a canceled or multi-touch gesture never syncs. */
internal class MailboxPullRefresh(
    context: MainActivity,
    private val currentPage: () -> Any,
    private val canStart: () -> Boolean,
    private val atTop: () -> Boolean,
    private val onRefresh: () -> Unit,
) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val threshold = 88f * density
    private val style = NativeUiAppearance.Default.listDecorations.refresh
    private val arrow = NativePullRefreshArrowView(context, density, style, style.tint(context.palette), 0f,
        context.lifecycleScope)
    private val indicator = NativePullRefreshSurface(context, density, style, style.fill(context.palette)).apply {
        visibility = View.INVISIBLE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(arrow)
    }
    private var pointer = -1
    private var startX = 0f
    private var startY = 0f
    private var startedOn: Any? = null
    private val eligible get() = startedOn != null && startedOn === currentPage()
    private var dragging = false
    private var fraction = 0f

    fun attachIndicator() {
        val size = (style.diameterDp * density).roundToInt()
        addView(indicator, LayoutParams(size, size, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
    }

    private fun begin(event: MotionEvent) {
        cancelPull()
        pointer = event.getPointerId(0)
        startX = event.x
        startY = event.y
        if (canStart() && atTop()) startedOn = currentPage()
    }

    fun cancelPull() {
        pointer = -1
        startedOn = null
        dragging = false
        fraction = 0f
        indicator.visibility = View.INVISIBLE
        arrow.bindProgress(0f)
    }

    private fun update(event: MotionEvent): Boolean {
        if (!eligible || !canStart() || !atTop()) {
            cancelPull()
            return false
        }
        val index = event.findPointerIndex(pointer)
        if (index < 0 || event.pointerCount != 1) {
            cancelPull()
            return false
        }
        val dx = event.getX(index) - startX
        val dy = event.getY(index) - startY
        if (!dragging) {
            if (dy < -slop || (abs(dx) > slop && abs(dx) >= abs(dy))) {
                cancelPull()
                return false
            }
            if (dy <= slop || dy <= abs(dx) * 1.2f) return false
            dragging = true
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        fraction = ((dy - slop) / threshold).coerceIn(0f, 1.25f)
        indicator.visibility = if (fraction > 0f) View.VISIBLE else View.INVISIBLE
        indicator.translationY = ((56f * fraction - style.diameterDp) * density)
        indicator.elevation = if (fraction > 0f) style.elevationDp * density else 0f
        arrow.bindProgress(fraction)
        return true
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> { begin(event); false }
        MotionEvent.ACTION_MOVE -> update(event)
        MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP,
        MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> { cancelPull(); false }
        else -> false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean = when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            // An empty folder may have no child accepting DOWN.
            if (pointer == -1) begin(event)
            eligible
        }
        MotionEvent.ACTION_MOVE -> {
            update(event)
            eligible || dragging
        }
        MotionEvent.ACTION_UP -> {
            val handled = eligible || dragging
            if (dragging) update(event)
            val refresh = dragging && fraction >= 1f && canStart() && atTop()
            cancelPull()
            if (refresh) onRefresh()
            handled
        }
        MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
            cancelPull(); true
        }
        else -> eligible || dragging
    }

    override fun onDetachedFromWindow() {
        cancelPull()
        super.onDetachedFromWindow()
    }
}
