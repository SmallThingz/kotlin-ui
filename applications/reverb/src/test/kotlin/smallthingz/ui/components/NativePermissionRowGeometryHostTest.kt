package smallthingz.ui.components

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import smallthingz.ui.injector.InjectCompositeHostApplication
import smallthingz.ui.injector.InjectDesign
import smallthingz.ui.injector.InjectPermissionRow
import smallthingz.ui.injector.InjectPluginVisuals
import smallthingz.ui.text.view.ParagraphView

/** Attached production permission rows and group; real native paragraph/font measurement. */
@RunWith(RobolectricTestRunner::class)
@Config(application = InjectCompositeHostApplication::class, sdk = [35], qualifiers = "en-w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class NativePermissionRowGeometryHostTest {
    @Test fun pendingResolutionAndReverseUpdatesKeepRowsCardAndFollowingSectionInPlace() = withActivity { activity ->
        for (fontScale in listOf(1f, 2f)) {
            for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                val pending = if (direction == View.LAYOUT_DIRECTION_RTL) "لم يتم التحقق من الإذن بعد" else "Not verified"
                val fixture = Fixture(activity, fontScale, direction, pending)
                // Reuse the same attached rows through compact/stacked and wide layouts.
                for (width in listOf(360, 160, 80, 360)) {
                    fixture.bind(pending, showStatus = true)
                    fixture.place(width)
                    val before = fixture.geometry()
                    fixture.assertStatus(pending, visibleBody = true, granted = false)
                    for ((status, granted) in listOf("Allowed" to true, "Not allowed" to false)) {
                        fixture.bind(status, granted = granted)
                        fixture.place(width)
                        assertEquals("$fontScale/$direction/$width/$status", before, fixture.geometry())
                        fixture.assertStatus(status, visibleBody = false, granted = granted)
                    }
                    fixture.bind(pending, showStatus = true)
                    fixture.place(width)
                    assertEquals("Returning to UNKNOWN must not grow or shrink the card", before, fixture.geometry())
                    fixture.assertStatus(pending, visibleBody = true, granted = false)
                    assertEquals("Binding observations never invokes permission requests", 0, fixture.requests)
                }
            }
        }
    }

    @Test fun resolvedFirstStillReservesWrappedPendingTextAtLargeFontAndRemeasuresOnResize() = withActivity { activity ->
        val fixture = Fixture(activity, 2f, View.LAYOUT_DIRECTION_RTL, "Not verified")
        fixture.bind("Allowed", granted = true)
        fixture.place(120)
        val resolved = fixture.geometry()
        fixture.bind("Not verified", showStatus = true)
        fixture.place(120)
        assertEquals("Reservation must work before any visible pending body was measured", resolved, fixture.geometry())
        assertTrue("Exercise actual wrapping, not a hardcoded one-line spacer",
            fixture.rows.any { body(it).currentParagraph!!.lineCount > 1 })
        fixture.assertStatus("Not verified", visibleBody = true, granted = false)

        fixture.bind("Not allowed")
        fixture.place(640)
        val wide = fixture.geometry()
        assertTrue("Do not retain a maximum height from the previous narrow layout", wide.group.height() < resolved.group.height())
        fixture.bind("Not verified", showStatus = true)
        fixture.place(640)
        assertEquals(wide, fixture.geometry())
        fixture.place(120)
        assertEquals(resolved, fixture.geometry())
    }

    @Test fun longerLiveBodyCanGrowBeyondReservationAndReturnWithoutClipping() = withActivity { activity ->
        val fixture = Fixture(activity, 2f, View.LAYOUT_DIRECTION_LTR, "Not verified")
        fixture.bind("Not verified", showStatus = true)
        fixture.place(160)
        val pending = fixture.geometry()
        val detail = "Waiting for an external permission decision\nThe current observation has not completed."
        fixture.bind(detail, showStatus = true)
        fixture.place(160)
        assertTrue(fixture.geometry().group.height() > pending.group.height())
        fixture.rows.forEach { row ->
            assertEquals(detail, body(row).getText())
            assertTrue(body(row).bottom <= row.height)
        }
        fixture.bind("Allowed", granted = true)
        fixture.place(160)
        assertEquals(pending, fixture.geometry())
    }

    @Test fun defaultConsumersStillCollapseAbsentBodiesAndDoNotCreateReserveViews() = withActivity { activity ->
        val fixture = Fixture(activity, 1f, View.LAYOUT_DIRECTION_LTR, null)
        fixture.bind("Not verified", showStatus = true)
        fixture.place(360)
        val pending = fixture.geometry()
        fixture.bind("Allowed", granted = true)
        fixture.place(360)
        assertTrue("The new geometry is opt-in", fixture.group.height < pending.group.height())
        fixture.rows.forEach { row ->
            assertEquals(2, (0 until row.childCount).count { row.getChildAt(it) is ParagraphView })
            assertEquals(View.GONE, body(row).visibility)
        }
        fixture.bind("Not verified", showStatus = true)
        fixture.place(360)
        assertEquals(pending, fixture.geometry())
    }

    private class Fixture(activity: Activity, fontScale: Float, direction: Int, reserve: String?) {
        private val context = activity.createConfigurationContext(Configuration(activity.resources.configuration).apply {
            this.fontScale = fontScale
            densityDpi = 160
        })
        private val theme = InjectDesign.theme(context, false)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = direction
        }
        private val viewport = ScrollView(context)
        val group = InjectPluginVisuals.permissionStyle.createGroup(context)
        private val following = TextView(context).apply { text = "Integrations" }
        private val titles = listOf("Notifications", "Background activity", "System settings",
            "Display over apps", "Usage access", "Device admin")
        var requests = 0
        val rows = titles.map {
            val row = if (reserve == null) {
                // Compile/exercise the original public trailing-lambda constructor too.
                InjectPermissionRow(context, theme, android.R.drawable.sym_def_app_icon) { root }
            } else {
                InjectPermissionRow(context, theme, android.R.drawable.sym_def_app_icon,
                    inputRoot = { root }, reservedStatusText = reserve)
            }
            row.also(group::addRow)
        }

        init {
            root.addView(group, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            root.addView(following, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            viewport.addView(root, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            activity.setContentView(viewport)
            assertTrue(root.isAttachedToWindow)
        }

        fun bind(status: String, showStatus: Boolean = false, granted: Boolean = false) {
            rows.zip(titles).forEach { (row, title) ->
                row.bindStatus(title, status, showStatus, granted, enabled = true, requestEnabled = true,
                    requestLabel = "Allow $title", onRequest = { requests++ })
            }
        }

        fun place(width: Int) {
            viewport.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
            viewport.layout(0, 0, viewport.measuredWidth, viewport.measuredHeight)
            rows.forEach { row ->
                assertTrue(row.isAttachedToWindow)
                assertEquals(root.layoutDirection, row.layoutDirection)
                assertTrue(title(row).left >= 0 && title(row).right <= row.width)
                if (body(row).visibility == View.VISIBLE) {
                    assertEquals(root.layoutDirection, body(row).layoutDirection)
                    assertTrue(body(row).left >= 0 && body(row).right <= row.width)
                    assertTrue(body(row).top >= title(row).bottom && body(row).bottom <= row.height)
                }
            }
        }

        fun geometry() = Geometry(bounds(group), bounds(following), rows.map(::bounds),
            rows.map { bounds(title(it)) }, rows.map { bounds(it.getChildAt(0)) },
            rows.map { bounds(it.getChildAt(3)) })

        fun assertStatus(status: String, visibleBody: Boolean, granted: Boolean) {
            val previousScroll = viewport.scrollY
            try {
                rows.zip(titles).forEach { (row, label) ->
                    // Standalone merged nodes exist only for globally visible rows. Large-font and
                    // narrow layouts deliberately exceed the host window; scroll each real row into
                    // view rather than fabricating a node or bypassing the production exposure rule.
                    val target = Rect().also(row::getDrawingRect)
                    root.offsetDescendantRectToMyCoords(row, target)
                    viewport.scrollTo(0, target.top)
                    assertTrue("$label must intersect the actual viewport before querying its node",
                        row.getGlobalVisibleRect(Rect()))
                    val body = body(row)
                    assertEquals(if (visibleBody) View.VISIBLE else View.GONE, body.visibility)
                    assertEquals(if (visibleBody) status else "", body.getText())
                    assertEquals(!granted, row.canRequestNow)
                    assertEquals(if (visibleBody) View.GONE else View.VISIBLE, row.getChildAt(3).visibility)
                    val sources = row.mergedRowAccessibility.sourceOrderedChildren()
                    assertEquals(visibleBody, body in sources)
                    val reserve = (0 until row.childCount).map(row::getChildAt)
                        .filterIsInstance<ParagraphView>().single { it !== title(row) && it !== body }
                    assertEquals(View.GONE, reserve.visibility)
                    assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, reserve.importantForAccessibility)
                    assertFalse(reserve.isShown)
                    assertFalse(reserve in sources)
                    val children = arrayListOf<View>()
                    row.addChildrenForAccessibility(children)
                    assertFalse(reserve in children)
                    val node = checkNotNull(row.createAccessibilityNodeInfo())
                    try {
                        assertEquals("Only the actual title and status are announced", label, node.contentDescription.toString())
                        assertEquals(status, ViewCompat.getStateDescription(row).toString())
                        assertEquals(status, AccessibilityNodeInfoCompat.wrap(node).stateDescription.toString())
                        assertTrue(node.isVisibleToUser)
                        assertEquals(!granted, node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
                    } finally { node.recycle() }
                }
            } finally { viewport.scrollTo(0, previousScroll) }
        }
    }

    private data class Geometry(val group: Rect, val following: Rect, val rows: List<Rect>,
        val titles: List<Rect>, val markers: List<Rect>, val trailing: List<Rect>)

    private fun withActivity(block: (Activity) -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible().windowFocusChanged(true)
        try { block(controller.get()) } finally { controller.close() }
    }

    private companion object {
        fun title(row: ViewGroup) = row.getChildAt(1) as ParagraphView
        fun body(row: ViewGroup) = row.getChildAt(2) as ParagraphView
        fun bounds(view: View) = Rect(view.left, view.top, view.right, view.bottom)
    }
}
