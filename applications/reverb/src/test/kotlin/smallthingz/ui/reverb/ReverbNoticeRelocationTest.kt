package smallthingz.ui.reverb

import android.app.Activity
import android.os.SystemClock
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
import org.robolectric.annotation.GraphicsMode
import smallthingz.ui.components.NativeSwipeDismissLayout

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReverbNoticeRelocationTest {
    @Test fun movingAboveBottomDockCancelsOnlyTheOldDrag() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        val host = FrameLayout(activity)
        val calls = mutableListOf<String>()
        val notice = ReverbBrowserChromeUndoNotice(activity, ReverbDesign.theme(activity, false),
            "Tab closed", "Undo", { calls.add("undo") }, { calls.add("dismiss") })
        try {
            activity.setContentView(host)
            controller.windowFocusChanged(true)
            notice.attachToContentHost(host, 0)
            fun layout() {
                host.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
                host.layout(0, 0, 360, 640)
            }
            layout()
            val swipe = notice.getChildAt(0) as NativeSwipeDismissLayout
            val surface = swipe.getChildAt(0)
            val down = SystemClock.uptimeMillis()
            val y = notice.top + notice.height / 2f
            fun touch(action: Int, x: Float, elapsed: Long) {
                val event = MotionEvent.obtain(down, down + elapsed, action, x, y, 0)
                try { host.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            touch(MotionEvent.ACTION_DOWN, 40f, 0)
            touch(MotionEvent.ACTION_MOVE, 180f, 40)
            assertTrue(surface.translationX > 0f)
            notice.requestLayout()
            layout()
            assertTrue("Unchanged bounds keep the gesture", surface.translationX > 0f)
            val bottom = notice.bottom
            notice.updateBottomObstruction(48)
            layout()
            assertEquals(bottom - 48, notice.bottom)
            assertEquals(0f, surface.translationX, 0f)
            touch(MotionEvent.ACTION_UP, 220f, 80)
            assertTrue(calls.isEmpty())
            assertTrue(swipe.performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS, null))
            assertEquals(listOf("dismiss"), calls)
        } finally {
            notice.close()
            controller.pause().stop().destroy()
        }
    }

    @Test fun meaningfulObstructionChangeRetiresDragBeforeRelayout() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        val host = FrameLayout(activity)
        val calls = mutableListOf<String>()
        val notice = ReverbBrowserChromeUndoNotice(activity, ReverbDesign.theme(activity, false),
            "Tab closed", "Undo", { calls.add("undo") }, { calls.add("dismiss") })
        try {
            activity.setContentView(host)
            controller.windowFocusChanged(true)
            notice.attachToContentHost(host, 0)
            fun layout() {
                host.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
                host.layout(0, 0, 360, 640)
            }
            layout()
            val swipe = notice.getChildAt(0) as NativeSwipeDismissLayout
            val surface = swipe.getChildAt(0)
            val start = SystemClock.uptimeMillis()
            val oldY = notice.top + notice.height / 2f
            fun touch(down: Long, y: Float, action: Int, x: Float, elapsed: Long) {
                val event = MotionEvent.obtain(down, down + elapsed, action, x, y, 0)
                try { host.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            touch(start, oldY, MotionEvent.ACTION_DOWN, 40f, 0)
            touch(start, oldY, MotionEvent.ACTION_MOVE, 180f, 40)
            assertTrue(surface.translationX > 0f)
            notice.updateBottomObstruction(0)
            assertTrue("An unchanged obstruction keeps the active drag", surface.translationX > 0f)
            val bottom = notice.bottom
            notice.updateBottomObstruction(48)
            // Do not deliver the requested layout yet. A stale UP could
            // otherwise commit using the old view bounds.
            assertEquals(bottom, notice.bottom)
            assertEquals(0f, surface.translationX, 0f)
            touch(start, oldY, MotionEvent.ACTION_UP, 220f, 80)
            assertTrue("Old release before layout must not invoke Undo or dismiss", calls.isEmpty())
            layout()
            assertEquals(bottom - 48, notice.bottom)
            val fresh = maxOf(SystemClock.uptimeMillis(), start + 81)
            val freshY = notice.top + notice.height / 2f
            touch(fresh, freshY, MotionEvent.ACTION_DOWN, 40f, 0)
            touch(fresh, freshY, MotionEvent.ACTION_MOVE, 180f, 40)
            assertTrue("Fresh gesture remains usable after relocation", surface.translationX > 0f)
            touch(fresh, freshY, MotionEvent.ACTION_UP, 220f, 80)
            assertEquals(listOf("dismiss"), calls)
        } finally {
            notice.close()
            controller.pause().stop().destroy()
        }
    }
}
