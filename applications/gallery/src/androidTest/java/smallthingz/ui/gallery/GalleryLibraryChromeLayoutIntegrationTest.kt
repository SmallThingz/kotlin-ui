package smallthingz.ui.gallery

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import smallthingz.ui.common.NativeSurfaceInputAdmission
import smallthingz.ui.components.NativeMenuAccessibilityTestActivity
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class GalleryLibraryChromeLayoutIntegrationTest {
    @Test fun optionalCommandsOverflowAndReturnWithoutAddingRowsOrReplacingViews() = withActivity { activity ->
        for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            val chrome = TestChrome(activity).apply { layoutDirection = direction }
            chrome.bind()
            activity.setContentView(chrome)
            val rowHeight = dp(activity, 48) + 2 * dp(activity, 2)

            place(chrome, dp(activity, 600))
            assertEquals(rowHeight, chrome.height)
            assertTraversal(chrome.leading, chrome.heading, chrome.access, chrome.filter, chrome.action)
            assertEquals(View.VISIBLE, chrome.access.visibility)
            assertEquals(View.VISIBLE, chrome.filter.visibility)

            chrome.access.isFocusableInTouchMode = true
            chrome.action.isFocusableInTouchMode = true
            assertTrue(chrome.access.requestFocusFromTouch())
            place(chrome, dp(activity, 200))
            assertSame(chrome.action, chrome.findFocus())
            assertEquals(rowHeight, chrome.height)
            assertEquals(View.GONE, chrome.access.visibility)
            assertEquals(View.GONE, chrome.filter.visibility)
            assertTrue(chrome.overflows(chrome.access))
            assertTrue(chrome.overflows(chrome.filter))
            assertTraversal(chrome.leading, chrome.heading, chrome.action)
            assertTrue(if (direction == View.LAYOUT_DIRECTION_LTR) chrome.heading.right <= chrome.action.left
                else chrome.action.right <= chrome.heading.left)

            chrome.setFilterAvailable(false)
            assertTrue(!chrome.overflows(chrome.filter))
            place(chrome, dp(activity, 600))
            assertEquals(rowHeight, chrome.height)
            assertEquals(View.VISIBLE, chrome.access.visibility)
            assertSame(chrome, chrome.filter.parent)
            assertEquals(View.GONE, chrome.filter.visibility)
            assertTraversal(chrome.leading, chrome.heading, chrome.access, chrome.action)
        }
    }

    @Test fun overflowDoesNotTakeFocusFromDetachedHiddenInactiveOrIneligibleChrome() = withActivity { activity ->
        val host = focusFallback(activity)
        activity.setContentView(host)

        fun exercise(attach: Boolean, changeState: (TestChrome) -> Unit) {
            val chrome = focusableChrome(activity)
            val parent = if (attach) host else focusFallback(activity)
            mount(parent, chrome)
            place(chrome, dp(activity, 600))
            assertTrue(chrome.access.requestFocusFromTouch())
            assertSame(chrome.access, chrome.findFocus())
            changeState(chrome)
            place(chrome, dp(activity, 200))
            assertTrue(chrome.overflows(chrome.access))
            assertFalse(chrome.action.isFocused)
            parent.removeView(chrome)
        }

        exercise(attach = false) { assertFalse(it.isAttachedToWindow) }
        exercise(attach = true) { it.visibility = View.INVISIBLE }
        exercise(attach = true) {
            assertTrue(it.isShown && it.hasWindowFocus())
            it.ownsInput = false
        }
        exercise(attach = true) {
            assertTrue(it.isShown && it.hasWindowFocus())
            it.action.isEnabled = false
        }
    }

    @Test fun coveredChromeDoesNotTransferFocusToOverflow() = withWindow { activity ->
        lateinit var chrome: TestChrome
        var cover: Dialog? = null
        try {
            main {
                chrome = focusableChrome(activity)
                val host = focusFallback(activity)
                activity.setContentView(host)
                mount(host, chrome)
                place(chrome, dp(activity, 600))
                assertTrue(chrome.access.requestFocusFromTouch())
                cover = Dialog(activity).also {
                    it.setContentView(View(activity))
                    it.show()
                }
            }
            awaitWindowFocus(activity, focused = false)
            main {
                assertTrue(chrome.isShown && chrome.isAttachedToWindow)
                assertFalse(chrome.hasWindowFocus())
                assertSame(chrome.access, chrome.findFocus())
                place(chrome, dp(activity, 200))
                assertTrue(chrome.overflows(chrome.access))
                assertFalse(chrome.action.isFocused)
            }
        } finally {
            main { cover?.dismiss() }
        }
    }

    @Test fun emptyChromeMeasuresAndDeferredBindingPopulatesTheSameInstance() = withActivity { activity ->
        val empty = GalleryLibraryChromeLayout(activity).apply {
            minimumWidth = dp(activity, 80)
            minimumHeight = dp(activity, 28)
        }
        val widthLimit = dp(activity, 60)
        empty.measure(View.MeasureSpec.makeMeasureSpec(widthLimit, View.MeasureSpec.AT_MOST), unspecified())
        empty.layout(0, 0, empty.measuredWidth, empty.measuredHeight)
        assertEquals(widthLimit, empty.width)
        assertEquals(dp(activity, 28), empty.height)
        assertEquals(0, empty.childCount)

        val chrome = TestChrome(activity)
        activity.setContentView(chrome)
        assertTrue(chrome.isAttachedToWindow)
        val width = dp(activity, 360)
        place(chrome, width)
        assertEquals(width, chrome.width)
        assertEquals(0, chrome.height)
        assertEquals(0, chrome.childCount)

        val deferredMinimum = dp(activity, 28)
        chrome.minimumHeight = deferredMinimum
        chrome.dispatchConfigurationChanged(Configuration(activity.resources.configuration))
        place(chrome, width)
        assertEquals(deferredMinimum, chrome.height)
        assertEquals(0, chrome.childCount)

        chrome.bind()
        place(chrome, width)
        assertEquals(dp(activity, 48) + 2 * dp(activity, 2), chrome.height)
        assertTrue(chrome.heading.width > 0 && chrome.heading.height > 0)
        assertEquals(dp(activity, 48), chrome.action.width)
        assertEquals(dp(activity, 48), chrome.action.height)
        assertSame(chrome, chrome.heading.parent)
        assertSame(chrome, chrome.action.parent)
    }

    private class TestChrome(context: Context) : GalleryLibraryChromeLayout(context), NativeSurfaceInputAdmission {
        var ownsInput = true
        override fun admitsSurfaceInput(descendant: View) = ownsInput

        val leading = slot(context, 48, 48)
        val heading = slot(context, 80, 24)
        val action = slot(context, 48, 48)
        val access = slot(context, 240, 36)
        val filter = slot(context, 48, 48)

        fun bind() = bindChromeViews(leading, heading, action, search = null,
            optionalActions = listOf(access, filter), optionalLeading = false, centered = true)

        fun overflows(view: View) = isInChromeOverflow(view)
        fun setFilterAvailable(available: Boolean) = setOptionalActionAvailable(filter, available)
    }

    private fun assertTraversal(vararg views: View) {
        for (index in 1 until views.size) {
            assertEquals(views[index - 1].id, views[index].accessibilityTraversalAfter)
        }
    }

    private fun place(chrome: GalleryLibraryChromeLayout, width: Int) {
        chrome.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), unspecified())
        chrome.layout(0, 0, chrome.measuredWidth, chrome.measuredHeight)
    }

    private fun focusableChrome(context: Context) = TestChrome(context).apply {
        bind()
        access.isFocusableInTouchMode = true
        action.isFocusableInTouchMode = true
    }

    private fun focusFallback(context: Context) = FrameLayout(context).apply {
        isFocusableInTouchMode = true
        descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
    }

    private fun mount(host: FrameLayout, chrome: TestChrome) {
        host.addView(chrome, FrameLayout.LayoutParams(dp(host.context, 600), ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun withActivity(action: (Activity) -> Unit) = withWindow { activity -> main { action(activity) } }

    private fun withWindow(action: (Activity) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(instrumentation.context, NativeMenuAccessibilityTestActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent)
        try {
            awaitWindowFocus(activity, focused = true)
            action(activity)
        } finally {
            main { activity.finish() }
        }
    }

    private fun awaitWindowFocus(activity: Activity, focused: Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            var matches = false
            main { matches = activity.window.decorView.hasWindowFocus() == focused }
            if (matches) return
            SystemClock.sleep(20)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("Activity window focus did not become $focused")
    }

    private fun main(action: () -> Unit) {
        var result: Result<Unit>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(action) }
        checkNotNull(result).getOrThrow()
    }

    private companion object {
        fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).roundToInt()

        fun unspecified() = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)

        fun slot(context: Context, width: Int, height: Int) = object : View(context) {
            init { id = generateViewId() }

            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                setMeasuredDimension(
                    resolveSize(dp(context, width), widthMeasureSpec),
                    resolveSize(dp(context, height), heightMeasureSpec),
                )
            }
        }
    }
}
