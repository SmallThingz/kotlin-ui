package smallthingz.ui.reverb

import android.app.Activity
import android.app.Application
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ArrayAdapter
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
class ReverbCommandInteractiveTranscriptListHostTest {
    @Test fun nativeInputRoutesPreserveHostAdmissionAndChildLayoutReceipts() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val events = mutableListOf<String>()
        val positions = mutableListOf<Pair<Int, Int>>()
        var admitted = false
        var childLayout = false
        val list = ReverbCommandInteractiveTranscriptList(
            activity,
            onTouchDown = { events += "touch-down" },
            onTouchFinished = { events += "touch-finish" },
            onScrollStart = {
                assertFalse(admitted)
                admitted = true
                events += "start"
            },
            onScrollResult = { _, before, _ ->
                assertTrue(admitted)
                positions += before
                events += "result"
            },
            onScrollFinished = {
                assertTrue(admitted)
                admitted = false
                events += "finish"
            },
            onMoveEnd = {
                assertTrue(admitted)
                events += "move-end"
            },
            onChildLayoutActive = {
                assertEquals(!it, childLayout)
                childLayout = it
                events += if (it) "layout-start" else "layout-finish"
            },
        )
        try {
            list.adapter = ArrayAdapter(activity, android.R.layout.simple_list_item_1,
                (0 until 30).map { "Command $it" })
            activity.setContentView(list)
            list.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY))
            list.layout(0, 0, 320, 200)
            assertFalse(childLayout)
            assertTrue(events.contains("layout-start"))
            assertTrue(events.contains("layout-finish"))
            assertFalse(list.isSaveEnabled)
            fun input(expected: List<String>, run: () -> Unit) {
                events.clear()
                val previousPositions = positions.size
                val before = list.firstVisiblePosition to (list.getChildAt(0)?.top ?: 0)
                run()
                assertFalse(admitted)
                assertFalse(childLayout)
                assertEquals(expected, events.filterNot { it.startsWith("layout-") })
                val routed = "result" in expected
                assertEquals(previousPositions + if (routed) 1 else 0, positions.size)
                if (routed) assertEquals(before, positions.last())
            }
            val now = SystemClock.uptimeMillis()
            fun motion(action: Int, generic: Boolean = false) {
                val packet = MotionEvent.obtain(now, now, action, 30f, 30f, 0)
                try {
                    if (generic) {
                        packet.source = InputDevice.SOURCE_MOUSE
                        list.dispatchGenericMotionEvent(packet)
                    } else list.dispatchTouchEvent(packet)
                } finally { packet.recycle() }
            }
            input(listOf("touch-down", "touch-finish")) {
                motion(MotionEvent.ACTION_DOWN)
                motion(MotionEvent.ACTION_CANCEL)
            }
            val route = listOf("start", "result", "finish")
            input(emptyList()) { list.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_PAGE_DOWN)) }
            input(route) { list.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PAGE_DOWN)) }
            input(listOf("start", "move-end", "result", "finish")) {
                list.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MOVE_END))
            }
            input(route) { motion(MotionEvent.ACTION_SCROLL, generic = true) }
            input(route) { list.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null) }
            input(emptyList()) { list.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null) }
        } finally { controller.pause().stop().destroy() }
    }
}
