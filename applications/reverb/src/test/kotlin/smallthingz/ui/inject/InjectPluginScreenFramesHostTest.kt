package smallthingz.ui.inject

import android.app.Activity
import android.app.Application
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.text.view.ParagraphView

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InjectPluginScreenFramesHostTest {
    @Test fun detailStatusAndRetainedRouteSlotsAreIndependent() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val ui = InjectAppearance(activity, InjectDesign.theme(activity, false))
            val toolbar = View(activity)
            val frame = InjectPluginDetailFrame(activity, ui, toolbar)
            activity.setContentView(frame.view)
            assertSame(toolbar, frame.view.getChildAt(0))
            assertSame(frame.pageHost, frame.view.getChildAt(1))
            assertEquals(1f, (frame.pageHost.layoutParams as LinearLayout.LayoutParams).weight, 0f)
            assertSame(frame.detailViewport, frame.pageHost.getChildAt(0))
            assertSame(frame.applicationsHost, frame.pageHost.getChildAt(1))
            assertEquals(View.GONE, frame.applicationsHost.visibility)
            val body = frame.detailViewport.getChildAt(0) as LinearLayout
            val status = body.getChildAt(0) as NativeGroupLayout
            val paragraph = status.pointerContent.getChildAt(0) as ParagraphView
            assertSame(frame.detail, body.getChildAt(1))
            assertEquals(View.GONE, status.visibility)
            frame.bindStatus("Failure", true)
            assertEquals("Failure", paragraph.getText())
            assertEquals(View.VISIBLE, status.visibility)
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, paragraph.accessibilityLiveRegion)
            frame.bindStatus(null, false)
            assertEquals(View.GONE, status.visibility)
            val first = frame.createSecondary()
            val second = frame.createSecondary()
            assertNotSame(first.viewport, second.viewport)
            assertSame(first.content, first.viewport.getChildAt(0))
            assertSame(second.content, second.viewport.getChildAt(0))
            frame.pageHost.removeView(first.viewport)
            assertSame(frame.pageHost, second.viewport.parent)
            assertSame(frame.pageHost, frame.detailViewport.parent)
            val empty = frame.messageSurface("No files", empty = true)
            assertEquals("No files", (empty.pointerContent.getChildAt(0) as ParagraphView).getText())
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun homeAndCatalogHaveExactScrollSlotsAndFloatingLeaseRestoresPadding() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val ui = InjectAppearance(activity, InjectDesign.theme(activity, false))
            val root = FrameLayout(activity)
            activity.setContentView(root)
            val toolbar = View(activity)
            val home = InjectPluginHomeFrame(activity, ui, toolbar, false)
            root.addView(home.view)
            assertSame(toolbar, home.view.getChildAt(0))
            assertSame(home.scroll, home.view.getChildAt(1))
            assertNull(home.catalogStatus)
            val content = home.scroll.getChildAt(0) as LinearLayout
            assertEquals(listOf(home.notice, home.entries, home.retryHost),
                (0 until content.childCount).map(content::getChildAt))
            val bottom = content.paddingBottom
            val action = View(activity)
            val lease = home.attachFloatingAction(root, action)
            assertSame(root, action.parent)
            assertTrue(content.paddingBottom > bottom)
            lease.close()
            assertEquals(bottom, content.paddingBottom)
            root.removeAllViews()
            val catalog = InjectPluginHomeFrame(activity, ui, View(activity), true)
            val catalogStatus = checkNotNull(catalog.catalogStatus)
            val catalogContent = catalog.scroll.getChildAt(0) as LinearLayout
            assertEquals(listOf(catalog.notice, catalogStatus, catalog.entries, catalog.retryHost),
                (0 until catalogContent.childCount).map(catalogContent::getChildAt))
            assertEquals(View.GONE, catalogStatus.visibility)
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, catalogStatus.accessibilityLiveRegion)
        } finally { controller.pause().stop().destroy() }
    }
}
