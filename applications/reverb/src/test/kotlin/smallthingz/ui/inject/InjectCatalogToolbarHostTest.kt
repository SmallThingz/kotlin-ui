package smallthingz.ui.inject

import android.app.Activity
import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import smallthingz.ui.components.NativeThemedToolbarAction
import smallthingz.ui.text.view.ParagraphView

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InjectCatalogToolbarHostTest {
    @Test fun responsiveTitleKeepsThreeActionOwnersAndCallbacksAcrossWidthAndRtl() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        try {
            val ui = InjectAppearance(activity, InjectDesign.theme(activity, false))
            val root = FrameLayout(activity)
            activity.setContentView(root)
            controller.windowFocusChanged(true)
            val called = mutableListOf<String>()
            val title = "Available plugins in the catalog"
            val view = injectCatalogToolbar(activity, ui, root, title, "Back", "Install ZIP", "Manage",
                { called += "back" }, { called += "install" }, { called += "manage" }) as LinearLayout
            root.addView(view)
            fun descendants(v: View): List<View> = buildList {
                add(v)
                if (v is ViewGroup) for (i in 0 until v.childCount) addAll(descendants(v.getChildAt(i)))
            }
            val inline = descendants(view.getChildAt(0)).filterIsInstance<ParagraphView>().single { it.getText() == title }
            val compact = view.getChildAt(1) as ParagraphView
            val actions = descendants(view).filterIsInstance<NativeThemedToolbarAction>()
            assertEquals(3, actions.size)
            fun layout(width: Int) {
                root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, width, 200)
            }
            for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                root.layoutDirection = direction
                layout(800)
                assertEquals(View.VISIBLE, inline.visibility)
                assertEquals(View.GONE, compact.visibility)
                layout(230)
                assertEquals(View.INVISIBLE, inline.visibility)
                assertEquals(View.VISIBLE, compact.visibility)
                assertEquals(title, compact.getText())
                assertTrue(compact.isAccessibilityHeading)
                assertEquals(actions, descendants(view).filterIsInstance<NativeThemedToolbarAction>())
                layout(800)
                assertEquals(View.VISIBLE, inline.visibility)
                assertEquals(View.GONE, compact.visibility)
                // Repeat cached widths and an adjacent width. Actual layout
                // must restore the original title owner, not merely its visibility.
                for ((width, isCompact) in listOf(230 to true, 801 to false, 230 to true, 800 to false)) {
                    layout(width)
                    assertEquals(if (isCompact) View.INVISIBLE else View.VISIBLE, inline.visibility)
                    assertEquals(if (isCompact) View.VISIBLE else View.GONE, compact.visibility)
                    assertEquals(isCompact, inline.measuredWidth < inline.maxIntrinsicTextWidth())
                    assertEquals(actions, descendants(view).filterIsInstance<NativeThemedToolbarAction>())
                }
            }
            assertTrue(called.isEmpty())
            actions.forEach { assertTrue(it.accessibilityAction.performClick()) }
            assertEquals(listOf("back", "install", "manage").sorted(), called.sorted())
        } finally { controller.pause().stop().destroy() }
    }
}
