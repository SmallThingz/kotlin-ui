package smallthingz.ui.control

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.HorizontalScrollView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import smallthingz.ui.components.NativeSwipeDismissLayout
import smallthingz.ui.components.NativeUiAppearance

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
class ControlChromeTest {
    private class FakeHost : ControlHost {
        val events = mutableListOf<String>()
        override fun editAddress() { events += "edit" }
        override fun action(id: String) { events += id }
        override fun dismiss(id: Long) { events += "dismiss $id" }
        override fun undo(id: Long) { events += "undo $id" }
        override fun download(id: Long) { events += "download $id" }
    }

    private fun View.resize(w: Int, h: Int) {
        fun exact(n: Int) = View.MeasureSpec.makeMeasureSpec(n, View.MeasureSpec.EXACTLY)
        measure(exact(w), exact(h))
        layout(0, 0, w, h)
    }

    @Test fun movesActionsAndKeepsUndoInsideViewport() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        val host = FakeHost()
        val page = View(activity)
        val chrome = ControlChrome(activity, NativeUiAppearance.Default.resolveColorScheme(activity, false), host, page)
        try {
            activity.setContentView(chrome)
            controller.windowFocusChanged(true)
            val actions = listOf(ChromeAction("tabs", "Tabs"))
            val notice = UndoNotice(7, "Tab closed", "Undo")
            chrome.bind(AddressEdge.Top, "Location", actions, notice)
            chrome.resize(360, 640)
            val bar = chrome.getChildAt(0) as ViewGroup
            val navigation = bar.getChildAt(1) as ViewGroup
            val strip = navigation.getChildAt(0) as HorizontalScrollView
            val group = strip.getChildAt(0) as ViewGroup
            val tabs = group.getChildAt(0)
            chrome.bind(AddressEdge.Top, "Location", listOf(ChromeAction("back", "Back")) + actions, notice)
            assertSame(tabs, group.getChildAt(1))
            chrome.bind(AddressEdge.Top, "Location", actions, notice)
            assertSame(tabs, group.getChildAt(0))
            val viewport = page.parent as ViewGroup
            assertEquals(bar.bottom, viewport.top)
            chrome.bind(AddressEdge.Bottom, "Location", actions, notice)
            chrome.resize(640, 320)
            assertSame(navigation, bar.getChildAt(0))
            assertEquals(viewport.bottom, bar.top)
            val swipe = viewport.getChildAt(1) as NativeSwipeDismissLayout
            assertTrue(swipe.height > 0)
            assertEquals(viewport.height, swipe.bottom)
            val matches = ArrayList<View>()
            swipe.findViewsWithText(matches, "Undo", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
            matches.single().performClick()
            assertEquals(listOf("undo 7"), host.events)
            chrome.bind(AddressEdge.Bottom, "Location", actions, notice.copy(id = 8))
            assertTrue(swipe.performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS, null))
            assertEquals(listOf("undo 7", "dismiss 8"), host.events)
            chrome.bind(AddressEdge.Bottom, "Location", actions)
            assertEquals(View.GONE, swipe.visibility)
        } finally {
            chrome.close()
            controller.pause().stop().destroy()
        }
    }

    @Test fun overflowStaysReachableAcrossResizesAndLongAddresses() = withChrome { chrome, page, host ->
        val commands = List(8) { ChromeAction("action$it", "Action $it") }
        val more = ChromeAction("menu", "More")
        val address = "https://example.invalid/" + "long-path/".repeat(100)
        chrome.bind(AddressEdge.Bottom, address, commands, UndoNotice(2, "Tab closed", "Undo"), more)
        val viewport = page.parent as ViewGroup
        val bar = chrome.getChildAt(1) as ViewGroup
        val navigation = bar.getChildAt(0) as ViewGroup
        val strip = navigation.getChildAt(0) as HorizontalScrollView
        val pinned = navigation.getChildAt(1) as ViewGroup
        for ((width, height) in listOf(240 to 360, 640 to 240, 1200 to 800, 240 to 360)) {
            chrome.resize(width, height)
            assertEquals(height, bar.bottom)
            assertEquals(bar.height, bar.getChildAt(1).bottom)
            assertEquals(navigation.bottom, bar.getChildAt(1).top)
            assertEquals(bar.top, viewport.bottom)
            assertTrue(page.height > viewport.getChildAt(1).height)
            assertEquals(viewport.height, viewport.getChildAt(1).bottom)
            assertTrue(strip.width > 0)
            assertTrue(pinned.width >= 48)
            assertEquals(strip.right, pinned.left)
            assertEquals(width, pinned.right)
            strip.scrollTo(10000, 0)
            if (width == 240) assertTrue(strip.scrollX > 0)
            assertEquals(width, pinned.right)
        }
        pinned.getChildAt(0).performClick()
        chrome.bind(AddressEdge.Bottom, address, commands, overflow = more.copy(enabled = false))
        pinned.getChildAt(0).performClick()
        assertEquals(listOf("menu"), host.events)
        chrome.bind(AddressEdge.Bottom, address, commands, overflow = more.copy(label = "Other actions ".repeat(8)))
        chrome.resize(240, 360)
        assertTrue(strip.width >= 120)
        chrome.bind(AddressEdge.Bottom, address, emptyList(), overflow = more)
        chrome.resize(240, 360)
        assertEquals(240, pinned.right)
        assertEquals(View.GONE, strip.visibility)
        chrome.bind(AddressEdge.Bottom, address, emptyList())
        assertEquals(View.GONE, navigation.visibility)
    }

    private fun withChrome(block: (ControlChrome, View, FakeHost) -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        val host = FakeHost()
        val page = View(activity)
        val chrome = ControlChrome(activity, NativeUiAppearance.Default.resolveColorScheme(activity, false), host, page)
        try {
            activity.setContentView(chrome)
            controller.windowFocusChanged(true)
            block(chrome, page, host)
        } finally {
            chrome.close()
            controller.pause().stop().destroy()
        }
    }

    @Test fun swipeHidesImmediatelyAndCannotTriggerUndoOrReviveOnRefresh() = withChrome { chrome, page, host ->
        val swipe = (page.parent as ViewGroup).getChildAt(1)
        fun bind(id: Long) {
            chrome.bind(AddressEdge.Bottom, "Address", emptyList(), UndoNotice(id, "Tab closed", "Undo"))
            chrome.resize(360, 640)
        }
        fun gesture(dx: Float, dy: Float = 0f, beforeUp: () -> Unit = {}) {
            val start = SystemClock.uptimeMillis()
            val y = swipe.height / 2f
            fun send(action: Int, time: Long, x: Float, ordinate: Float) {
                val event = MotionEvent.obtain(start, start + time, action, x, ordinate, 0)
                try { swipe.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            send(MotionEvent.ACTION_DOWN, 0, 180f, y)
            send(MotionEvent.ACTION_MOVE, 20, 180f + dx, y + dy)
            beforeUp()
            send(MotionEvent.ACTION_UP, 40, 180f + dx, y + dy)
            shadowOf(Looper.getMainLooper()).idle()
        }
        bind(7)
        gesture(0f, ViewConfiguration.get(chrome.context).scaledTouchSlop + 1f)
        assertEquals(emptyList<String>(), host.events)
        gesture(140f) { chrome.resize(640, 320) }
        assertEquals(emptyList<String>(), host.events)
        bind(7)
        gesture(-140f)
        assertEquals(View.GONE, swipe.visibility)
        bind(7)
        assertEquals(View.GONE, swipe.visibility)
        bind(8)
        gesture(0f)
        gesture(140f)
        assertEquals(listOf("dismiss 7", "undo 8", "dismiss 8"), host.events)
    }

    @Test fun recreationReusesPageAndRebindsOnlyCurrentActions() = withChrome { original, page, host ->
        val activity = original.context as Activity
        val menu = ChromeAction("more", "More")
        val commands = listOf(ChromeAction("tabs", "Tabs"))
        original.bind(AddressEdge.Bottom, "Address", commands, UndoNotice(1, "Closed", "Undo"), menu)
        original.resize(320, 640)
        val retired = (page.parent as ViewGroup).getChildAt(1)
        original.close()
        val restored = ControlChrome(activity, NativeUiAppearance.Default.resolveColorScheme(activity, true), host, page)
        try {
            activity.setContentView(restored)
            restored.bind(AddressEdge.Bottom, "Address", commands, UndoNotice(2, "Closed", "Undo"), menu)
            restored.resize(640, 320)
            val viewport = page.parent as ViewGroup
            assertSame(viewport, restored.getChildAt(0))
            assertEquals(320, restored.getChildAt(1).bottom)
            assertFalse(retired.performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS, null))
            assertTrue(viewport.getChildAt(1).performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS, null))
            assertEquals(listOf("dismiss 2"), host.events)
        } finally { restored.close() }
    }

    @Test fun restoredDownloadFollowsIdAfterLoadingAndReorder() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        val host = FakeHost()
        try {
            val anchor = DownloadAnchor(5, -9)
            val downloads = ControlDownloads(activity, NativeUiAppearance.Default.resolveColorScheme(activity, false),
                host, anchor)
            activity.setContentView(downloads)
            downloads.bind(emptyList())
            downloads.resize(320, 240)
            assertEquals(anchor, downloads.anchor())
            val rows = (0L..30L).map { DownloadRow(it, "File $it", "Ready", it != 6L) }
            downloads.bind(rows)
            downloads.resize(320, 240)
            assertEquals(anchor, downloads.anchor())
            downloads.bind(rows.drop(2))
            downloads.resize(480, 200)
            assertEquals(anchor, downloads.anchor())
            downloads.performItemClick(downloads.getChildAt(0), 3, 5)
            downloads.performItemClick(downloads.getChildAt(1), 4, 6)
            downloads.close()
            assertNull(downloads.onItemClickListener)
            assertEquals(listOf("download 5"), host.events)
        } finally { controller.pause().stop().destroy() }
    }
    @Test fun closeReleasesContentAndRetiresCommands() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        val host = FakeHost()
        val page = View(activity)
        val chrome = ControlChrome(activity, NativeUiAppearance.Default.resolveColorScheme(activity, false), host, page)
        try {
            activity.setContentView(chrome)
            controller.windowFocusChanged(true)
            chrome.bind(AddressEdge.Top, "Location", emptyList())
            val bar = chrome.getChildAt(0) as ViewGroup
            val navigation = bar.getChildAt(1) as ViewGroup
            val strip = navigation.getChildAt(0) as HorizontalScrollView
            assertEquals(View.GONE, strip.visibility)
            chrome.bind(AddressEdge.Top, "Location", listOf(ChromeAction("tabs", "Tabs")))
            chrome.resize(360, 640)
            val target = (strip.getChildAt(0) as ViewGroup).getChildAt(0) as ViewGroup
            val button = target.getChildAt(0)
            button.performClick()
            chrome.close()
            chrome.close()
            assertNull(page.parent)
            button.performClick()
            assertEquals(listOf("tabs"), host.events)
        } finally {
            chrome.close()
            controller.pause().stop().destroy()
        }
    }
}
