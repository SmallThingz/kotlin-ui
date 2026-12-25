package smallthingz.ui.inject

import android.app.Activity
import android.app.Application
import android.view.View
import android.widget.LinearLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import smallthingz.ui.components.NativeDividerLayout
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.text.view.ParagraphView
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InjectPluginInputLayoutHostTest {
    @Test fun actualSectionGroupsKeepUnheadedRowsTogetherAndStartNewGroupsAtHeadings() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        val ui = InjectAppearance(activity, InjectDesign.theme(activity, false))
        var detached = 0
        val layout = InjectPluginInputLayout(activity, ui, false, {}, { detached++ })
        val monitor = View(activity); val policies = View(activity); val hero = View(activity)
        val first = View(activity); val second = View(activity); val third = View(activity)
        layout.appendMonitor(monitor)
        layout.appendDevicePolicies(policies)
        layout.appendHero(hero)
        assertNull(layout.beginSection(null, false))
        layout.appendInput(first)
        assertNull(layout.beginSection(null, false))
        layout.appendInput(second)
        val heading = checkNotNull(layout.beginSection("Next", false))
        layout.appendInput(third)
        layout.finish()
        fun dp(n: Int) = (n * activity.resources.displayMetrics.density).roundToInt()
        try {
            assertEquals(7, layout.view.childCount)
            assertSame(monitor, layout.view.getChildAt(0))
            assertSame(policies, layout.view.getChildAt(1))
            assertSame(hero, layout.view.getChildAt(2))
            val a = layout.view.getChildAt(3) as NativeGroupLayout
            val b = layout.view.getChildAt(5) as NativeGroupLayout
            assertSame(heading, layout.view.getChildAt(4))
            assertTrue(heading.isAccessibilityHeading)
            assertEquals(listOf(first, second), (0 until a.pointerContent.childCount).map { a.pointerContent.getChildAt(it) })
            assertSame(third, b.pointerContent.getChildAt(0))
            assertFalse((first.layoutParams as NativeGroupLayout.LayoutParams).dividerTop)
            assertTrue((second.layoutParams as NativeGroupLayout.LayoutParams).dividerTop)
            assertFalse((third.layoutParams as NativeGroupLayout.LayoutParams).dividerTop)
            assertEquals(listOf(12, 8, 12, 12, 8, 12, 8).map(::dp),
                (0..6).map { (layout.view.getChildAt(it).layoutParams as LinearLayout.LayoutParams).bottomMargin })
            val error = layout.view.getChildAt(6) as ParagraphView
            assertEquals(View.GONE, error.visibility)
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, error.accessibilityLiveRegion)
            layout.bindError("Validation notice", true)
            assertEquals("Validation notice", error.getText())
            assertEquals(View.VISIBLE, error.visibility)
            layout.hideError()
            assertEquals(View.GONE, error.visibility)
            activity.setContentView(layout.view)
            activity.setContentView(View(activity))
            assertTrue(detached > 0)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun embeddedAndStandaloneUseTheirExactExistingGeometryWithoutOwningHostControls() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val ui = InjectAppearance(activity, InjectDesign.theme(activity, true))
        val inset = (14 * activity.resources.displayMetrics.density).roundToInt()
        try {
            val embedded = InjectPluginInputLayout(activity, ui, true, {}, {})
            val heading = checkNotNull(embedded.beginSection("Heading", false))
            val row = View(activity)
            embedded.appendInput(row)
            embedded.finish()
            assertEquals(3, embedded.view.childCount)
            assertEquals(inset, heading.paddingStart); assertEquals(inset, heading.paddingEnd)
            val group = embedded.view.getChildAt(1) as NativeDividerLayout
            assertSame(row, group.getChildAt(0))
            assertEquals(0, (group.layoutParams as LinearLayout.LayoutParams).bottomMargin)
            assertEquals(inset, embedded.view.getChildAt(2).paddingStart)
            val direct = InjectPluginInputLayout(activity, ui, false, {}, {})
            val standalone = View(activity)
            direct.beginSection(null, true)
            direct.appendInput(standalone)
            direct.finish()
            assertEquals(2, direct.view.childCount)
            assertSame(standalone, direct.view.getChildAt(0))
        } finally { controller.pause().stop().destroy() }
    }
}
