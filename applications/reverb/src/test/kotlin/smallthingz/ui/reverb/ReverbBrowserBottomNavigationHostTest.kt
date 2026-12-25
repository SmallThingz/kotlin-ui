package smallthingz.ui.reverb

import android.app.Activity
import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ScrollView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReverbBrowserBottomNavigationHostTest {
    @Test fun actualMenuBodyAndOneShotRevealFollowEdgeInLtrAndRtl() {
        for (rtl in listOf(false, true)) for (bottom in listOf(false, true)) {
            val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
            val activity = controller.get()
            // Match the real Control APK's supportsRtl opt-in. The host
            // library manifest is empty, so Android otherwise resolves even
            // an explicit RTL request to LTR.
            val originalFlags = activity.applicationInfo.flags
            activity.applicationInfo.flags = originalFlags or ApplicationInfo.FLAG_SUPPORTS_RTL
            val expectedDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            val host = FrameLayout(activity).apply {
                layoutDirection = expectedDirection
            }
            activity.setContentView(host)
            controller.windowFocusChanged(true)
            val labels = listOf("Back", "Forward", "Refresh", "Close")
            val body = ReverbBrowserChromeMenuBody(activity, ReverbDesign.theme(activity, false),
                ReverbBrowserChromeMenuContent("Menu",
                    navigation = labels.mapIndexed { i, label -> ReverbBrowserChromeAction(
                        "nav-$i", label, ReverbBrowserChromeIcon.Shared(ReverbIcon.Back)) },
                    rows = List(40) { i -> ReverbBrowserChromeRow("row-$i", "Setting $i") },
                    navigationAtBottom = bottom), {})
            val scroll = ScrollView(activity)
            host.addView(scroll, FrameLayout.LayoutParams(-1, -1))
            scroll.addView(body, ViewGroup.LayoutParams(-1, -2))
            try {
                fun layout() {
                    host.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY))
                    host.layout(0, 0, 320, 220)
                }
                if (bottom) revealInitialBottomNavigation(scroll, body) { true }
                layout()
                shadowOf(Looper.getMainLooper()).idle()
                val strip = body.getChildAt(if (bottom) body.childCount - 1 else 0) as ViewGroup
                assertEquals(expectedDirection, host.layoutDirection)
                assertEquals(expectedDirection, body.layoutDirection)
                assertEquals(expectedDirection, strip.layoutDirection)
                val actions = (0 until strip.childCount).map(strip::getChildAt)
                    .filterIsInstance<ReverbBrowserChromeActionView>()
                assertEquals(4, actions.size)
                assertEquals(41, body.childCount)
                assertEquals(if (rtl) actions.reversed() else actions, actions.sortedBy { it.left })
                assertTrue(actions.all { it.width > 0 && it.height > 0 && it.left >= 0 && it.right <= strip.width })
                assertTrue(body.height > scroll.height)
                assertEquals(if (bottom) body.height - scroll.height else 0, scroll.scrollY)
                assertTrue(strip.top >= scroll.scrollY && strip.bottom <= scroll.scrollY + scroll.height)
                if (bottom) {
                    // A manual scroll and subsequent layout must not re-run the initial reveal.
                    scroll.scrollTo(0, 0)
                    layout()
                    shadowOf(Looper.getMainLooper()).idle()
                    assertEquals(0, scroll.scrollY)
                    // A retired popup cannot acquire an initial reveal.
                    revealInitialBottomNavigation(scroll, body) { false }
                    shadowOf(Looper.getMainLooper()).idle()
                    assertEquals(0, scroll.scrollY)
                }
            } finally {
                body.close()
                host.removeAllViews()
                controller.pause().stop().destroy()
                activity.applicationInfo.flags = originalFlags
            }
        }
    }
}
