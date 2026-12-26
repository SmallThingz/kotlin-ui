// SPDX-License-Identifier: Apache-2.0
package smallthingz.ui.components

import android.app.Activity
import android.app.Application
import android.os.Looper
import android.view.KeyEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import smallthingz.ui.common.ControlTheme
import smallthingz.ui.common.ToggleRow
import smallthingz.ui.common.ToggleState

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class RowDetailsRebindTest {
    private val enter = KeyEvent.KEYCODE_ENTER

    private fun withRow(test: (ToggleRow, () -> Boolean, MutableList<String>) -> Unit) {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        val context = activity.get()
        val calls = mutableListOf<String>()
        val details = { calls.add("details") }
        val toggle = ToggleRow(context, ToggleState("Updates", false, true, "Summary"),
            ControlTheme.resolve(context, false)) { calls.add("toggle") }
        try {
            toggle.bindDetails(1, "Details", details)
            context.setContentView(toggle.view)
            activity.visible().windowFocusChanged(true)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(toggle.view.isAttachedToWindow)
            assertTrue(toggle.view.onKeyDown(enter, KeyEvent(KeyEvent.ACTION_DOWN, enter)))
            test(toggle, details, calls)
        } finally {
            toggle.close()
            activity.pause().stop().destroy()
        }
    }

    @Test fun unchangedDetailsPreservePrimaryPress() = withRow { row, details, calls ->
        row.bindDetails(1, "Details".toCharArray().concatToString(), details)
        assertTrue(row.view.onKeyUp(enter, KeyEvent(KeyEvent.ACTION_UP, enter)))
        assertEquals(listOf("toggle"), calls)
    }

    @Test fun repeatedBindsPreserveLongPressWithoutPrimaryClick() = withRow { row, details, calls ->
        repeat(3) { row.bindDetails(1, "Details", details) }
        shadowOf(Looper.getMainLooper()).idleFor(ViewConfiguration.getLongPressTimeout().toLong() + 1,
            TimeUnit.MILLISECONDS)
        assertTrue(row.view.onKeyUp(enter, KeyEvent(KeyEvent.ACTION_UP, enter)))
        assertEquals(listOf("details"), calls)
    }

    @Test fun replacementRetiresPressAndAccessibilityUsesNewAction() = withRow { row, _, calls ->
        row.bindDetails(1, "Details") { calls.add("new") }
        assertFalse(row.view.onKeyUp(enter, KeyEvent(KeyEvent.ACTION_UP, enter)))
        assertTrue(calls.isEmpty())
        assertTrue(row.view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        assertEquals(listOf("new"), calls)
    }

    @Test fun removalRetiresPress() = withRow { row, _, calls ->
        row.bindDetails(1, "", null)
        assertFalse(row.view.onKeyUp(enter, KeyEvent(KeyEvent.ACTION_UP, enter)))
        assertTrue(calls.isEmpty())
    }
}
