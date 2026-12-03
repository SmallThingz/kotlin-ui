package smallthingz.ui.reverb

import android.app.Activity
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.graphics.Rect
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.descendants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import smallthingz.ui.components.NativeMergedActionLayout

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "ar-rEG-ldrtl-w320dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReverbCompactProductHeaderTest {
    private class Fixture(activity: Activity) {
        // Exercise the same RTL-capable window contract as the consuming application.
        private val context = object : ContextWrapper(activity) {
            private val info = ApplicationInfo(activity.applicationInfo).apply {
                flags = flags or ApplicationInfo.FLAG_SUPPORTS_RTL
            }
            override fun getApplicationInfo(): ApplicationInfo = info
        }
        private val theme = ReverbDesign.theme(context, dark = true)
        private val widgets = ReverbApplicationWidgets(context, theme)
        val events = mutableListOf<String>()
        private fun icon(label: String, glyph: ReverbIcon) = widgets.icon(
            ReverbIconDrawable(glyph, theme.density.density, theme.palette.muted), label,
        ) { events.add(label) }

        val apps = icon("Apps", ReverbIcon.Browser)
        val browser = icon("Browser", ReverbIcon.Browser)
        val integrations = icon("Integrations", ReverbIcon.Settings)
        val settings = icon("Settings", ReverbIcon.Settings)
        val navigation = NativeMergedActionLayout(context, listOf(browser, apps), theme.palette)
        private val group = NativeMergedActionLayout(context, listOf(integrations, settings), theme.palette)
        private val bar = ReverbTopBar(context, theme).apply {
            val launcher = ReverbProductIdentity.Launcher(android.R.drawable.sym_def_app_icon, circularOutline = true)
            bind(theme, center = ReverbTopBarCenterContent.Product(launcher, "About") { events.add("About") })
        }
        val badge = bar.descendants.filterIsInstance<ReverbToolbarContentActionView>().single()
        private val header = theme.compactProductHeader(bar, navigation, group)
        private val host = FrameLayout(context).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            addView(header)
        }
        init {
            activity.setContentView(host)
        }

        fun layout(width: Int, expectedRowsBelowBar: Int, direction: Int = View.LAYOUT_DIRECTION_RTL) {
            host.layoutDirection = direction
            host.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
            host.layout(0, 0, width, host.measuredHeight)
            assertEquals(direction, header.layoutDirection)
            assertEquals(width, header.width)
            assertEquals(bar.height + 48 * expectedRowsBelowBar, header.height)
            val targets = listOf(apps, browser, badge, integrations, settings)
                .filter { it.visibility == View.VISIBLE }.map(::bounds)
            val viewport = Rect(0, 0, width, header.height)
            for ((index, box) in targets.withIndex()) {
                assertEquals(48, box.width())
                assertEquals(48, box.height())
                assertTrue("width=$width clips $box", viewport.contains(box))
                for (other in targets.drop(index + 1)) assertFalse(Rect.intersects(box, other))
            }
            assertTrue(kotlin.math.abs(bounds(badge).exactCenterX() - width / 2f) <= 0.5f)
        }

        fun bounds(view: View) = Rect(0, 0, view.width, view.height).also {
            host.offsetDescendantRectToMyCoords(view, it)
        }
        fun horizontalPairs() {
            assertEquals(bounds(apps).right, bounds(browser).left)
            assertEquals(bounds(browser).top, bounds(apps).top)
            assertEquals(bounds(settings).right, bounds(integrations).left)
            assertEquals(bounds(settings).top, bounds(integrations).top)
        }
    }

    private fun withHeader(block: Fixture.() -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        try {
            val fixture = Fixture(controller.get())
            controller.windowFocusChanged(true)
            fixture.block()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun rtlHeaderReflowsAtExactInlineAndSharedRowBoundaries() = withHeader {
        for (width in listOf(320, 268)) {
            layout(width, 0)
            horizontalPairs()
            assertTrue(bounds(settings).right <= bounds(badge).left)
            assertTrue(bounds(browser).left >= bounds(badge).right)
        }
        for (width in listOf(267, 220)) {
            layout(width, 1)
            horizontalPairs()
            assertEquals(bounds(browser).top, bounds(settings).top)
            assertTrue(bounds(settings).top >= bounds(badge).bottom)
        }
        layout(219, 2)
        horizontalPairs()
        assertEquals(bounds(apps).bottom, bounds(integrations).top)
        val browserStart = bounds(browser).right
        apps.visibility = View.GONE
        layout(219, 1)
        assertEquals(48, navigation.width)
        assertEquals(bounds(browser), bounds(navigation.actionSurface))
        assertEquals(browserStart, bounds(browser).right)
        assertTrue(bounds(browser).bottom <= bounds(settings).top)
        assertTrue(bounds(browser).left >= bounds(badge).right)
        apps.visibility = View.VISIBLE
        layout(320, 0)
        assertEquals(96, navigation.width)
        for (action in listOf(browser, apps, integrations, settings)) action.performClick()
        assertEquals(listOf("Browser", "Apps", "Integrations", "Settings"), events)
    }

    @Test fun browserIsLeftOfAppsInTheSameLeadingSurfaceInLtr() = withHeader {
        layout(320, 0, View.LAYOUT_DIRECTION_LTR)
        assertTrue(browser.parent === navigation.actionSurface.pointerContent)
        assertTrue(apps.parent === navigation.actionSurface.pointerContent)
        assertEquals(bounds(browser).right, bounds(apps).left)
        assertTrue(bounds(apps).right <= bounds(badge).left)
        assertEquals(bounds(integrations).right, bounds(settings).left)
        val browserBefore = bounds(browser)
        apps.visibility = View.GONE
        layout(320, 0, View.LAYOUT_DIRECTION_LTR)
        assertEquals(browserBefore, bounds(browser))
        assertEquals(browserBefore, bounds(navigation.actionSurface))
    }

    @Test fun narrowWindowKeepsFullTargetsAndStacksEachPairOnlyBelowItsWidth() = withHeader {
        layout(100, 2)
        horizontalPairs()
        assertEquals(2, bounds(apps).left)
        assertEquals(98, bounds(browser).right)
        assertEquals(2, bounds(settings).left)
        assertEquals(98, bounds(integrations).right)

        layout(96, 2)
        horizontalPairs()
        for (width in listOf(95, 48)) {
            layout(width, 4)
            assertEquals(bounds(browser).bottom, bounds(apps).top)
            assertEquals(bounds(apps).bottom, bounds(integrations).top)
            assertEquals(bounds(integrations).bottom, bounds(settings).top)
        }
        layout(220, 1)
        horizontalPairs()
    }
}
