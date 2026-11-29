package smallthingz.ui.components

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import java.time.Duration
import java.util.concurrent.TimeUnit.MILLISECONDS
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowChoreographer

/** Real row callbacks only; no application operations, popup, or synthetic input admission. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class NativeSettingsRowAdmissionHostTest {
    private lateinit var oldFrameDelay: Duration
    private var oldPaused = false

    @Before fun finiteFrameClock() {
        oldFrameDelay = ShadowChoreographer.getFrameDelay()
        oldPaused = ShadowChoreographer.isPaused()
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        ShadowChoreographer.setPaused(true)
    }

    @After fun restoreFrameClock() {
        ShadowChoreographer.setFrameDelay(oldFrameDelay)
        ShadowChoreographer.setPaused(oldPaused)
    }

    @Test fun pageLeaseRefusesRealClickAndLongActionsThenReleaseRestoresThem() = withRow { row, _ ->
        var clicks = 0
        var longs = 0
        row.bind("Fixture", "Detail", onClick = { clicks++ })
        row.setOnLongClickListener { longs++; true }
        row.isSelected = true
        val description = row.contentDescription.toString()
        val node = row.createAccessibilityNodeInfo()
        try {
            assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
            assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK })
        } finally { node.recycle() }
        fun actions(expected: Boolean) {
            assertEquals(expected, row.performClick())
            // View reports a handled semantic action independently of performClick's result.
            // Actual callback counts below, plus direct return values, prove effect admission.
            assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
            assertEquals(expected, row.performLongClick())
            assertEquals(expected, row.performLongClick(11f, 13f))
            assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        }
        val lease = checkNotNull(NativePageTransition.InputRoot.blockFrom(row))
        try {
            actions(false)
            assertEquals(0, clicks)
            assertEquals(0, longs)
            assertTrue(row.isSelected)
            assertEquals(description, row.contentDescription.toString())
        } finally { lease.close() }
        actions(true)
        assertEquals(2, clicks)
        assertEquals(3, longs)
        assertTrue(row.isSelected)
        assertEquals(description, row.contentDescription.toString())
    }

    @Test fun genericInputGateStillRefusesBothActionsWithoutAPageLease() = withRow { row, gate ->
        var clicks = 0
        var longs = 0
        row.bind("Fixture", onClick = { clicks++ })
        row.setOnLongClickListener { longs++; true }
        gate.acceptsNativeInput = false
        assertFalse(row.performClick())
        // The platform acknowledges the action even when the guarded effect is refused.
        assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertFalse(row.performLongClick())
        assertFalse(row.performLongClick(11f, 13f))
        assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        assertEquals(0, clicks)
        assertEquals(0, longs)
        gate.acceptsNativeInput = true
        assertTrue(row.performClick())
        assertTrue(row.performLongClick(11f, 13f))
        assertEquals(1, clicks)
        assertEquals(1, longs)
    }

    @Test fun longOnlyRowNeedsBothOwnersToAdmitButNoPrimaryAction() = withRow { row, gate ->
        var longs = 0
        row.bind("Long only")
        row.setOnLongClickListener { longs++; true }
        assertFalse(row.isClickable)
        val lease = checkNotNull(NativePageTransition.InputRoot.blockFrom(row))
        gate.acceptsNativeInput = false
        try {
            assertFalse(row.performLongClick(11f, 13f))
            gate.acceptsNativeInput = true
            assertFalse(row.performLongClick())
            assertEquals(0, longs)
        } finally { lease.close() }
        assertTrue(row.performLongClick(11f, 13f))
        assertEquals(1, longs)
        assertFalse(row.isClickable)
    }

    @Test fun admittedLongFallbackKeepsCoordinatesAndBlockedFallbackHasNoEffects() = withRow { row, _ ->
        var declinedLongs = 0
        row.bind("Context action")
        row.setOnLongClickListener { declinedLongs++; false }
        val lease = checkNotNull(NativePageTransition.InputRoot.blockFrom(row))
        try {
            assertFalse(row.performLongClick(11f, 13f))
            assertEquals(0, declinedLongs)
            assertTrue(row.contextPoints.isEmpty())
            assertEquals(0, row.contextMenus)
        } finally { lease.close() }
        assertTrue(row.performLongClick(11f, 13f))
        assertEquals(listOf(11f to 13f), row.contextPoints)
        assertTrue(row.performLongClick())
        assertEquals("Coordinate overload must restore the ordinary no-coordinate fallback", 1, row.contextMenus)
        assertEquals(2, declinedLongs)
    }

    @Test fun identicalGeometryKeepsLatestActionAndSemanticsWithoutRequestingLayout() = withRow { row, _ ->
        val icon = ColorDrawable(Color.RED)
        var oldClicks = 0
        var latestClicks = 0
        row.bind("Fixture", "Detail", icon, "On") { oldClicks++ }
        row.isSelected = true
        layoutRow(row, 320)
        val before = geometry(row)
        val description = row.contentDescription

        row.bind("Fixture", "Detail", icon, "On") { latestClicks++ }
        assertFalse("Equal geometry must not dirty the attached row's layout", row.isLayoutRequested)
        assertEquals(before, geometry(row))
        assertEquals(description, row.contentDescription)
        assertTrue(row.isSelected)
        assertTrue(row.isEnabled)
        assertTrue(row.performClick())
        assertEquals(0, oldClicks)
        assertEquals(1, latestClicks)

        row.bind("Fixture", "Detail", icon, "On", onClick = null)
        assertFalse(row.isClickable)
        assertFalse(row.isFocusable)
        assertNull(row.contentDescription)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, row.importantForAccessibility)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO, row.titleView.importantForAccessibility)
        row.performClick()
        assertEquals(1, latestClicks)
        row.bind("Fixture", "Detail", icon, "On") { latestClicks++ }
        assertTrue(row.isClickable)
        assertTrue(row.isFocusable)
        assertEquals(description, row.contentDescription)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, row.importantForAccessibility)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, row.titleView.importantForAccessibility)
        assertTrue(row.performClick())
        assertEquals(2, latestClicks)
        assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(3, latestClicks)
        assertEquals(0, oldClicks)

        layoutRow(row, 320)
        icon.invalidateSelf()
        row.bind("Fixture", "Detail", icon, "On") { latestClicks++ }
        assertFalse("Same drawable invalidation is paint-only", row.isLayoutRequested)
        assertSame(icon, (row.getChildAt(0) as android.widget.ImageView).drawable)
        assertEquals(before, geometry(row))
    }

    @Test fun changedBindingsReflowAtNarrowWidthsWithRtlAndLargeText() {
        for (fontScale in listOf(1f, 1.6f)) for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            withRow(fontScale) { row, _ ->
                row.layoutDirection = direction
                val width = if (fontScale == 1f && direction == View.LAYOUT_DIRECTION_LTR) 320 else 144
                val title = "A longer title that must wrap at the available width"
                val detail = "Additional detail on a separate line"
                val value = "A trailing value"
                val icon = ColorDrawable(Color.RED)
                val bindings = listOf(
                    Triple("A", null, null),
                    Triple(title, null, null),
                    Triple(title, detail, null),
                    Triple(title, detail, value),
                )
                var previousHeight = 0
                for ((index, binding) in bindings.withIndex()) {
                    val beforeRequest = "row=${row.isLayoutRequested}, text=${row.getChildAt(1).isLayoutRequested}, " +
                        "trailing=${row.getChildAt(2).isLayoutRequested}, value=${row.valueView.isLayoutRequested}, " +
                        "trailingVisibility=${row.getChildAt(2).visibility}"
                    row.bind(binding.first, binding.second, value = binding.third)
                    assertTrue("Changed text/presence must request layout: font=$fontScale direction=$direction " +
                        "width=$width binding=$index before=[$beforeRequest] " +
                        "afterTrailing=${row.getChildAt(2).isLayoutRequested} afterValue=${row.valueView.isLayoutRequested}",
                        row.isLayoutRequested)
                    layoutRow(row, width)
                    assertEquals(direction, row.layoutDirection)
                    if (index in 1..2) assertTrue("Added title/detail must grow the row", row.height > previousHeight)
                    previousHeight = row.height
                    val fresh = Row(row.context).apply {
                        layoutDirection = direction
                        bind(binding.first, binding.second, value = binding.third)
                    }
                    layoutRow(fresh, width)
                    assertEquals("Retained geometry must match a fresh binding", geometry(fresh), geometry(row))
                    if (index == 3 && width == 144) assertTrue("Long value stacks below the title/detail",
                        row.getChildAt(2).top >= row.getChildAt(1).bottom)
                }
                row.bind(title, detail, icon, value)
                assertTrue("Showing the icon must request layout", row.isLayoutRequested)
                layoutRow(row, width)
                val withIcon = geometry(row)
                val replacement = object : ColorDrawable(Color.BLUE) {
                    override fun getIntrinsicWidth() = 80
                    override fun getIntrinsicHeight() = 60
                }
                row.bind(title, detail, replacement, value)
                layoutRow(row, width)
                assertSame(replacement, (row.getChildAt(0) as android.widget.ImageView).drawable)
                assertEquals("Changing drawable identity retains the fixed icon slot", withIcon, geometry(row))
                row.bind(title, detail, value = value)
                assertTrue("Hiding the icon must request layout", row.isLayoutRequested)
                layoutRow(row, width)
                val fresh = Row(row.context).apply {
                    layoutDirection = direction
                    bind(title, detail, value = value)
                }
                layoutRow(fresh, width)
                assertEquals(geometry(fresh), geometry(row))
                row.bind("A")
                assertTrue("Removing detail/value must request layout", row.isLayoutRequested)
                layoutRow(row, width)
                assertTrue("Removing wrapped content must shrink the row", row.height < previousHeight)
                val short = geometry(row)
                row.bind("B")
                assertEquals("Equal-size character replacement still updates text", "B", row.titleView.text.toString())
                layoutRow(row, width)
                assertEquals(short, geometry(row))
            }
        }
    }

    private fun layoutRow(row: NativeSettingsRow, width: Int) {
        row.measure(exact(width), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        row.layout(0, 0, row.measuredWidth, row.measuredHeight)
        assertFalse(row.isLayoutRequested)
    }

    /** Ignore stale bounds of GONE children; compare the complete currently measured subtree. */
    private fun geometry(view: View): List<Int> = buildList {
        addAll(listOf(view.left, view.top, view.right, view.bottom, view.measuredWidth, view.measuredHeight))
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            val child = view.getChildAt(index)
            if (child.visibility != View.GONE) addAll(geometry(child))
        }
    }

    private class GateHost(context: Context) : FrameLayout(context), NativeInputGate {
        override var acceptsNativeInput = true
    }

    /** Observe the platform fallback boundary without creating a real context menu. */
    private class Row(context: Context) : NativeSettingsRow(context, NativeColorScheme.fallback(false).settingsControls) {
        val contextPoints = mutableListOf<Pair<Float, Float>>()
        var contextMenus = 0
        override fun showContextMenu(x: Float, y: Float): Boolean {
            contextPoints += x to y
            return true
        }
        override fun showContextMenu(): Boolean { contextMenus++; return true }
    }

    private fun withRow(fontScale: Float = 1f, block: (Row, GateHost) -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val originalFlags = activity.applicationInfo.flags
        activity.applicationInfo.flags = originalFlags or ApplicationInfo.FLAG_SUPPORTS_RTL
        val root = NativePageTransition.InputRoot(activity)
        val gate = GateHost(activity)
        val rowContext = if (fontScale == 1f) activity else activity.createConfigurationContext(
            Configuration(activity.resources.configuration).apply { this.fontScale = fontScale })
        val row = Row(rowContext)
        root.addView(gate, FrameLayout.LayoutParams(-1, -1))
        gate.addView(row, FrameLayout.LayoutParams(320, 88))
        activity.setContentView(root)
        try {
            controller.visible()
            shadowOf(Looper.getMainLooper()).idleFor(16, MILLISECONDS)
            assertTrue(row.isAttachedToWindow)
            controller.windowFocusChanged(true)
            shadowOf(Looper.getMainLooper()).idleFor(16, MILLISECONDS)
            root.measure(exact(360), exact(640))
            root.layout(0, 0, 360, 640)
            assertTrue(row.isShown)
            assertTrue(row.hasWindowFocus())
            block(row, gate)
        } finally {
            controller.pause().stop().destroy()
            activity.applicationInfo.flags = originalFlags
        }
    }

    private fun exact(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
}
