package smallthingz.ui.reverb

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Native input and child-layout routing for the interactive transcript viewport.
 * The host owns stable command identities, tail-follow policy and saved reader state.
 */
class ReverbCommandInteractiveTranscriptList(
    context: Context,
    beforeViewportLayout: () -> Unit = {},
    afterViewportLayout: () -> Unit = {},
    private val onTouchDown: () -> Unit,
    private val onTouchFinished: () -> Unit,
    private val onScrollStart: () -> Unit,
    private val onScrollResult: (handled: Boolean, before: Pair<Int, Int>, layoutWasPending: Boolean) -> Unit,
    private val onScrollFinished: () -> Unit,
    private val onMoveEnd: () -> Unit,
    private val onChildLayoutActive: (Boolean) -> Unit,
) : ReverbCommandTranscriptList(context, beforeViewportLayout, afterViewportLayout) {
    init { isSaveEnabled = false }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) onTouchDown()
        return super.dispatchTouchEvent(event).also {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                onTouchFinished()
            }
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_SCROLL) return super.dispatchGenericMotionEvent(event)
        return withScrollInput { super.dispatchGenericMotionEvent(event) }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || event.keyCode !in transcriptScrollKeys) {
            return super.dispatchKeyEvent(event)
        }
        return withScrollInput {
            super.dispatchKeyEvent(event).also {
                if (event.keyCode == KeyEvent.KEYCODE_MOVE_END) onMoveEnd()
            }
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val scrolling = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id,
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id,
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_TO_POSITION.id -> true
            else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_PAGE_UP.id ||
                    action == AccessibilityNodeInfo.AccessibilityAction.ACTION_PAGE_DOWN.id)
        }
        return if (scrolling) withScrollInput { super.performAccessibilityAction(action, arguments) }
        else super.performAccessibilityAction(action, arguments)
    }

    override fun layoutChildren() {
        onChildLayoutActive(true)
        try {
            super.layoutChildren()
        } finally {
            onChildLayoutActive(false)
        }
    }

    private inline fun withScrollInput(action: () -> Boolean): Boolean {
        val before = firstVisiblePosition to (getChildAt(0)?.top ?: 0)
        val layoutWasPending = isLayoutRequested
        onScrollStart()
        return try {
            action().also { handled -> onScrollResult(handled, before, layoutWasPending) }
        } finally {
            onScrollFinished()
        }
    }
}

private val transcriptScrollKeys = setOf(
    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_PAGE_UP,
    KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_TAB,
)
