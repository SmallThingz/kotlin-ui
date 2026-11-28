package smallthingz.ui.zfm

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import smallthingz.ui.components.NativeMaterialButtonStyle
import smallthingz.ui.components.NativeTextField
import smallthingz.ui.icons.MaterialRoundedIcon
import smallthingz.ui.icons.MaterialRoundedIconDrawable

/** Native shared control only: no app, file admission, real IME or physical-keyboard credit. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w393dp-h873dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ZfmSearchInputHostTest {
    private class Scene(private val context: Context, val theme: ZfmTheme, rtl: Boolean, predecessor: Boolean = false) {
        var clears = 0
        var closes = 0
        val editor = theme.appearance.compactField.createField(context, theme.colors).apply {
            setSingleLine(true)
            hint = "Search images"
            contentDescription = "Search images"
        }
        private fun icon(label: String, glyph: MaterialRoundedIcon, action: () -> Unit) = theme.button(
            context, "", recipe = theme.buttons.text.copy(surface = NativeMaterialButtonStyle(
                horizontalPaddingDp = 0, verticalPaddingDp = 0, minimumWidthDp = 48,
                minimumHeightDp = 48, iconSizeDp = 24, showLabel = false, radiusDp = 24f,
            )), foreground = theme.ink, onClick = action,
        ).apply {
            contentDescription = label
            setLeadingIcon(MaterialRoundedIconDrawable(glyph, theme.density.density, theme.ink))
        }
        val close = icon("Close search", MaterialRoundedIcon.ArrowBack) { closes++ }
        val clear = icon("Clear search", MaterialRoundedIcon.Close) {
            clears++
            editor.text?.clear()
        }
        // Optional render control is the exact pinned predecessor source compiled by the
        // host runner in a separate test-only package. Only its public constructor is used.
        // Ordinary test runs have no dependency on that generated source.
        val input: View = if (predecessor) {
            val name = requireNotNull(System.getProperty("zfm.search.predecessorClass"))
            Class.forName(name).getConstructor(Context::class.java, ZfmTheme::class.java,
                NativeTextField::class.java, View::class.java, List::class.java)
                .newInstance(context, theme, editor, close, listOf(clear)) as View
        } else ZfmSearchInput(context, theme, editor, close, listOf(clear))

        init { input.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR }
        fun dispose() { close.close(); clear.close() }
    }

    private fun context(scale: Float) = RuntimeEnvironment.getApplication().let { app ->
        app.createConfigurationContext(Configuration(app.resources.configuration).apply { fontScale = scale })
    }
    private fun place(view: View, width: Int, mode: Int = View.MeasureSpec.EXACTLY) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, mode),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }
    private fun bounds(root: ViewGroup, child: View) = Rect().also {
        child.getDrawingRect(it) // Include the editor's own scroll before mapping its painted hull.
        root.offsetDescendantRectToMyCoords(child, it)
    }

    @Test fun continuousFieldContainsClearAndPreservesGeometryAcrossQueryFontWidthAndDirection() {
        for (scale in listOf(1f, 2f)) for (rtl in listOf(false, true)) {
            val context = context(scale)
            val theme = ZfmTheme.resolve(context, dark = !rtl)
            val scene = Scene(context, theme, rtl)
            try {
                for (width in listOf(80, 320, 393, 600)) {
                    val root = scene.input as ViewGroup
                    var original: List<Rect>? = null
                    var padding = 0
                    for ((stage, query) in listOf("empty" to "", "typed" to "zfmqa", "cleared" to "")) {
                        scene.editor.text?.replace(0, scene.editor.length(), query)
                        scene.clear.visibility = if (query.isEmpty()) View.INVISIBLE else View.VISIBLE
                        place(root, width)
                        val editor = bounds(root, scene.editor)
                        val clear = bounds(root, scene.clear)
                        val close = bounds(root, scene.close)
                        assertEquals("Clear retains the common transparent action recipe", 0,
                            android.graphics.Color.alpha(scene.clear.sampledContainerColor))
                        assertTrue("Clear belongs inside the complete field: font=$scale rtl=$rtl width=$width " +
                            "stage=$stage editor=$editor clear=$clear scrollX=${scene.editor.scrollX}", editor.contains(clear))
                        assertEquals(48, clear.width()); assertEquals(48, clear.height())
                        assertFalse("Close remains a separate target", Rect.intersects(close, editor))
                        if (rtl) {
                            assertEquals(editor.left, clear.left)
                            assertTrue(clear.right <= editor.left + scene.editor.paddingLeft)
                        } else {
                            assertEquals(editor.right, clear.right)
                            assertTrue(clear.left >= editor.right - scene.editor.paddingRight)
                        }
                        val geometry = listOf(editor, clear, close)
                        if (original == null) {
                            original = geometry
                            padding = scene.editor.paddingEnd
                        } else {
                            assertEquals("First character/Clear cannot relocate controls", original, geometry)
                            assertEquals(padding, scene.editor.paddingEnd)
                        }
                        if (width >= 320) {
                            val trailing = if (rtl) editor.left else root.width - editor.right
                            assertEquals("Field reaches its normal outer inset", root.paddingEnd, trailing)
                        }
                        if (width != 600) render(scene.input,
                            "after-font${scale.toInt()}-${if (rtl) "rtl-light" else "ltr-dark"}-${width}-$stage", theme)
                    }
                    scene.clear.visibility = View.GONE
                    place(root, width)
                    assertEquals(original!![0], bounds(root, scene.editor))
                }
                // The narrow content scrolls as a whole; no target is shrunk to fit.
                place(scene.input, 80, View.MeasureSpec.AT_MOST)
                val scroll = (scene.input as ViewGroup).getChildAt(0) as android.widget.HorizontalScrollView
                assertEquals(80, scene.input.width)
                assertTrue(scroll.getChildAt(0).width > scroll.width)
                scroll.scrollTo(scroll.getChildAt(0).width, 0)
                assertTrue(scroll.scrollX > 0)
                renderPredecessorIfRequested(scene, context, theme, rtl, scale)
            } finally { scene.dispose() }
        }
    }

    private fun renderPredecessorIfRequested(after: Scene, context: Context, theme: ZfmTheme, rtl: Boolean, scale: Float) {
        if (System.getProperty("zfm.search.renderDir") == null) return
        val before = Scene(context, theme, rtl, predecessor = true)
        try {
            for (width in listOf(80, 320, 393)) for ((stage, query) in
                listOf("empty" to "", "typed" to "zfmqa", "cleared" to "")) {
                before.editor.text?.replace(0, before.editor.length(), query)
                before.clear.visibility = if (query.isEmpty()) View.INVISIBLE else View.VISIBLE
                place(before.input, width)
                after.editor.text?.replace(0, after.editor.length(), query)
                after.clear.visibility = before.clear.visibility
                place(after.input, width)
                assertEquals("Integrating Clear must not add a row", before.input.height, after.input.height)
                assertEquals("The field gains exactly the former exterior Clear slot",
                    before.editor.width + 48, after.editor.width)
                render(before.input, "before-font${scale.toInt()}-${if (rtl) "rtl-light" else "ltr-dark"}-${width}-$stage", theme)
            }
        } finally { before.dispose() }
    }

    @Test fun themeAndWidthChangesKeepEditableCompositionSelectionAndFocusedEditor() = attached(scale = 2f) { scene, root ->
        scene.editor.text?.replace(0, scene.editor.length(), "retained search")
        val text = requireNotNull(scene.editor.text)
        // Initial editor focus is fixture setup, not a claim about opener/Tab behavior.
        assertTrue(scene.editor.requestFocusFromTouch())
        scene.editor.setSelection(2, 5)
        assertSame(scene.editor, root.findFocus())
        val connection = checkNotNull(scene.editor.onCreateInputConnection(EditorInfo()))
        assertTrue(connection.setComposingRegion(1, 4))
        assertEquals("Verify the real framework marker before any rebind", 1,
            BaseInputConnection.getComposingSpanStart(text))
        assertEquals(4, BaseInputConnection.getComposingSpanEnd(text))
        assertEquals(2, scene.editor.selectionStart); assertEquals(5, scene.editor.selectionEnd)
        val parent = scene.editor.parent
        val token = scene.editor.windowToken
        try {
            for (width in listOf(393, 320, 600)) for (dark in listOf(false, true)) {
                (scene.input as ZfmSearchInput).bindTheme(ZfmTheme.resolve(scene.editor.context, dark))
                place(root, width)
                assertSame(parent, scene.editor.parent)
                assertSame(text, scene.editor.text)
                assertSame(token, scene.editor.windowToken)
                assertSame(scene.editor, root.findFocus())
                assertEquals(2, scene.editor.selectionStart); assertEquals(5, scene.editor.selectionEnd)
                assertEquals(1, BaseInputConnection.getComposingSpanStart(text))
                assertEquals(4, BaseInputConnection.getComposingSpanEnd(text))
            }
        } finally { connection.closeConnection() }
    }

    @Test fun frameworkForwardSearchFindsVisibleClearSkipsHiddenClearAndTouchKeepsCallbacks() {
        val predecessors = if (System.getProperty("zfm.search.predecessorClass") != null) listOf(true, false) else listOf(false)
        val expectedCallbacks = ArrayList<String>()
        val observedCallbacks = ArrayList<String>()
        for (predecessor in predecessors) for (scale in listOf(1f, 2f)) for (rtl in listOf(false, true))
          attached(rtl, scale, predecessor) { scene, root ->
            val next = scene.theme.button(root.context, "Next") {}.apply { contentDescription = "Next" }
            root.addView(next, LinearLayout.LayoutParams(-1, -2))
            try {
                scene.editor.text?.replace(0, scene.editor.length(), "zfmqa")
                scene.clear.visibility = View.VISIBLE
                place(root, 393)
                assertTrue(scene.editor.requestFocusFromTouch())
                // ViewRoot's normal forward traversal uses this public search. No direct Clear
                // requestFocus substitutes for discovering the candidate. This is not Tab injection.
                assertSame(scene.clear, scene.editor.focusSearch(View.FOCUS_FORWARD))
                for (visibility in listOf(View.INVISIBLE, View.GONE)) {
                    scene.clear.visibility = visibility
                    place(root, 393)
                    assertSame("Hidden Clear must be skipped", next, scene.editor.focusSearch(View.FOCUS_FORWARD))
                }
                scene.clear.visibility = View.VISIBLE
                place(root, 393)
                val node = checkNotNull(scene.clear.createAccessibilityNodeInfo())
                try {
                    assertTrue(node.isClickable && node.isEnabled && node.isVisibleToUser)
                    assertEquals("Clear search", node.contentDescription)
                    assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
                } finally { node.recycle() }
                val cohort = "predecessor=$predecessor font=$scale rtl=$rtl"
                println("SEARCH_TOUCH_BEFORE $cohort clear=${bounds(root, scene.clear)} " +
                    "editor=${bounds(root, scene.editor)} scrollX=${scene.editor.scrollX}")
                val clearEvents = tap(root, scene.clear)
                val afterClear = "clears=${scene.clears} closes=${scene.closes} query=${scene.editor.text}"
                val closeEvents = tap(root, scene.close)
                observedCallbacks.add("$cohort $afterClear finalClears=${scene.clears} finalCloses=${scene.closes} " +
                    "clearEvents=$clearEvents closeEvents=$closeEvents")
                expectedCallbacks.add("$cohort clears=1 closes=0 query= finalClears=1 finalCloses=1 " +
                    "clearEvents=[true, true] closeEvents=[true, true]")
                println("SEARCH_TOUCH_RESULT ${observedCallbacks.last()}")
            } finally { next.close() }
        }
        assertEquals("Same genuine finger path must activate each retained callback exactly once",
            expectedCallbacks, observedCallbacks)
    }

    private fun attached(rtl: Boolean = false, scale: Float = 1f, predecessor: Boolean = false,
                         check: (Scene, LinearLayout) -> Unit) {
        val originalScale = RuntimeEnvironment.getApplication().resources.configuration.fontScale
        RuntimeEnvironment.setFontScale(scale)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java)
        val activity = controller.get()
        controller.create().start().resume()
        val theme = ZfmTheme.resolve(activity, dark = true)
        val scene = Scene(activity, theme, rtl, predecessor)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            addView(scene.input, LinearLayout.LayoutParams(-1, -2))
        }
        activity.setContentView(root)
        try {
            controller.visible().windowFocusChanged(true)
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
            place(root, 393)
            assertTrue(scene.editor.isAttachedToWindow && scene.editor.hasWindowFocus())
            check(scene, root)
        } finally {
            scene.dispose()
            controller.pause().stop().destroy()
            RuntimeEnvironment.setFontScale(originalScale)
        }
    }

    private fun tap(root: ViewGroup, target: View): List<Boolean> {
        assertTrue(target.isAttachedToWindow && target.isShown && target.isEnabled)
        val visible = Rect()
        assertTrue(target.getGlobalVisibleRect(visible))
        assertTrue(visible.width() >= 48 && visible.height() >= 48)
        val point = IntArray(2).also(target::getLocationOnScreen)
        val activity = root.context as ComponentActivity
        val decor = activity.window.decorView
        val offset = IntArray(2).also(decor::getLocationOnScreen)
        val down = android.os.SystemClock.uptimeMillis()
        val results = ArrayList<Boolean>()
        for ((index, action) in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).withIndex()) {
            val pointer = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
            val coords = MotionEvent.PointerCoords().apply {
                x = point[0] + target.width / 2f - offset[0]
                y = point[1] + target.height / 2f - offset[1]
                pressure = 1f; size = 1f
            }
            val event = MotionEvent.obtain(down, down + index * 16L, action, 1, arrayOf(pointer), arrayOf(coords),
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            try {
                val handled = activity.dispatchTouchEvent(event)
                results.add(handled)
                println("SEARCH_TOUCH_EVENT label=${target.contentDescription} action=$action handled=$handled " +
                    "x=${coords.x} y=${coords.y} visible=$visible focused=${root.findFocus()?.contentDescription}")
            } finally { event.recycle() }
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        }
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
        return results
    }

    private fun render(view: View, name: String, theme: ZfmTheme) {
        val directory = System.getProperty("zfm.search.renderDir") ?: return
        val output = Files.createDirectories(Paths.get(directory)).resolve("$name.png")
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(image)
            canvas.drawColor(theme.surface)
            view.draw(canvas)
            Files.newOutputStream(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { image.recycle() }
    }
}
