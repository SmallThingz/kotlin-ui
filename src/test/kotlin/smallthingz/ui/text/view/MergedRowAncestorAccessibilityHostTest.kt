package smallthingz.ui.text.view

import android.app.Activity
import android.app.Application
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import java.time.Duration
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
import smallthingz.ui.components.NativeTopBarAction

/** Real attached toolbar nodes; no copied semantic tree or input/focus field mutation. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi",
    instrumentedPackages = ["smallthingz.ui.animation.view"])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Suppress("DEPRECATION")
class MergedRowAncestorAccessibilityHostTest {
    private var previousPaused = false
    private lateinit var previousDelay: Duration

    @Before fun controlFrames() {
        previousPaused = ShadowChoreographer.isPaused()
        previousDelay = ShadowChoreographer.getFrameDelay()
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    @After fun restoreFrames() {
        ShadowChoreographer.setFrameDelay(previousDelay)
        ShadowChoreographer.setPaused(previousPaused)
    }

    @Test fun standaloneActionHonorsHiddenAncestorAndRecoversThroughNoWrapper() =
        verifyRetirement(sourceBound = false)

    @Test fun sourceBoundActionAndRoleHonorHiddenAncestorDespitePresentSource() =
        verifyRetirement(sourceBound = true)

    private fun verifyRetirement(sourceBound: Boolean) = withToolbar(sourceBound) { f ->
        val initialBounds = Rect().also { assertTrue(f.leaf.getGlobalVisibleRect(it)) }
        assertExposed(f.leaf)
        assertTrue(f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(1, f.clicks)
        val role = if (sourceBound) children(f.leaf).last().also {
            assertEquals("android.widget.Button", checkNotNull(it.createAccessibilityNodeInfo()).className.toString())
        } else null

        f.page.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        assertTrue("Retained pixels remain shown", f.leaf.isShown)
        assertEquals(initialBounds, Rect().also { assertTrue(f.leaf.getGlobalVisibleRect(it)) })
        assertNull("Explicitly retired toolbar must not recreate a node", f.leaf.createAccessibilityNodeInfo())
        assertTrue(children(f.leaf).isEmpty())
        assertSuppressedInfo(f.leaf)
        assertFalse(f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertFalse(f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        assertFalse(f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_FOCUS, null))
        assertFalse(f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
        assertFalse(f.leaf.isAccessibilityFocused)
        assertEquals(1, f.clicks)
        if (role != null) {
            assertNull(role.createAccessibilityNodeInfo())
            assertSuppressedInfo(role)
            assertFalse(role.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
            assertFalse(role.isAccessibilityFocused)
        }

        // NO hides only this wrapper, not its descendants. Both NO wrappers remain in place.
        f.page.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, f.wrapper.importantForAccessibility)
        assertExposed(f.leaf)
        assertTrue(f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(2, f.clicks)
        if (role != null) {
            assertTrue(role in children(f.leaf))
            assertExposed(role, clickable = false)
            assertTrue(role.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
            assertTrue(role.isAccessibilityFocused)
            role.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS, null)
            assertFalse(role.isAccessibilityFocused)
        }
        f.page.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        assertExposed(f.leaf)
        assertTrue(f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(3, f.clicks)
    }

    @Test fun heldFocusCanBeClearedAfterRetirementAndSelfSuppressionAlsoApplies() = withToolbar(true) { f ->
        f.leaf.isFocusableInTouchMode = true
        assertTrue(f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_FOCUS, null))
        assertTrue(f.leaf.isFocused)
        assertTrue(f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
        assertTrue(f.leaf.isAccessibilityFocused)
        f.page.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        val inputFocusedAfterRetirement = f.leaf.isFocused
        // Cleanup follows the current public focus state, not an assumption that focus survived
        // retirement. Keep the final state assertion even when there was nothing left to clear.
        f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS, null)
        assertFalse(f.leaf.isAccessibilityFocused)
        val inputFocusedBeforeClear = f.leaf.isFocused
        val clearedInputFocus = f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLEAR_FOCUS, null)
        println("ancestor-focus afterRetirement=$inputFocusedAfterRetirement beforeClear=$inputFocusedBeforeClear " +
            "clearReturned=$clearedInputFocus afterClear=${f.leaf.isFocused}")
        if (inputFocusedBeforeClear) assertTrue(clearedInputFocus)
        assertFalse(f.leaf.isFocused)
        assertTrue("Cleared input focus returns to the owning root", f.root.isFocused)
        assertEquals(0, f.clicks)

        f.page.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        val role = children(f.leaf).last()
        assertTrue(role.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
        assertTrue(role.isAccessibilityFocused)
        f.page.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        role.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS, null)
        assertFalse(role.isAccessibilityFocused)
        f.page.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES

        f.leaf.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        assertNull(f.leaf.createAccessibilityNodeInfo())
        assertFalse(f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        f.leaf.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        assertExposed(f.leaf)
        assertTrue(f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(1, f.clicks)
    }

    @Test fun disabledAndExplicitSourceHiddenSemanticsRemainDistinctFromAncestorSuppression() = withToolbar(true) { f ->
        f.action.bindAction(1f, false, Color.BLACK, Color.BLACK) { f.clicks++ }
        val disabled = checkNotNull(f.leaf.createAccessibilityNodeInfo())
        try {
            assertTrue(disabled.isImportantForAccessibility)
            assertFalse(disabled.isEnabled)
            assertFalse(disabled.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
        } finally { disabled.recycle() }
        assertFalse(f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        f.action.bindAction(1f, true, Color.BLACK, Color.BLACK) { f.clicks++ }
        f.sourceHidden = true
        val hidden = checkNotNull(f.leaf.createAccessibilityNodeInfo())
        try {
            assertFalse(hidden.isImportantForAccessibility)
            assertFalse(hidden.isVisibleToUser)
        } finally { hidden.recycle() }
        // Existing explicit source presence/child mapping is not replaced by a generic
        // !isImportantForAccessibility filter: it remains independently source-controlled.
        assertEquals(2, children(f.leaf).size)
        f.sourceHidden = false
        assertExposed(f.leaf)
        assertTrue(f.leaf.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(1, f.clicks)
    }

    private fun assertExposed(view: View, clickable: Boolean = true) {
        val info = checkNotNull(view.createAccessibilityNodeInfo())
        try {
            assertTrue(info.isImportantForAccessibility)
            assertTrue(info.isVisibleToUser)
            assertEquals(clickable, info.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
            assertTrue(info.actionList.any { it.id == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS })
        } finally { info.recycle() }
    }

    private fun assertSuppressedInfo(view: View) {
        // Inspect the public initializer too: an already-retained caller must not receive
        // new acquisition actions even when normal createAccessibilityNodeInfo returns null.
        val info = AccessibilityNodeInfo.obtain()
        try {
            view.onInitializeAccessibilityNodeInfo(info)
            assertFalse(info.isImportantForAccessibility)
            assertFalse(info.isVisibleToUser)
            assertFalse(info.isScreenReaderFocusable)
            val acquisitions = setOf(AccessibilityNodeInfo.ACTION_CLICK, AccessibilityNodeInfo.ACTION_LONG_CLICK,
                AccessibilityNodeInfo.ACTION_FOCUS, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
            assertFalse(info.actionList.any { it.id in acquisitions })
        } finally { info.recycle() }
    }

    private fun children(view: ViewGroup) = ArrayList<View>().also(view::addChildrenForAccessibility)

    private class Fixture(val root: FrameLayout, val page: FrameLayout, val wrapper: FrameLayout,
        val action: NativeTopBarAction) {
        val leaf = action.accessibilityAction as ViewGroup
        var clicks = 0
        var sourceHidden = false
    }

    private fun withToolbar(sourceBound: Boolean, check: (Fixture) -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val context = controller.get()
        val manager = context.getSystemService(AccessibilityManager::class.java)
        val oldEnabled = manager.isEnabled
        val oldTouch = manager.isTouchExplorationEnabled
        shadowOf(manager).setEnabled(true)
        shadowOf(manager).setTouchExplorationEnabled(true)
        var lease: AutoCloseable? = null
        try {
            val root = FrameLayout(context).apply {
                // View.clearFocus requests root focus in non-touch mode. Give it a real
                // destination instead of automatically selecting the only focusable leaf again.
                isFocusableInTouchMode = true
                descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            }
            val page = FrameLayout(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES }
            val wrapper = FrameLayout(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
            val action = NativeTopBarAction(context, 1f, { root }, "Settings",
                rolePresent = true, initialTint = Color.BLACK)
            root.addView(page, FrameLayout.LayoutParams(-1, -1))
            page.addView(wrapper, FrameLayout.LayoutParams(-1, -1))
            wrapper.addView(action, FrameLayout.LayoutParams(48, 48))
            val f = Fixture(root, page, wrapper, action)
            action.bindAction(1f, true, Color.BLACK, Color.BLACK) { f.clicks++ }
            context.setContentView(root)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            assertTrue(f.leaf.isAttachedToWindow)
            controller.windowFocusChanged(true)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            assertTrue(f.leaf.hasWindowFocus())
            root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 360, 600)
            if (sourceBound) lease = action.bindAccessibility(PlainTextAccessibilityWindowScope(root),
                NativePlainTextViewGeometry(root, NativeTextSemanticsClipPolicy { NativeTextSemanticsClip.Unclipped }),
                { view -> NativeSourceAccessibilityNode.fromView(view).let {
                    it.copy(hidden = f.sourceHidden, visibleToUser = it.visibleToUser && !f.sourceHidden)
                } })
            check(f)
        } finally {
            lease?.close()
            controller.pause().stop().destroy()
            shadowOf(manager).setTouchExplorationEnabled(oldTouch)
            shadowOf(manager).setEnabled(oldEnabled)
        }
    }
}
