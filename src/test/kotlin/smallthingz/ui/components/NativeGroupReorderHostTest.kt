package smallthingz.ui.components

import android.app.Activity
import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [28, 35], qualifiers = "w320dp-h480dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class NativeGroupReorderHostTest {
    @Test fun reorderedRowsKeepKeyboardFocusAttachmentAndParameters() = fixture { group, rows, actions, layout ->
        assertTrue(actions[0].requestFocusFromTouch())
        val parameters = rows.map { it.layoutParams }
        val foregrounds = rows.map { it.foreground }
        var attachmentChanges = 0
        rows.forEach { row -> row.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) { attachmentChanges++ }
            override fun onViewDetachedFromWindow(view: View) { attachmentChanges++ }
        }) }
        val order = listOf(rows[2], rows[1], rows[0])
        group.reorderRows(order)
        layout()
        assertEquals(order, currentRows(group))
        assertTrue(actions[0].hasFocus())
        assertEquals(0, attachmentChanges)
        rows.forEachIndexed { i, row ->
            assertTrue(row.isAttachedToWindow)
            assertSame(parameters[i], row.layoutParams)
            assertSame(foregrounds[i], row.foreground)
        }
        assertTrue(order[0].top < order[1].top && order[1].top < order[2].top)
        assertFalse(group.pointerContent.isLayoutRequested)
        group.reorderRows(order)
        assertFalse("Unchanged order does not schedule another layout", group.pointerContent.isLayoutRequested)
        // Divider placement is still explicitly owned by the caller after ordering.
        order.forEachIndexed { i, row ->
            row.layoutParams = (row.layoutParams as NativeGroupLayout.LayoutParams).apply {
                dividerTop = i > 0
            }
        }
        layout()
        assertNull(order.first().foreground)
        assertNotNull(order[1].foreground)
        assertNotNull(order[2].foreground)
    }

    @Test fun reorderedRowsKeepAccessibilityFocusWithoutSelectingAnotherControl() = fixture { group, rows, actions, layout ->
        assertTrue(actions[0].performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
        assertTrue(actions[0].isAccessibilityFocused)
        group.reorderRows(listOf(rows[2], rows[0], rows[1]))
        layout()
        assertTrue(actions[0].isAccessibilityFocused)
        assertFalse(actions[1].isAccessibilityFocused)
        assertFalse(actions[2].isAccessibilityFocused)
    }

    @Test fun invalidPermutationsLeaveAllRowsAndTheirFocusUntouched() = fixture { group, rows, actions, layout ->
        assertTrue(actions[1].requestFocusFromTouch())
        val foreign = View(group.context)
        for (invalid in listOf(rows.dropLast(1), listOf(rows[0], rows[0], rows[2]),
            listOf(rows[0], rows[1], foreign))) {
            try {
                group.reorderRows(invalid)
                fail("Invalid permutation must be rejected")
            } catch (_: IllegalArgumentException) { }
            layout()
            assertEquals(rows, currentRows(group))
            assertTrue(actions[1].hasFocus())
            assertTrue(rows.all { it.isAttachedToWindow })
            assertNull(foreign.parent)
        }
    }

    private fun currentRows(group: NativeGroupLayout) = (0 until group.pointerContent.childCount)
        .map(group.pointerContent::getChildAt)

    private fun fixture(block: (NativeGroupLayout, List<FrameLayout>, List<View>, () -> Unit) -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).create()
        val activity = controller.get()
        val manager = activity.getSystemService(AccessibilityManager::class.java)
        val wasEnabled = manager.isEnabled
        val wasExploring = manager.isTouchExplorationEnabled
        shadowOf(manager).setEnabled(true)
        shadowOf(manager).setTouchExplorationEnabled(true)
        try {
            val group = NativeGroupLayout(activity)
            val actions = (0..2).map { i -> View(activity).apply {
                contentDescription = "Action $i"
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
            } }
            val rows = actions.map { action -> FrameLayout(activity).apply {
                addView(action, FrameLayout.LayoutParams(48, 48))
            } }
            rows.forEachIndexed { i, row -> group.addRow(row, NativeGroupLayout.LayoutParams(-1, 64).apply {
                dividerTop = i > 0
            }) }
            val root = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                configureNativeFocusParking()
                addView(group, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            activity.setContentView(root)
            controller.start().resume().visible().windowFocusChanged(true)
            val layout = {
                val decor = activity.window.decorView
                decor.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY))
                decor.layout(0, 0, 320, 480)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                Unit
            }
            layout()
            block(group, rows, actions, layout)
        } finally {
            controller.close()
            shadowOf(manager).setTouchExplorationEnabled(wasExploring)
            shadowOf(manager).setEnabled(wasEnabled)
        }
    }
}
