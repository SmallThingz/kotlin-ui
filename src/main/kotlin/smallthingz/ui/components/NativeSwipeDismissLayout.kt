package smallthingz.ui.components

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout

/** A retained, gesture-dismissible transient notice. The owner supplies a
 * notice identity and removes/hides it on dismissal. No expiry, background
 * work, or Undo semantics live in this view. A stable key survives rebinding;
 * a new key cancels any held press before admitting the replacement. */
open class NativeSwipeDismissLayout(context: Context) : FrameLayout(context), NativeInputGate {
    private val config = ViewConfiguration.get(context)
    private val slop = config.scaledTouchSlop.toFloat()
    private val density = resources.displayMetrics.density
    private val fling = maxOf(config.scaledMinimumFlingVelocity * 4f, 350f * density)
    private var phase = NativeNoticeSwipePhase.Idle
    private var velocity: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var pointer = -1
    private var childStream = false
    private var ignoreUntilDown = false
    private var interceptHeld = false
    private var draggedChild: View? = null
    private var restingX = 0f
    private var escapeHeld = false
    private var escapeRevision = -1L
    private var bound = false
    private var key: Any? = null
    private var consumed = false
    private var actionInFlight: Any? = null
    private var revision = 0L
    private var dismissAction: (() -> Unit)? = null
    final override val acceptsNativeInput get() = !consumed

    init {
        filterTouchesWhenObscured = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun bindDismissal(key: Any?, onDismiss: (() -> Unit)?) {
        val replaced = !bound || this.key != key
        val disabled = dismissAction != null && onDismiss == null
        if (replaced) {
            bound = true
            this.key = key
            consumed = false
            actionInFlight = null
            revision++
        }
        // Publish the new binding before invoking any child cancellation.
        // A nested rebind must never be overwritten by this older callback.
        if (disabled && !replaced) revision++
        dismissAction = onDismiss.takeUnless { consumed }
        if (replaced || disabled) retireInput()
        updateDismissAccessibility()
    }

    /** The owner can decline Undo without removing the notice (e.g. a
     * busy browser). Fence reentry while it is running, but do not consume
     * a failed owner action or lose the user's remaining dismiss option. */
    fun runNoticeAction(action: () -> Unit): Boolean {
        if (!presentAndAdmitted()) return false
        val accepted = Any()
        actionInFlight = accepted
        try { action() } finally {
            // Same-notice disable/re-enable can change the input revision
            // while Undo is running. Only a new action/owner supersedes its token.
            if (actionInFlight === accepted) actionInFlight = null
        }
        return true
    }

    private fun presentAndAdmitted(): Boolean =
        isEnabled && isShown && isAttachedToWindow && hasWindowFocus() && acceptsNativeInput() &&
            !consumed && actionInFlight == null

    private fun canSwipe() = dismissAction != null && presentAndAdmitted()
    private fun dismiss(): Boolean {
        val action = dismissAction ?: return false
        if (!presentAndAdmitted()) return false
        consumed = true
        dismissAction = null
        val accepted = ++revision
        retireInput()
        updateDismissAccessibility()
        if (revision != accepted) return false
        action()
        return true
    }

    private fun updateDismissAccessibility() {
        importantForAccessibility = if (dismissAction != null && !consumed)
            IMPORTANT_FOR_ACCESSIBILITY_YES else IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (dismissAction != null && !consumed) {
            // A parent action, not a second visible button or a merged child
            // node: screen readers retain the ordinary message and Undo action.
            info.isDismissable = true
            info.isFocusable = true
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_DISMISS)
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean =
        if (action == AccessibilityNodeInfo.ACTION_DISMISS) dismiss()
        else super.performAccessibilityAction(action, arguments)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_ESCAPE) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN && canSwipe()) {
            if (event.repeatCount == 0) {
                escapeHeld = true
                escapeRevision = revision
            }
            return true
        }
        if (event.action == KeyEvent.ACTION_UP && escapeHeld) {
            escapeHeld = false
            if (!event.isCanceled && escapeRevision == revision) dismiss()
            escapeRevision = -1L
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun trusted(event: MotionEvent) = onFilterTouchEventForSecurity(event) &&
        event.flags and (MotionEvent.FLAG_WINDOW_IS_OBSCURED or MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) == 0

    private fun cancelChild(event: MotionEvent?) {
        if (!childStream) return
        childStream = false // callbacks can replace the notice synchronously
        val cancel = if (event != null) MotionEvent.obtain(event)
            else MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, downX, downY, 0)
        cancel.action = MotionEvent.ACTION_CANCEL
        try { super.dispatchTouchEvent(cancel) } finally { cancel.recycle() }
    }

    private fun stopTracking() {
        velocity?.recycle()
        velocity = null
        draggedChild?.translationX = restingX
        draggedChild = null
        if (interceptHeld) {
            interceptHeld = false
            parent?.requestDisallowInterceptTouchEvent(false)
        }
        phase = NativeNoticeSwipePhase.Idle
        pointer = -1
    }

