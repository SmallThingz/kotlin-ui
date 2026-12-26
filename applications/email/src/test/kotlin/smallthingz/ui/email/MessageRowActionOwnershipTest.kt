package smallthingz.ui.email

import android.app.Activity
import android.graphics.Color
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import smallthingz.ui.R
import smallthingz.ui.components.NativeColorScheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@LooperMode(LooperMode.Mode.PAUSED)
class MessageRowActionOwnershipTest {
    // Header wrapping uses the measured widths of the styled subject and timestamp.
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun timestampStaysAtEndAsOneRowMovesBetweenWidths() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = controller.get()
            val row = NativeMessageItemView(activity, NativeColorScheme.fallback(false), intArrayOf(Color.BLUE),
                onOpen = {}, onSelect = {}, onStar = {}, onSeen = {})
            activity.setContentView(row)
            row.bind(NativeMessageItemView.Message(0, "A longer synthetic subject for the reading list",
                "Library", "", "", false, false, attachments = true, threadCount = 12),
                false, "Wednesday 11:59 PM")
            val date = row.findViewById<View>(R.id.message_list_date)
            val title = row.findViewById<View>(R.id.message_list_first_line)
            val header = date.parent as View
            for (dp in listOf(320, 720, 320)) {
                val width = (dp * activity.resources.displayMetrics.density).toInt()
                row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                row.layout(0, 0, width, row.measuredHeight)
                assertTrue(title.width > 0 && date.width > 0)
                assertEquals(header.width - header.paddingRight, date.right)
                assertEquals(dp == 320, date.top >= title.bottom)
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun sameIdRebindCancelsOldGestureAndCurrentActionsRemainUsable() {
        val first = Any()
        val second = Any()
        var active: Any = first
        val actions = mutableListOf<String>()
        val old = NativeMessageItemView.Message(0, "First", "Synthetic", "", "", false, false)
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = controller.get()
            val row = NativeMessageItemView(activity, NativeColorScheme.fallback(false), intArrayOf(Color.BLUE),
                onOpen = { actions.add("open:$it") }, onSelect = { actions.add("select:$it") },
                onStar = { actions.add("star:$it") }, onSeen = { actions.add("seen:$it") })
            val parent = FrameLayout(activity)
            parent.addView(row, FrameLayout.LayoutParams(-1, -1))
            activity.setContentView(parent)
            fun bind(message: NativeMessageItemView.Message, owner: Any) {
                row.bind(message, false, "", owner) { id -> id == 0 && active === owner }
            }
            bind(old, first)
            val density = activity.resources.displayMetrics.density
            val width = (360 * density).toInt()
            val height = (100 * density).toInt()
            parent.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            parent.layout(0, 0, width, height)
            assertTrue(row.isAttachedToWindow)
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
            assertTrue("Actual native row swipe started", row.translationX < 0f)
            bind(old.copy(star = true), first)
            assertTrue("Same-owner presentation must not cancel", row.translationX < 0f)
            active = second
            bind(old.copy(subject = "Second"), second)
            assertEquals(0f, row.translationX, 0f)
            touch(MotionEvent.ACTION_UP, x - 75 * density, 60)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Old gesture must not act on new row", actions.isEmpty())
            assertTrue(row.performClick())
            assertTrue(row.findViewById<View>(R.id.message_list_star).performClick())
            assertEquals(listOf("open:0", "star:0"), actions)
            active = first
            row.performClick()
            row.findViewById<View>(R.id.message_list_star).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(listOf("open:0", "star:0"), actions)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
