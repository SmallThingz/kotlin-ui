package smallthingz.ui.inject

import android.app.Activity
import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.components.NativeSettingsRow
import smallthingz.ui.text.view.ParagraphView
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InjectPluginDetailPresentationHostTest {
    @Test fun previewAndInfoPreserveDirectRowsOrderSpacingAndHostActionOwnership() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        val ui = InjectAppearance(activity, InjectDesign.theme(activity, false))
        val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(root)
        controller.windowFocusChanged(true)
        val calls = mutableListOf<String>()
        val preview = ui.appendPluginCatalogPreview(root, android.R.drawable.sym_def_app_icon,
            "Plugin", "Description", listOf(
                InjectPluginDetailRow("Version", value = "2"),
                InjectPluginDetailRow("Author", value = "Author"),
                InjectPluginDetailRow("Source", detail = "example.invalid/plugin") { calls += "source" },
            ), "Install") { calls += "install" }
        fun descendants(v: View): List<View> = buildList {
            add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) addAll(descendants(v.getChildAt(i)))
        }
        fun margin(index: Int) = (root.getChildAt(index).layoutParams as LinearLayout.LayoutParams).bottomMargin
        fun dp(n: Int) = (n * activity.resources.displayMetrics.density).roundToInt()
        fun layout() {
            root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 360, 640)
        }
        var previewClosed = false
        try {
            assertEquals(4, root.childCount)
            assertTrue(root.getChildAt(0) is InjectPluginIdentityView)
            assertEquals("Description", (root.getChildAt(1) as ParagraphView).getText())
            assertTrue(root.getChildAt(2) is NativeGroupLayout)
            assertSame(preview.view, root.getChildAt(3))
            assertEquals(listOf(dp(16), dp(16), dp(16), 0), (0..3).map(::margin))
            val rows = descendants(root.getChildAt(2)).filterIsInstance<NativeSettingsRow>()
            assertEquals(listOf("Version", "Author", "Source"), rows.map { it.titleView.text.toString() })
            assertEquals("2", rows.first().valueView.text.toString())
            assertFalse(rows.first().isClickable)
            assertTrue(rows.last().isClickable)
            layout()
            assertTrue(rows.last().performClick())
            assertTrue(preview.view.button.performClick())
            assertEquals(listOf("source", "install"), calls)
            preview.close()
            previewClosed = true
            root.removeAllViews()
            ui.appendPluginInfo(root, "Link failed", listOf("First", "Second"), listOf(
                InjectPluginDetailRow("Current status", value = "On"),
                InjectPluginDetailRow("Files") { calls += "files" },
                InjectPluginDetailRow("Homepage", detail = "https://example.invalid") { calls += "home" },
            ))
            assertEquals(4, root.childCount)
            assertEquals(listOf("Link failed", "First", "Second"),
                (0..2).map { (root.getChildAt(it) as ParagraphView).getText() })
            assertEquals(listOf(dp(12), dp(16), dp(16), 0), (0..3).map(::margin))
            val info = descendants(root.getChildAt(3)).filterIsInstance<NativeSettingsRow>()
            assertEquals(listOf("Current status", "Files", "Homepage"), info.map { it.titleView.text.toString() })
            layout()
            assertTrue(info[1].performClick())
            assertTrue(info[2].performClick())
            assertEquals(listOf("source", "install", "files", "home"), calls)
        } finally {
            if (!previewClosed) preview.close()
            controller.pause().stop().destroy()
        }
    }
}
