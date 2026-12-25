package smallthingz.ui.zfm

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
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
    private class Scene(private val context: Context, val theme: ZfmTheme, rtl: Boolean,
                        predecessor: Boolean = false, suppliedIds: Boolean = false) {
        var clears = 0
        var closes = 0
        val deliveredPointerEvents = ArrayList<String>()
        val editor = theme.appearance.compactField.createField(context, theme.colors).apply {
            setSingleLine(true)
            hint = "Search images"
            contentDescription = "Search images"
            if (suppliedIds) id = 0x00ef0001
        }
        private fun icon(label: String, glyph: MaterialRoundedIcon, action: () -> Unit) = theme.button(
            context, "", recipe = theme.buttons.text.copy(surface = NativeMaterialButtonStyle(
                horizontalPaddingDp = 0, verticalPaddingDp = 0, minimumWidthDp = 48,
                minimumHeightDp = 48, iconSizeDp = 24, showLabel = false, radiusDp = 24f,
            )), foreground = theme.ink, onClick = action,
        ).apply {
            contentDescription = label
            // Observe actual delivery without consuming input or replacing the click callback.
            setOnTouchListener { _, event ->
                deliveredPointerEvents.add("$label:${event.actionMasked}:${event.getToolType(0)}")
                false
            }
            setLeadingIcon(MaterialRoundedIconDrawable(glyph, theme.density.density, theme.ink))
        }
        val close = icon("Close search", MaterialRoundedIcon.ArrowBack) { closes++ }.apply {
            if (suppliedIds) id = 0x00ef0002
        }
        val clear = icon("Clear search", MaterialRoundedIcon.Close) {
            clears++
            editor.text?.clear()
        }.apply { if (suppliedIds) id = 0x00ef0003 }
        init {
            // Candidate-only caller configuration: the original internal link must not
            // resurrect disabled Clear. The exact predecessor control remains unmodified.
            if (suppliedIds && !predecessor) editor.nextFocusForwardId = clear.id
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

    /** Traverse the actual decor; never relocate attached content underneath window chrome. */
    private fun place(root: ViewGroup, width: Int) {
        val activity = root.context as ComponentActivity
        activity.window.setLayout(width, 873)
        val decor = activity.window.decorView
        decor.requestLayout()
        decor.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(873, View.MeasureSpec.EXACTLY))
        decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        assertSame(content, root.parent)
        assertEquals("Content owns the root origin", content.paddingTop, root.top)
        assertEquals("Content owns the root width", width - content.paddingLeft - content.paddingRight, root.width)
    }

    private fun assertDirection(scene: Scene, rtl: Boolean) {
        val expected = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        for (view in listOf(scene.input, scene.editor, scene.close, scene.clear)) {
            var current: View? = view
            while (current != null) {
                assertEquals("Resolved direction for ${current.javaClass.simpleName}", expected, current.layoutDirection)
                if (current === scene.input) break
                current = current.parent as? View
            }
        }
    }
    /** Painted view hull in the actual attached window, independent of EditText.scrollX. */
    private fun bounds(root: ViewGroup, child: View): Rect {
        check(root.isAttachedToWindow && child.isAttachedToWindow && root.rootView === child.rootView)
        val location = IntArray(2).also(child::getLocationInWindow)
        return Rect(location[0], location[1], location[0] + child.width, location[1] + child.height)
    }

    @Test fun continuousFieldContainsClearAndPreservesGeometryAcrossQueryFontWidthAndDirection() {
        val failures = ArrayList<String>()
        for (width in listOf(320, 600, 393, 80)) for (scale in listOf(1f, 2f)) for (rtl in listOf(false, true))
          attached(rtl, scale, dark = !rtl, width = width) { scene, windowRoot ->
            val before = if (System.getProperty("zfm.search.renderDir") != null)
                Scene(scene.editor.context, scene.theme, rtl, predecessor = true) else null
            before?.let { windowRoot.addView(it.input, LinearLayout.LayoutParams(-1, -2)) }
            try {
                // Ordinary phone and wide layouts come first. Capture BOTH implementations
                // before validation, so a boundary failure cannot suppress their originals.
                val input = scene.input as ViewGroup
                var original: List<Rect>? = null
                var padding = 0
                for ((stage, query) in listOf("empty" to "", "typed" to "zfmqa", "cleared" to "")) {
                    for (current in listOfNotNull(scene, before)) {
                        current.editor.text?.replace(0, current.editor.length(), query)
                        current.clear.visibility = if (query.isEmpty()) View.INVISIBLE else View.VISIBLE
                    }
                    place(windowRoot, width)
                    assertDirection(scene, rtl)
                    before?.let { assertDirection(it, rtl) }
                    val tag = "font${scale.toInt()}-${if (rtl) "rtl-light" else "ltr-dark"}-${width}-$stage"
                    if (width != 600) {
                        render(scene.input, "after-$tag", scene.theme)
                        before?.let { render(it.input, "before-$tag", scene.theme) }
                    }
                    val editor = bounds(windowRoot, scene.editor)
                    val clear = bounds(windowRoot, scene.clear)
                    val close = bounds(windowRoot, scene.close)
                    val geometry = listOf(editor, clear, close)
                    if (original == null) { original = geometry; padding = scene.editor.paddingEnd }
                    val context = "$tag editor=$editor clear=$clear close=$close scrollX=${scene.editor.scrollX}"
                    try {
                        assertEquals("Clear retains its transparent recipe: $context", 0,
                            android.graphics.Color.alpha(scene.clear.sampledContainerColor))
                        assertTrue("Clear belongs inside the complete field: $context", editor.contains(clear))
                        assertEquals(48, clear.width()); assertEquals(48, clear.height())
                        assertFalse("Close remains separate: $context", Rect.intersects(close, editor))
                        if (rtl) {
                            assertEquals(editor.left, clear.left)
                            assertTrue(clear.right <= editor.left + scene.editor.paddingLeft)
                        } else {
                            assertEquals(editor.right, clear.right)
                            assertTrue(clear.left >= editor.right - scene.editor.paddingRight)
                        }
                        assertEquals("Typing/Clear cannot relocate controls: $context", original, geometry)
                        assertEquals(padding, scene.editor.paddingEnd)
                        if (width >= 320) {
                            val row = bounds(windowRoot, input)
                            val trailing = if (rtl) editor.left - row.left else row.right - editor.right
                            assertEquals("Field reaches the outer inset: $context", input.paddingEnd, trailing)
                        }
                        before?.let {
                            assertEquals("No extra row: $context", it.input.height, input.height)
                            assertEquals("Former Clear slot joins the field: $context",
                                it.editor.width + 48, scene.editor.width)
                        }
                    } catch (failure: AssertionError) {
                        // Keep every local geometry failure; the method still fails below.
                        // There is no device input or continuation through an access guard.
                        failures.add("$context :: ${failure.message}")
                    }
                }
                scene.clear.visibility = View.GONE
                place(windowRoot, width)
                val editor = bounds(windowRoot, scene.editor)
                if (original!![0] != editor)
                    failures.add("font=$scale rtl=$rtl width=$width GONE moved editor: ${original[0]} -> $editor")
                if (width == 80) {
                    val scroll = (scene.input as ViewGroup).getChildAt(0) as android.widget.HorizontalScrollView
                    assertEquals(80, scene.input.width)
                    assertTrue(scroll.getChildAt(0).width > scroll.width)
                    scroll.scrollTo(scroll.getChildAt(0).width, 0)
                    assertTrue(scroll.scrollX > 0)
                }
            } finally { before?.dispose() }
        }
        assertTrue("All measured geometry cases must pass:\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test fun themeAndWidthChangesKeepEditableCompositionSelectionAndFocusedEditor() = attached(scale = 2f, width = 600) { scene, root ->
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
        val expectedCallbacks = ArrayList<String>()
        val observedCallbacks = ArrayList<String>()
        for (scale in listOf(1f, 2f)) for (rtl in listOf(false, true)) attached(rtl, scale,
            suppliedIds = scale == 2f) { candidate, root ->
            val predecessor = if (System.getProperty("zfm.search.predecessorClass") != null)
                Scene(candidate.editor.context, candidate.theme, rtl, predecessor = true, suppliedIds = scale == 2f) else null
            val scenes = listOfNotNull(predecessor?.let { true to it }, false to candidate)
            val nextActions = ArrayList<smallthingz.ui.components.NativeMaterialButtonView>()
            val windowToken = candidate.input.windowToken
            var slotBounds: List<Rect>? = null
            try {
                for ((before, scene) in scenes) {
                    // Each implementation alone occupies the same real decor content slot.
                    // Stacking the predecessor above the candidate confounds pointer delivery.
                    root.removeAllViews()
                    root.addView(scene.input, LinearLayout.LayoutParams(-1, -2))
                    val next = scene.theme.button(root.context, "Next") {}.apply { contentDescription = "Next" }
                    nextActions.add(next)
                    root.addView(next, LinearLayout.LayoutParams(-1, -2))
                    scene.editor.text?.replace(0, scene.editor.length(), "zfmqa")
                    scene.clear.visibility = View.VISIBLE
                    place(root, 393)
                    assertSame(windowToken, scene.input.windowToken)
                    assertDirection(scene, rtl)
                    val ids = listOf(scene.editor.id, scene.close.id, scene.clear.id)
                    if (scale == 2f) assertEquals(listOf(0x00ef0001, 0x00ef0002, 0x00ef0003), ids)
                    if (!before) {
                        assertTrue(ids.none { it == View.NO_ID })
                        assertEquals("Each logical target needs its own framework ID", 3, ids.toSet().size)
                    }
                    assertTrue(scene.editor.requestFocusFromTouch())
                    val cohort = "predecessor=$before font=$scale rtl=$rtl"
                    // Normal framework forward search, not a direct Clear focus assignment.
                    val forward = scene.editor.focusSearch(View.FOCUS_FORWARD)
                    println("SEARCH_FOCUS $cohort ids=$ids direction=${scene.editor.layoutDirection} " +
                        "forward=${forward?.contentDescription} clear=${bounds(root, scene.clear)}")
                    assertSame(scene.clear, forward)
                    assertSame("Backward traversal returns to the editor", scene.editor,
                        scene.clear.focusSearch(View.FOCUS_BACKWARD))
                    scene.clear.isEnabled = false
                    assertTrue("Exercise disabled-but-still-focusable native action", scene.clear.isFocusable)
                    assertSame("Disabled Clear must be skipped", next, scene.editor.focusSearch(View.FOCUS_FORWARD))
                    if (!before) {
                        assertEquals("Disabled source cannot be an inverse predecessor", View.NO_ID,
                            scene.clear.nextFocusForwardId)
                        assertNotEquals("Original internal link cannot restore disabled Clear", scene.clear.id,
                            scene.editor.nextFocusForwardId)
                    }
                    scene.clear.isEnabled = true
                    assertSame("Re-enabled Clear restores logical order", scene.clear,
                        scene.editor.focusSearch(View.FOCUS_FORWARD))
                    for (visibility in listOf(View.INVISIBLE, View.GONE)) {
                        scene.clear.visibility = visibility
                        place(root, 393)
                        assertSame("Hidden Clear must be skipped", next, scene.editor.focusSearch(View.FOCUS_FORWARD))
                    }
                    scene.clear.visibility = View.VISIBLE
                    place(root, 393)
                    assertSame("Visible Clear recovers after hidden states", scene.clear,
                        scene.editor.focusSearch(View.FOCUS_FORWARD))
                    assertSame(scene.editor, scene.clear.focusSearch(View.FOCUS_BACKWARD))
                    assertEquals("Traversal preserves supplied/generated IDs", ids,
                        listOf(scene.editor.id, scene.close.id, scene.clear.id))
                    val node = checkNotNull(scene.clear.createAccessibilityNodeInfo())
                    try {
                        assertTrue(node.isClickable && node.isEnabled && node.isVisibleToUser)
                        assertEquals("Clear search", node.contentDescription)
                        assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
                    } finally { node.recycle() }
                    println("SEARCH_TOUCH_BEFORE $cohort clear=${bounds(root, scene.clear)} " +
                        "editor=${bounds(root, scene.editor)} scrollX=${scene.editor.scrollX}")
                    val currentSlot = listOf(scene.input, scene.close, scene.clear).map(::screenBounds)
                    if (slotBounds == null) slotBounds = currentSlot
                    else assertEquals("Both controls and targets must occupy the identical screen slot at Clear dispatch",
                        slotBounds, currentSlot)
                    val clearEvents = tap(root, scene.clear)
                    val afterClear = "clears=${scene.clears} closes=${scene.closes} query=${scene.editor.text}"
                    assertEquals("Close must still occupy the shared slot after Clear dispatch",
                        currentSlot[1], screenBounds(scene.close))
                    val closeEvents = tap(root, scene.close)
                    observedCallbacks.add("$cohort $afterClear finalClears=${scene.clears} finalCloses=${scene.closes} " +
                        "clearEvents=$clearEvents closeEvents=$closeEvents delivered=${scene.deliveredPointerEvents}")
                    expectedCallbacks.add("$cohort clears=1 closes=0 query= finalClears=1 finalCloses=1 " +
                        "clearEvents=[true, true] closeEvents=[true, true] " +
                        "delivered=[Clear search:0:1, Clear search:1:1, Close search:0:1, Close search:1:1]")
                    println("SEARCH_TOUCH_RESULT ${observedCallbacks.last()}")
                }
            } finally {
                nextActions.forEach { it.close() }
                predecessor?.dispose()
            }
        }
        assertEquals("Same attached window and genuine finger path must deliver to each target and activate each callback once",
            expectedCallbacks, observedCallbacks)
    }

    private fun attached(rtl: Boolean = false, scale: Float = 1f, predecessor: Boolean = false,
                         dark: Boolean = true, width: Int = 393, suppliedIds: Boolean = false,
                         check: (Scene, LinearLayout) -> Unit) {
        val originalQualifiers = RuntimeEnvironment.getQualifiers()
        val originalScale = RuntimeEnvironment.getApplication().resources.configuration.fontScale
        val applicationInfo = RuntimeEnvironment.getApplication().applicationInfo
        val originalFlags = applicationInfo.flags
        try {
            // ZFM's real manifest opts in; the library's unit-test manifest does not.
            applicationInfo.flags = originalFlags or ApplicationInfo.FLAG_SUPPORTS_RTL
            RuntimeEnvironment.setQualifiers("en-${if (rtl) "ldrtl" else "ldltr"}-w${width}dp-h873dp-mdpi")
            RuntimeEnvironment.setFontScale(scale)
            val controller = Robolectric.buildActivity(ComponentActivity::class.java)
            var ownedScene: Scene? = null
            try {
                val activity = controller.get()
                // Match the production window contract without introducing an AppCompat dependency.
                activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar)
                controller.setup()
                assertTrue(activity.applicationInfo.flags and ApplicationInfo.FLAG_SUPPORTS_RTL != 0)
                assertFalse(activity.window.hasFeature(android.view.Window.FEATURE_ACTION_BAR))
                assertFalse(activity.window.hasFeature(android.view.Window.FEATURE_CUSTOM_TITLE))
                activity.window.setLayout(width, 873)
                val theme = ZfmTheme.resolve(activity, dark = dark)
                val scene = Scene(activity, theme, rtl, predecessor, suppliedIds).also { ownedScene = it }
                val root = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                    addView(scene.input, LinearLayout.LayoutParams(-1, -2))
                }
                activity.setContentView(root)
                controller.visible().windowFocusChanged(true)
                shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
                place(root, width)
                val decor = activity.window.decorView
                val content = activity.findViewById<ViewGroup>(android.R.id.content)
                val viewport = Rect().also(decor::getWindowVisibleDisplayFrame)
                println("SEARCH_HOST_WINDOW width=$width viewport=$viewport decor=${decor.width} " +
                    "content=${bounds(root, content)} root=${bounds(root, root)} " +
                    "rtlFlag=${activity.applicationInfo.flags and ApplicationInfo.FLAG_SUPPORTS_RTL} " +
                    "rootDirection=${root.layoutDirection} editorDirection=${scene.editor.layoutDirection}")
                assertTrue("Configured window must cover the measured control", viewport.width() >= width)
                assertTrue("The actual decor must also cover the measured control", decor.width >= width)
                assertTrue(scene.editor.isAttachedToWindow && scene.editor.hasWindowFocus())
                check(scene, root)
            } finally {
                try { ownedScene?.dispose() }
                finally { controller.pause().stop().destroy() }
            }
        } finally {
            try { RuntimeEnvironment.setQualifiers(originalQualifiers) }
            finally {
                try { RuntimeEnvironment.setFontScale(originalScale) }
                finally { applicationInfo.flags = originalFlags }
            }
        }
    }

    private fun screenBounds(view: View): Rect {
        val location = IntArray(2).also(view::getLocationOnScreen)
        return Rect(location[0], location[1], location[0] + view.width, location[1] + view.height)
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
        val full = Rect(point[0], point[1], point[0] + target.width, point[1] + target.height)
        val visibleScreen = Rect(visible).apply { this.offset(offset[0], offset[1]) }
        assertEquals("The entire target must be visibly inside its actual window", full, visibleScreen)
        val viewport = Rect().also(decor::getWindowVisibleDisplayFrame)
        assertTrue("The configured window viewport must contain the real target: $full in $viewport", viewport.contains(full))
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