    private fun abortTouch(event: MotionEvent? = null) {
        ignoreUntilDown = true
        escapeRevision = -1L
        stopTracking()
        cancelChild(event)
    }

    private fun retireInput() {
        val owner = revision
        abortTouch()
        if (owner != revision) return
        // A pointer UP may already have posted performClick; a focused
        // native button may own a keyboard press independent of the touch
        // stream. Android's cancelPendingInputEvents dispatch traverses each
        // attached child's subtree, including NativeMaterialButtonView's
        // input.cancel() override. Clear plain View pressed state too.
        fun clearPressed(view: View) {
            view.isPressed = false
            if (view is ViewGroup) for (i in 0 until view.childCount) {
                if (owner != revision) return
                view.getChildAt(i)?.let(::clearPressed)
            }
        }
        for (i in 0 until childCount) {
            if (owner != revision) return
            val child = getChildAt(i) ?: continue
            child.cancelPendingInputEvents()
            if (owner != revision) return
            clearPressed(child)
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            abortTouch()
            ignoreUntilDown = false
        }
        if (ignoreUntilDown || consumed) return true
        // Copying an obscured event into CANCEL would cause ViewGroup's security
        // filter to drop the cancellation too, leaving the child press live.
        if (!trusted(event)) {
            abortTouch()
            return true
        }
        if (action == MotionEvent.ACTION_CANCEL ||
            (velocity != null && (event.pointerCount != 1 || event.getPointerId(0) != pointer || !canSwipe()))) {
            abortTouch(event)
            return true
        }

        val before = revision
        if (action == MotionEvent.ACTION_DOWN) {
            downX = event.x
            downY = event.y
            downTime = event.downTime
            if (event.pointerCount == 1 && canSwipe() &&
                (event.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE ||
                    event.buttonState and MotionEvent.BUTTON_PRIMARY != 0)) {
                phase = NativeNoticeSwipePhase.Pending
                pointer = event.getPointerId(0)
                velocity = VelocityTracker.obtain()
            }
            childStream = true
        }
        velocity?.addMovement(event)
        val dx = event.x - downX
        val dy = event.y - downY
        if (action == MotionEvent.ACTION_MOVE && phase == NativeNoticeSwipePhase.Pending) {
            val deepPress = Build.VERSION.SDK_INT >= 29 && event.classification == MotionEvent.CLASSIFICATION_DEEP_PRESS
            phase = phase.move(dx, dy, slop,
                !deepPress && event.eventTime - downTime < ViewConfiguration.getLongPressTimeout())
            if (phase == NativeNoticeSwipePhase.Dragging) {
                // The child (including Undo) receives one CANCEL and never
                // the swipe's UP, even if it requested no interception.
                cancelChild(event)
                if (revision != before || ignoreUntilDown) return true
                parent?.requestDisallowInterceptTouchEvent(true)
                interceptHeld = true
                draggedChild = getChildAt(0)
                restingX = draggedChild?.translationX ?: 0f
            } else if (phase == NativeNoticeSwipePhase.Rejected) {
                velocity?.recycle()
                velocity = null
            }
        }
        if (phase == NativeNoticeSwipePhase.Dragging) {
            if (action == MotionEvent.ACTION_MOVE) draggedChild?.translationX = restingX + dx
            if (action == MotionEvent.ACTION_UP) {
                val tracker = velocity
                tracker?.computeCurrentVelocity(1000, config.scaledMaximumFlingVelocity.toFloat())
                val distance = maxOf(slop * 2f, minOf(width * .35f, 96f * density))
                val commit = canSwipe() && phase.dismiss(dx, dy,
                    tracker?.getXVelocity(pointer) ?: 0f, tracker?.getYVelocity(pointer) ?: 0f,
                    distance, slop, fling)
                stopTracking()
                ignoreUntilDown = true
                if (commit && revision == before) dismiss()
            }
            return true
        }

        // A vertical or ambiguous drag inside a wide clickable row must
        // not turn into Undo on release. Also cover a coalesced MOVE.
        if ((phase == NativeNoticeSwipePhase.Pending || phase == NativeNoticeSwipePhase.Rejected) &&
            (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) &&
            (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop)) {
            abortTouch(event)
            return true
        }
        val tracking = phase == NativeNoticeSwipePhase.Pending
        if (action == MotionEvent.ACTION_UP) {
            childStream = false
            stopTracking()
        }
        val handled = super.dispatchTouchEvent(event)
        return handled || tracking
    }

    override fun onCancelPendingInputEvents() {
        abortTouch()
        super.onCancelPendingInputEvents()
    }
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) retireInput()
    }
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) retireInput()
    }
    override fun onDetachedFromWindow() {
        retireInput()
        super.onDetachedFromWindow()
    }
}
