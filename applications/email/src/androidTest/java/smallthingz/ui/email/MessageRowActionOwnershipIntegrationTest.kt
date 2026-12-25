package smallthingz.ui.email

import android.graphics.Color
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import smallthingz.ui.R
import smallthingz.ui.components.NativeColorScheme
import smallthingz.ui.components.withLaidOutPaintActivity

@RunWith(AndroidJUnit4::class)
class MessageRowActionOwnershipIntegrationTest {
    @Test fun sameIdRebindCancelsOldGestureAndOnlyCurrentBindingCanAct() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val first = Any()
        val second = Any()
        val actions = mutableListOf<String>()
        var active: Any = first
        lateinit var row: NativeMessageItemView
        val oldMessage = NativeMessageItemView.Message(0, "First", "Synthetic", "", "", false, false)
        val replacement = oldMessage.copy(subject = "Second")
        fun bind(message: NativeMessageItemView.Message, owner: Any) {
            row.bind(message, false, "", owner) { id -> id == 0 && active === owner }
        }
        withLaidOutPaintActivity(mount = { activity ->
            row = NativeMessageItemView(activity, NativeColorScheme.fallback(false), intArrayOf(Color.BLUE),
                onOpen = { actions.add("open:$it") }, onSelect = { actions.add("select:$it") },
                onStar = { actions.add("star:$it") }, onSeen = { actions.add("seen:$it") })
            bind(oldMessage, first)
            listOf(row)
        }) {
            instrumentation.runOnMainSync {
                val density = row.resources.displayMetrics.density
                assertTrue(row.width > 160 * density)
                val x = row.width / 2f
                val y = row.height / 2f
                val start = SystemClock.uptimeMillis()
                fun touch(action: Int, position: Float, offset: Long) {
                    val event = MotionEvent.obtain(start, start + offset, action, position, y, 0)
                    try { event.source = InputDevice.SOURCE_TOUCHSCREEN; row.dispatchTouchEvent(event) }
                    finally { event.recycle() }
                }
                touch(MotionEvent.ACTION_DOWN, x, 0)
                touch(MotionEvent.ACTION_MOVE, x - 75 * density, 30)
                assertTrue("Real swipe started", row.translationX < 0f)
                // Rebind the same exact owner for a local presentation update.
                bind(oldMessage.copy(star = true), first)
                assertTrue("Same-owner bind must not cancel", row.translationX < 0f)
                // Page changed while the gesture is still pending, same numeric ID.
                active = second
                bind(replacement, second)
                assertEquals(0f, row.translationX, 0f)
                touch(MotionEvent.ACTION_UP, x - 75 * density, 60)
                assertTrue("Old gesture must not act on new row", actions.isEmpty())
                assertTrue(row.performClick())
                assertTrue(row.findViewById<View>(R.id.message_list_star).performClick())
                assertEquals(listOf("open:0", "star:0"), actions)
                // Page retired without layout/rebind yet: callbacks fail closed.
                active = first
                row.performClick()
                row.findViewById<View>(R.id.message_list_star).performClick()
                assertEquals(listOf("open:0", "star:0"), actions)
            }
            instrumentation.waitForIdleSync()
            assertEquals(listOf("open:0", "star:0"), actions)
        }
    }
}
