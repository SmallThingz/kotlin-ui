package smallthingz.ui.injector

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import smallthingz.ui.components.NativeChip
import smallthingz.ui.components.NativePageTransition

@RunWith(RobolectricTestRunner::class)
@Config(application = InjectCompositeHostApplication::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InjectApplicationChoiceTileLongPressTest {
    @Test fun heldPressAndReleaseNeverDispatchOrdinaryClickForEitherOwner() = withTile { tile, root ->
        var selections = 0
        var explanations = 0
        var details = 0
        tile.onSelectionRequest = { selections++; true }
        tile.onExplanationRequest = { explanations++; true }
        tile.bindLongPressAction("Sensor details") { details++ }
        for (unavailable in listOf(false, true)) {
            tile.bindChoice("App", "example.app", selected = true,
                unavailableDescription = if (unavailable) "Unavailable fixture" else null)
            layout(root)
            val down = SystemClock.uptimeMillis()
            pointer(tile, down, MotionEvent.ACTION_DOWN)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(
                ViewConfiguration.getLongPressTimeout().toLong() + ViewConfiguration.getTapTimeout() + 50))
            assertEquals(if (unavailable) 2 else 1, details)
            pointer(tile, down, MotionEvent.ACTION_UP)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, selections)
            assertEquals(0, explanations)
            assertTrue((tile.getChildAt(0) as NativeChip).isChecked)
            val tap = SystemClock.uptimeMillis()
            pointer(tile, tap, MotionEvent.ACTION_DOWN)
            pointer(tile, tap, MotionEvent.ACTION_UP)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(if (unavailable) 0 else 1, selections)
            assertEquals(if (unavailable) 1 else 0, explanations)
            selections = 0; explanations = 0
        }
    }

    @Test fun labelledAccessibilityActionPreservesTapAndHonorsPageGateClearAndRebind() = withTile { tile, root ->
        var old = 0
        var replacement = 0
        var taps = 0
        tile.onSelectionRequest = { taps++; true }
        tile.onExplanationRequest = { taps++; true }
        for (unavailable in listOf(false, true)) {
            tile.bindChoice("App", "example.app", selected = false,
                unavailableDescription = if (unavailable) "Unavailable fixture" else null)
            tile.bindLongPressAction("Sensor details") { old++ }
            layout(root)
            val owner = tile.getChildAt(if (unavailable) 4 else 0) as NativeChip
            val node = owner.createAccessibilityNodeInfo()
            try {
                assertEquals("Sensor details", node.actionList.single { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK }.label.toString())
                assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
                assertEquals(!unavailable, node.isCheckable)
            } finally { node.recycle() }
            val before = old
            val lease = checkNotNull(NativePageTransition.InputRoot.blockFrom(owner))
            try { assertFalse(owner.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null)) }
            finally { lease.close() }
            assertEquals(before, old)
            assertTrue(owner.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
            assertEquals(before + 1, old)
            assertEquals(0, taps)
            tile.clearBinding()
            assertFalse(owner.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
            tile.bindLongPressAction("New details") { replacement++ }
            tile.bindChoice("New app", "example.new", selected = true,
                unavailableDescription = if (unavailable) "Unavailable fixture" else null)
            assertTrue(owner.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
            assertEquals(before + 1, old)
            assertTrue((tile.getChildAt(0) as NativeChip).isChecked)
            tile.bindLongPressAction(null, null)
            assertFalse(owner.isLongClickable)
            assertFalse(owner.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        }
        assertEquals(2, replacement)
        tile.close()
        assertFalse((tile.getChildAt(4) as NativeChip).performLongClick())
    }

    @Test fun retiringBindingDoesNotReattachPreviousActionToNewChoice() = withTile { tile, root ->
        var oldDetails = 0
        var taps = 0
        tile.onSelectionRequest = { taps++; true }
        tile.bindChoice("App A", "example.a", selected = false)
        tile.bindLongPressAction("App A details") { oldDetails++ }
        layout(root)
        val owner = tile.getChildAt(0) as NativeChip
        assertTrue(owner.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        assertEquals(1, oldDetails)
        tile.clearBinding()
        tile.bindChoice("App B", "example.b", selected = true)
        assertFalse(owner.isLongClickable)
        val node = owner.createAccessibilityNodeInfo()
        try { assertFalse(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK }) }
        finally { node.recycle() }
        assertFalse(owner.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        assertEquals(1, oldDetails)
        assertTrue(owner.performClick())
        assertEquals(1, taps)
        assertTrue(owner.isChecked)
    }

    @Test fun clearBindingDuringHeldPressCannotActivateReboundApp() = withTile { tile, root ->
        var old = 0
        var next = 0
        var taps = 0
        tile.onSelectionRequest = { taps++; true }
        tile.bindLongPressAction("Old details") { old++ }
        tile.bindChoice("Old", "old", selected = false)
        layout(root)
        val down = SystemClock.uptimeMillis()
        pointer(tile, down, MotionEvent.ACTION_DOWN)
        tile.clearBinding()
        tile.bindLongPressAction("New details") { next++ }
        tile.bindChoice("New", "new", selected = false)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout().toLong() + 150))
        // Rebinding cancels pending native work; no old or new long action may be delivered.
        pointer(tile, down, MotionEvent.ACTION_CANCEL)
        assertEquals(0, old); assertEquals(0, next); assertEquals(0, taps)
    }

    private fun pointer(tile: View, down: Long, action: Int) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 45f, 60f, 0)
        try { tile.dispatchTouchEvent(event) } finally { event.recycle() }
    }
    private fun layout(root: View) {
        root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 360, 640)
    }
    private fun withTile(block: (InjectApplicationChoiceTile, FrameLayout) -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible().windowFocusChanged(true)
        val activity = controller.get()
        val root = NativePageTransition.InputRoot(activity)
        val tile = InjectApplicationChoiceTile(activity, InjectAppearance(activity, InjectDesign.theme(activity, false)))
        root.addView(tile, FrameLayout.LayoutParams(90, 120))
        activity.setContentView(root)
        controller.windowFocusChanged(true)
        try { block(tile, root) } finally { tile.close(); controller.pause().stop().destroy() }
    }
}
