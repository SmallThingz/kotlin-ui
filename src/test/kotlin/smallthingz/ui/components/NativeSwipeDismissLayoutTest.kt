package smallthingz.ui.components

import android.app.Activity
import android.app.Application
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class NativeSwipeDismissLayoutTest {
    @Test fun actualChildTapAndSwipeAreMutuallyExclusiveAndOneShot() = fixture { view, action ->
        var dismiss = 0
        var undo = 0
        action.setOnClickListener {
            view.runNoticeAction {
                undo++
                assertFalse(view.runNoticeAction { undo++ }) // no nested double action
                assertFalse(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS, null))
            }
        }
        view.bindDismissal(1) { dismiss++ }
        val tap = SystemClock.uptimeMillis()
        send(view, tap, 0, MotionEvent.ACTION_DOWN, 20f)
        send(view, tap, 10, MotionEvent.ACTION_UP, 20f)
        // Native View dispatch posts a click to the UI Looper.
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(1, undo)
        assertEquals(0, dismiss)
        // This fixture owner declined to remove the notice. Its dismiss
        // action must still remain available instead of a dead visible toast.
        assertTrue(view.createAccessibilityNodeInfo().actionList.any { it.id == AccessibilityNodeInfo.ACTION_DISMISS })

        view.bindDismissal(2) { dismiss++ }
        val drag = SystemClock.uptimeMillis()
        send(view, drag, 0, MotionEvent.ACTION_DOWN, 20f)
        send(view, drag, 20, MotionEvent.ACTION_MOVE, 155f)
        assertEquals(135f, action.translationX, .1f)
        send(view, drag, 40, MotionEvent.ACTION_UP, 175f)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(1, undo)
        assertEquals(1, dismiss)
        assertEquals(0f, action.translationX, 0f)
        view.bindDismissal(2) { dismiss++ } // appearance refresh, not a new notice
        assertFalse(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS, null))
        assertFalse(view.runNoticeAction { undo++ })
        assertEquals(1, dismiss)
    }

    @Test fun declinedOwnerMayDisableAndReenableSameNoticeDuringAction() = fixture { view, _ ->
        var dismissed = 0
        view.bindDismissal("same") { dismissed++ }
        assertTrue(view.runNoticeAction {
            view.bindDismissal("same", null)
            view.bindDismissal("same") { dismissed++ }
            assertFalse(view.runNoticeAction { error("nested action") })
            assertFalse(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS, null))
        })
        assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS, null))
        assertEquals(1, dismissed)
    }

    @Test fun replacementAndCancelRetireHeldPressWithoutTouchingNewNotice() = fixture { view, action ->
        var first = 0
        var second = 0
        var clicks = 0
        action.setOnClickListener { view.runNoticeAction { clicks++ } }
        view.bindDismissal("first") { first++ }
        val drag = SystemClock.uptimeMillis()
        send(view, drag, 0, MotionEvent.ACTION_DOWN, 200f)
        send(view, drag, 20, MotionEvent.ACTION_MOVE, 40f)
        view.bindDismissal("second") { second++ }
        send(view, drag, 40, MotionEvent.ACTION_UP, 20f)
        assertEquals(0f, action.translationX, 0f)
        assertEquals(0, first + second + clicks)
        val next = SystemClock.uptimeMillis()
        send(view, next, 0, MotionEvent.ACTION_DOWN, 200f)
        send(view, next, 20, MotionEvent.ACTION_MOVE, 40f)
        send(view, next, 30, MotionEvent.ACTION_CANCEL, 20f)
        send(view, next, 40, MotionEvent.ACTION_UP, 20f)
        assertEquals(0, first + second + clicks)
        val node = view.createAccessibilityNodeInfo()
        assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_DISMISS })
        assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS, null))
        assertFalse(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS, null))
        assertEquals(1, second)
    }

    @Test fun replacingNoticeCancelsHeldKeyboardAndPostedChildClick() = fixture { view, original ->
        // Exercise nested Android dispatch, not an invoked synthetic Undo.
        view.removeView(original)
        val content = FrameLayout(view.context)
        view.addView(content, FrameLayout.LayoutParams(300, 80))
        content.addView(original, FrameLayout.LayoutParams(300, 80))
        view.measure(exact(300), exact(80))
        view.layout(0, 0, 300, 80)
        original.isFocusableInTouchMode = true
        assertTrue(original.requestFocus())
        var old = 0
        var replacement = 0
        original.setOnClickListener { old++ }
        view.bindDismissal(1) { old++ }
        assertTrue(view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
        assertTrue(original.isPressed)
        view.bindDismissal(2) { replacement++ }
        original.setOnClickListener { replacement++ }
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(0, old + replacement)

        val tap = SystemClock.uptimeMillis()
        send(view, tap, 0, MotionEvent.ACTION_DOWN, 20f)
        send(view, tap, 10, MotionEvent.ACTION_UP, 20f)
        assertEquals(0, old + replacement) // click queued, not yet dispatched
        view.bindDismissal(3) { replacement++ }
        original.setOnClickListener { replacement++ }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(0, old + replacement)
        assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS, null))
        assertEquals(1, replacement)
    }

    @Test fun passiveNoticeEscapeHasNoVisibleDismissButtonAndDoesNotReuseOldKey() = fixture { view, _ ->
        var dismiss = 0
        view.bindDismissal(1) { dismiss++ }
        assertEquals(1, view.childCount) // existing notice contents only
        assertTrue(view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE)))
        view.bindDismissal(2) { dismiss++ }
        assertTrue(view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE)))
        assertEquals(0, dismiss)
        assertTrue(view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE)))
        assertTrue(view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE)))
        assertEquals(1, dismiss)
    }

    @Test fun obscuredMoveCancelsHeldUndoAndAllowsNextTap() = fixture { view, action ->
        var clicks = 0
        var cancels = 0
        action.setOnClickListener { view.runNoticeAction { clicks++ } }
        action.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_CANCEL) cancels++
            false
        }
        view.bindDismissal(1) { fail("Obscured swipe dismissed notice") }
        val down = SystemClock.uptimeMillis()
        send(view, down, 0, MotionEvent.ACTION_DOWN, 20f)
        val move = MotionEvent.obtain(down, down + 10, MotionEvent.ACTION_MOVE, 1,
            arrayOf(MotionEvent.PointerProperties().apply { id = 0 }),
            arrayOf(MotionEvent.PointerCoords().apply { x = 180f; y = 30f }),
            0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN,
            MotionEvent.FLAG_WINDOW_IS_OBSCURED)
        try { assertTrue(view.dispatchTouchEvent(move)) } finally { move.recycle() }
        assertEquals(1, cancels)
        assertFalse(action.isPressed)
        send(view, down, 20, MotionEvent.ACTION_UP, 20f)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(0, clicks)
        send(view, down + 30, 0, MotionEvent.ACTION_DOWN, 20f)
        send(view, down + 30, 10, MotionEvent.ACTION_UP, 20f)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(1, clicks)
    }

    private fun fixture(test: (NativeSwipeDismissLayout, View) -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        try {
            val host = FrameLayout(activity)
            val view = NativeSwipeDismissLayout(activity)
            val action = View(activity).apply { isClickable = true }
            view.addView(action, FrameLayout.LayoutParams(300, 80))
            host.addView(view, FrameLayout.LayoutParams(300, 80))
            activity.setContentView(host)
            controller.windowFocusChanged(true)
            host.measure(exact(360), exact(640))
            host.layout(0, 0, 360, 640)
            assertTrue(view.isAttachedToWindow && view.isShown && view.hasWindowFocus())
            test(view, action)
        } finally { controller.pause().stop().destroy() }
    }

    private fun exact(value: Int) = View.MeasureSpec.makeMeasureSpec(value, View.MeasureSpec.EXACTLY)
    private fun send(view: View, down: Long, delta: Long, action: Int, x: Float, y: Float = 30f) {
        val event = MotionEvent.obtain(down, down + delta, action, x, y, 0)
        try { assertTrue(view.dispatchTouchEvent(event)) } finally { event.recycle() }
    }
}
