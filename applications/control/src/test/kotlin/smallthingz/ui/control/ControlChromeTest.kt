package smallthingz.ui.control

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.HorizontalScrollView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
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
            val strip = bar.getChildAt(1) as HorizontalScrollView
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
            assertSame(strip, bar.getChildAt(0))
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
            val strip = bar.getChildAt(1) as HorizontalScrollView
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
