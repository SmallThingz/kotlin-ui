package smallthingz.ui.inject

import android.app.Activity
import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import smallthingz.ui.components.NativeJoinedApplicationRecyclerView
import smallthingz.ui.components.NativeMaterialButtonView
import smallthingz.ui.components.NativeSettingsRow
import smallthingz.ui.components.applicationGrid
import smallthingz.ui.text.view.ParagraphView

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InjectApplicationPagePresentationHostTest {
    @Test fun nativeJoinedGridKeepsFullHeaderResponsiveColumnsAndExactHostHandles() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        val ui = InjectAppearance(activity, InjectDesign.theme(activity, false))
        val calls = mutableListOf<String>()
        val header = InjectApplicationPageHeader(activity, ui, "Plugin", "Search apps", "Retry") { calls += "retry" }
        val recovery = View(activity)
        header.attachRecovery(recovery)
        header.bindSections("installed", "Installed", "System")
        header.bindFeedback("Unavailable", true, true, "Notice", "Clear", listOf("app.a", "app.b")) {
            calls += "clear"
        }
        val headAdapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = 1
            override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
                object : RecyclerView.ViewHolder(header.view) {}
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
        }
        val rowsAdapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = 12
            override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
                object : RecyclerView.ViewHolder(TextView(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(-1, 80)
                }) {}
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                (holder.itemView as TextView).text = "Synthetic $position"
            }
        }
        var attached = 0; var detached = 0; var layouts = 0
        val page = InjectApplicationPageLayout(activity, ui, headAdapter, rowsAdapter,
            onAttached = { attached++ }, onDetached = { detached++ }, onDrag = {},
            onLayout = { layouts++ })
        try {
            activity.setContentView(page.view)
            controller.windowFocusChanged(true)
            val grid = page.grid as NativeJoinedApplicationRecyclerView
            assertEquals(1, grid.headerItemCount)
            assertSame(grid, page.view.getChildAt(0))
            assertFalse(grid.isVerticalScrollBarEnabled)
            assertFalse(grid.isHorizontalScrollBarEnabled)
            assertNull(grid.itemAnimator)
            assertFalse(grid.clipToPadding)
            assertEquals(13, grid.adapter?.itemCount)
            val recipe = ui.defaults.applicationGrid
            fun layout(width: Int) {
                page.view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY))
                page.view.layout(0, 0, width, 1000)
                assertEquals(recipe.columns(activity, grid.width), page.manager.spanCount)
                assertEquals(page.manager.spanCount, page.manager.spanSizeLookup.getSpanSize(0))
                assertEquals(1, page.manager.spanSizeLookup.getSpanSize(1))
            }
            layout(320)
            assertTrue(attached > 0 && layouts > 0)
            val narrow = page.manager.spanCount
            layout(800)
            assertTrue(page.manager.spanCount >= narrow)
            layout(320)
            assertEquals(narrow, page.manager.spanCount)
            assertEquals(recipe.heightPx(activity), page.tileParams(activity).height)
            assertEquals(8, header.view.childCount)
            assertSame(header.search, header.view.getChildAt(1))
            assertSame(header.tabs, header.view.getChildAt(2))
            assertSame(recovery, header.view.getChildAt(4))
            assertTrue((header.view.getChildAt(0) as ParagraphView).isAccessibilityHeading)
            assertEquals("Unavailable", (header.view.getChildAt(3) as ParagraphView).getText())
            val clear = header.view.getChildAt(7) as NativeSettingsRow
            assertEquals("app.a\napp.b", clear.detailView.text.toString())
            fun descendants(v: View): List<View> = buildList {
                add(v)
                if (v is ViewGroup) for (i in 0 until v.childCount) addAll(descendants(v.getChildAt(i)))
            }
            val retry = descendants(header.view.getChildAt(5)).filterIsInstance<NativeMaterialButtonView>().single()
            assertTrue(retry.performClick())
            assertTrue(clear.performClick())
            assertEquals(listOf("retry", "clear"), calls)
            header.bindFeedback(null, false, false, null, "Clear", emptyList(), null)
            for (index in listOf(3, 5, 6, 7)) assertEquals(View.GONE, header.view.getChildAt(index).visibility)
            assertFalse(clear.isClickable)
            grid.adapter = null
            activity.setContentView(View(activity))
            assertTrue(detached > 0)
        } finally {
            header.close()
            controller.pause().stop().destroy()
        }
    }
}
