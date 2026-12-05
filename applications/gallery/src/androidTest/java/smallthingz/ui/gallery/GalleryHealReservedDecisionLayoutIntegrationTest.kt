package smallthingz.ui.gallery

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import kotlin.math.roundToInt
import smallthingz.ui.components.NativeChip
import smallthingz.ui.components.NativeChoice
import smallthingz.ui.components.NativeSegmentedChoice
import smallthingz.ui.components.NativeMenuAccessibilityTestActivity
import smallthingz.ui.components.withRetiringTestActivity
import smallthingz.ui.components.NativeColorScheme

/** Real Android layout and scroll transforms with post-layout placement.
 * Forced layouts below evaluate the final viewport. Between layouts, content scrolls naturally.
 * No Activity, settings or media mutation. */
@RunWith(AndroidJUnit4::class)
class GalleryHealReservedDecisionLayoutIntegrationTest {
    @Test fun readyComparisonSharesDecisionLineWithoutChangingReservationOrHitOwnership() = onMain {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        for (font in listOf(1f, 2f)) for (rtl in listOf(false, true)) {
            val context = ContextThemeWrapper(target, android.R.style.Theme_Material_NoActionBar).apply {
                applyOverrideConfiguration(Configuration(target.resources.configuration).apply {
                    fontScale = font
                    setLayoutDirection(if (rtl) Locale.forLanguageTag("ar") else Locale.US)
                })
            }
            val f = Fixture(context, rtl, wrappedComparison = true)
            val before = f.before as NativeChip
            val comparison = f.group.getChildAt(0) as GalleryActionRow
            val events = listOf(mutableListOf<Int>(), mutableListOf<Int>(), mutableListOf<Int>())
            val controls = listOf<TextView>(before, f.discard, f.apply)
            var toggles = 0
            before.onCheckedChange = { toggles++ }
            // Detached hierarchy routing; activate the actual recipient synchronously rather
            // than relying on an unattached View's posted click. No lifecycle/phone claim.
            controls.forEachIndexed { index, view ->
                view.setOnTouchListener { recipient, event ->
                    events[index] += event.actionMasked
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> recipient.isPressed = true
                        MotionEvent.ACTION_UP -> { recipient.isPressed = false; recipient.performClick() }
                        MotionEvent.ACTION_CANCEL -> recipient.isPressed = false
                    }
                    true
                }
            }
            fun groupBounds(view: View) = Rect(0, 0, view.width, view.height).also {
                f.group.offsetDescendantRectToMyCoords(view, it)
            }
            fun send(action: Int, bounds: Rect, down: Long): Boolean {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                    bounds.exactCenterX(), bounds.exactCenterY(), 0)
                return try { f.group.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            fun assertTargets() {
                val group = Rect(0, 0, f.group.width, f.group.height)
                for (control in controls) {
                    assertTrue(control.width >= f.dp(48) && control.height >= f.dp(48))
                    assertTrue(group.contains(groupBounds(control)))
                    var view: View = control
                    while (view !== f.group) {
                        val parent = view.parent as ViewGroup
                        assertTrue("Every ancestor admits the complete target",
                            view.left >= 0 && view.top >= 0 && view.right <= parent.width && view.bottom <= parent.height)
                        view = parent
                    }
                    val label = checkNotNull(control.layout)
                    for (line in 0 until label.lineCount) assertEquals(0, label.getEllipsisCount(line))
                    assertEquals(label.text.length, label.getLineEnd(label.lineCount - 1))
                }
                val b = groupBounds(before); val d = groupBounds(f.discard); val a = groupBounds(f.apply)
                assertFalse(Rect.intersects(b, d)); assertFalse(Rect.intersects(b, a)); assertFalse(Rect.intersects(d, a))
            }
            fun assertInline() {
                assertTargets()
                val b = groupBounds(before); val d = groupBounds(f.discard); val a = groupBounds(f.apply)
                assertEquals(d.exactCenterY(), b.exactCenterY(), 1f)
                assertEquals(a.exactCenterY(), b.exactCenterY(), 1f)
                assertEquals(f.dp(8), if (rtl) b.left - d.right else d.left - b.right)
                assertTrue(f.bounds(before).top - f.bounds(f.guidance).bottom >= f.actionGap)
                assertSame(before, comparison.getChildAt(0))
                assertSame(f.discard, f.decisions.getChildAt(0))
                assertSame(f.apply, (f.decisions.getChildAt(1) as FrameLayout).getChildAt(0))
            }
            try {
                f.width = f.dp(if (font == 1f) 411 else 640)
                f.discard.text = "Discard"
                f.selecting(); f.panel.reservation = f.panel.measuredHeight
                val reserved = f.panel.reservation
                val photoBudget = f.dp(1000) - f.scroll.measuredHeight
                f.ready(false)
                val measured = f.group.measuredHeight
                val naturalDecision = f.bounds(f.decisions)
                val naturalGroupTop = f.group.top
                val oldComparison = groupBounds(before)
                val guidanceSize = f.guidance.width to f.guidance.height
                assertTrue(before.requestFocus())
                f.ready(true)
                assertInline()
                assertEquals(measured, f.group.measuredHeight)
                assertEquals(reserved, f.panel.measuredHeight)
                assertEquals(photoBudget, f.dp(1000) - f.scroll.measuredHeight)
                assertEquals(guidanceSize, f.guidance.width to f.guidance.height)
                assertEquals(naturalDecision.height(), f.decisions.height)
                assertEquals(reserved - f.panel.paddingBottom, f.bounds(f.decisions).bottom)
                assertTrue(f.group.top > naturalGroupTop)
                assertSame(before, f.panel.findFocus())
                assertEquals(0, f.clicks); assertEquals(0, toggles)

                // Old upper-row location is now empty; no invisible retained hit target.
                assertFalse(Rect.intersects(oldComparison, groupBounds(before)))
                val oldDown = SystemClock.uptimeMillis()
                assertFalse(send(MotionEvent.ACTION_DOWN, oldComparison, oldDown))
                send(MotionEvent.ACTION_UP, oldComparison, oldDown)
                assertTrue(events.all { it.isEmpty() }); assertEquals(0, f.clicks); assertEquals(0, toggles)

                // The full-width decision parent overlaps Before's rectangle but must not
                // consume it. Re-layout during the retained press cannot activate or replace it.
                assertTrue(groupBounds(f.decisions).contains(groupBounds(before)))
                for ((index, control) in controls.withIndex()) {
                    events.forEach { it.clear() }
                    val bounds = groupBounds(control)
                    val down = SystemClock.uptimeMillis()
                    assertTrue(send(MotionEvent.ACTION_DOWN, bounds, down))
                    assertTrue(control.isPressed)
                    repeat(2) { f.ready(true); assertInline(); assertEquals(bounds, groupBounds(control)) }
                    assertTrue(control.isPressed)
                    assertEquals(if (index == 0) 0 else 1, toggles)
                    assertTrue(send(MotionEvent.ACTION_UP, bounds, down))
                    assertFalse(control.isPressed)
                    assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), events[index])
                    assertTrue(events.filterIndexed { i, _ -> i != index }.all { it.isEmpty() })
                }
                assertTrue(before.isChecked); assertEquals(1, toggles); assertEquals(2, f.clicks)

                // Return to the original two-row measurement/frames, then re-enter compact.
                f.ready(false)
                assertEquals(oldComparison, groupBounds(before))
                assertEquals(naturalDecision, f.bounds(f.decisions))
                f.ready(true); assertInline()
                f.apply.visibility = View.INVISIBLE
                f.ready(false); val working = groupBounds(before)
                f.ready(true)
                assertTrue("Invisible Apply keeps the original stacked comparison",
                    groupBounds(before).bottom <= groupBounds(f.decisions).top)
                assertEquals(measured, f.group.measuredHeight)
                assertEquals(working.height(), before.height)
                f.apply.visibility = View.VISIBLE
                f.ready(true); assertInline()

                f.panel.clearFocus()
                f.width = f.dp(240)
                before.bind("Before this complete repair preview", checked = true)
                f.discard.text = "Discard preview without applying changes"
                f.apply.text = "Apply this preview to the photo"
                f.ready(false)
                val narrowMeasured = f.group.measuredHeight
                f.ready(true)
                assertTargets()
                assertTrue("Wrapped comparison remains above the decision row", f.bounds(before).bottom <= f.bounds(f.decisions).top)
                assertEquals(narrowMeasured, f.group.measuredHeight)
                assertTrue(before.layout.lineCount > 1 || f.discard.layout.lineCount > 1)
                f.width = f.dp(if (font == 1f) 411 else 640)
                f.scroll.scrollTo(0, 0)
                before.bind("Before heal", checked = true); f.discard.text = "Discard"; f.apply.text = "Apply"
                f.ready(true); assertInline()
                assertEquals(measured, f.group.measuredHeight)
                assertTrue(before.isChecked); assertEquals(1, toggles); assertEquals(2, f.clicks)
            } finally {
                controls.forEach { it.setOnTouchListener(null) }
                before.close(); f.panel.clearFocus(); f.scroll.removeAllViews()
            }
        }
    }

    @Test fun compactDecisionRetainsLegacyHeightAndTargetsAcrossResizeAndFallback() = onMain {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        for (font in listOf(1f, 2f)) for (rtl in listOf(false, true)) {
            val context = ContextThemeWrapper(target, android.R.style.Theme_Material_NoActionBar).apply {
                applyOverrideConfiguration(Configuration(target.resources.configuration).apply {
                    fontScale = font
                    setLayoutDirection(if (rtl) Locale.forLanguageTag("ar") else Locale.US)
                })
            }
            fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
            fun button() = Button(context).apply {
                minWidth = dp(48); minimumWidth = dp(48)
                minHeight = dp(48); minimumHeight = dp(48)
                setSingleLine(false); maxLines = Int.MAX_VALUE; ellipsize = null
                isFocusableInTouchMode = true
            }
            val cancel = button(); val apply = button()
            val row = GalleryHealDecisionRow(context, cancel, apply)
            val oldCancel = button(); val oldApply = button()
            // Independent Android framework reference: the original equal-half row.
            val oldSlot = FrameLayout(context).apply {
                addView(oldApply, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL))
            }
            val legacy = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(oldCancel, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
                addView(oldSlot, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
            }
            val slot = apply.parent as FrameLayout
            for (root in listOf(row, legacy)) {
                root.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                root.setPadding(dp(7), dp(3), dp(11), dp(5))
            }
            fun layout(width: Int) {
                fun dirty(view: View) {
                    view.forceLayout()
                    if (view is ViewGroup) repeat(view.childCount) { dirty(view.getChildAt(it)) }
                }
                for (root in listOf(row, legacy)) {
                    dirty(root)
                    root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                    root.layout(0, 0, width, root.measuredHeight)
                }
            }
            fun bounds(root: ViewGroup, view: View) = Rect(0, 0, view.width, view.height).also {
                root.offsetDescendantRectToMyCoords(view, it)
            }
            var cancelClicks = 0; var applyClicks = 0
            cancel.setOnClickListener { cancelClicks++ }; apply.setOnClickListener { applyClicks++ }
            // Detached hit-routing coverage: consume the routed gesture and activate its
            // actual recipient, without relying on an unattached View's posted click queue.
            val cancelEvents = mutableListOf<Int>(); val applyEvents = mutableListOf<Int>()
            for ((view, events) in listOf(cancel to cancelEvents, apply to applyEvents)) {
                view.setOnTouchListener { recipient, event ->
                    events += event.actionMasked
                    if (event.actionMasked == MotionEvent.ACTION_UP) recipient.performClick()
                    true
                }
            }
            fun touch(x: Float, y: Float) {
                val time = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(time, time, action, x, y, 0)
                    try { assertTrue(row.dispatchTouchEvent(event)) } finally { event.recycle() }
                }
            }
            try {
                // Re-enter compact after wrapping, too-small targets and GONE; no sticky mode.
                for ((index, state) in listOf("compact", "invisible", "wrapped", "compactOdd", "tooSmall", "gone", "compact").withIndex()) {
                    val wrapped = state == "wrapped"
                    val tiny = state == "tooSmall"
                    cancel.text = if (wrapped) "Discard preview without applying changes" else if (tiny) "X" else "Discard"
                    apply.text = if (wrapped) "Apply this preview to the photo" else if (tiny) "Y" else "Apply"
                    oldCancel.text = cancel.text; oldApply.text = apply.text
                    apply.visibility = when (state) { "invisible" -> View.INVISIBLE; "gone" -> View.GONE; else -> View.VISIBLE }
                    oldApply.visibility = apply.visibility
                    val width = if (wrapped) dp(240) or 1 else if (tiny) dp(96) or 1
                        else if (state == "compactOdd") dp(640) or 1 else dp(640)
                    layout(width)
                    assertSame(cancel, row.getChildAt(0)); assertSame(slot, row.getChildAt(1))
                    assertSame(apply, slot.getChildAt(0))
                    assertEquals("Never spend photo height: $state/$font/$rtl", legacy.height, row.height)
                    assertEquals(oldCancel.height, cancel.height)
                    assertEquals("Original Apply half-slot", bounds(legacy, oldSlot), bounds(row, slot))
                    if (state != "gone") assertEquals(bounds(legacy, oldApply), bounds(row, apply))
                    if (wrapped || tiny || state == "gone") {
                        assertEquals("Exact legacy fallback", bounds(legacy, oldCancel), bounds(row, cancel))
                        if (wrapped) assertTrue(oldCancel.lineCount > 1 || oldApply.lineCount > 1)
                        if (tiny) assertTrue("Exercise a sub-48dp half", oldCancel.width < dp(48))
                    } else {
                        val c = bounds(row, cancel); val a = bounds(row, apply)
                        assertEquals("Existing two rounded half-gaps", 2 * dp(4), if (rtl) c.left - a.right else a.left - c.right)
                        assertFalse(Rect.intersects(c, a))
                        val inside = Rect(row.paddingLeft, row.paddingTop, row.width - row.paddingRight, row.height - row.paddingBottom)
                        assertTrue(inside.contains(c)); assertTrue(inside.contains(a))
                        for (view in listOf(cancel, apply)) {
                            assertTrue(view.width >= dp(48) && view.height >= dp(48))
                            val text = checkNotNull(view.layout)
                            assertEquals(1, text.lineCount); assertEquals(0, text.getEllipsisCount(0))
                            assertEquals(view.text.length, text.getLineEnd(0))
                        }
                        // This coordinate lies in Apply's empty slot AND Cancel's live target.
                        val overlap = Rect(c)
                        assertTrue(overlap.intersect(bounds(row, slot)))
                        assertFalse(Rect.intersects(overlap, a))
                        assertFalse(slot.isClickable)
                        cancelEvents.clear(); applyEvents.clear()
                        val beforeCancel = cancelClicks; val beforeApply = applyClicks
                        touch(overlap.exactCenterX(), overlap.exactCenterY())
                        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), cancelEvents)
                        assertTrue(applyEvents.isEmpty())
                        assertEquals(beforeCancel + 1, cancelClicks); assertEquals(beforeApply, applyClicks)
                        if (apply.visibility == View.VISIBLE) {
                            touch(a.exactCenterX(), a.exactCenterY())
                            assertEquals(beforeApply + 1, applyClicks)
                        }
                    }
                    if (index == 0) assertTrue(cancel.requestFocus())
                    assertSame("Resizing and visibility retain the focused button", cancel, row.findFocus())
                }
            } finally {
                cancel.setOnTouchListener(null); apply.setOnTouchListener(null)
                row.clearFocus(); row.removeAllViews(); legacy.removeAllViews()
            }
        }
    }

    @Test fun reservedReadyDecisionUsesOnlyVisibleSlackAndRetainsChildren() =
        onMain {
            val target = InstrumentationRegistry.getInstrumentation().targetContext
            for (font in listOf(1f, 2f)) for (rtl in listOf(false, true)) {
                val context = ContextThemeWrapper(target, android.R.style.Theme_Material_NoActionBar).apply {
                    applyOverrideConfiguration(Configuration(target.resources.configuration).apply {
                        fontScale = font
                        setLayoutDirection(if (rtl) Locale.forLanguageTag("ar") else Locale.US)
                    })
                }
                val f = Fixture(context, rtl)
                try {
                    f.selecting()
                    val reserved = f.panel.measuredHeight
                    val canvasBudget = f.dp(1000) - f.scroll.measuredHeight
                    f.panel.reservation = reserved
                    f.ready(false)
                    val natural = f.bounds(f.decisions)
                    val comparison = f.bounds(f.before)
                    val guidance = f.bounds(f.guidance)
                    f.assertDecisionSlots()
                    val applySlot = f.apply.parent as View
                    assertTrue("Short Apply uses less than its reserved half-row", f.apply.width < applySlot.width)
                    val cancelBounds = f.bounds(f.discard)
                    val applyBounds = f.bounds(f.apply)
                    // Working keeps the same slots and row height without exposing Apply.
                    f.apply.visibility = View.INVISIBLE
                    f.apply.isEnabled = false
                    f.ready(false)
                    assertEquals(natural, f.bounds(f.decisions))
                    assertEquals(cancelBounds, f.bounds(f.discard))
                    assertEquals(applyBounds, f.bounds(f.apply))
                    assertFalse(f.apply.isShown || f.apply.isEnabled)
                    f.apply.visibility = View.VISIBLE
                    f.apply.isEnabled = true
                    f.ready(false)
                    val retained = listOf(f.before, f.discard, f.apply)
                    assertTrue("The fixture must contain real spare space", natural.bottom < reserved - f.panel.paddingBottom)
                    assertTrue(f.discard.requestFocus())
                    repeat(3) {
                        f.ready(true)
                        assertEquals(reserved, f.panel.measuredHeight)
                        assertEquals("Canvas budget proxy cannot change", canvasBudget, f.dp(1000) - f.scroll.measuredHeight)
                        f.assertAnchoredGroup(comparison, natural, reserved)
                        f.assertDecisionSlots()
                        // Repeated Ready layouts must not accumulate displacement or stretch rows.
                        f.ready(true)
                        f.assertAnchoredGroup(comparison, natural, reserved)
                        assertSame("Placement must not choose Apply", f.discard, f.panel.findFocus())
                        assertSame(retained[0], f.group.getChildAt(0))
                        assertSame(f.guidance, f.panel.reservedReadyGuidance)
                        assertEquals("Guidance text is never rebound by placement", "Check the preview before applying.", f.guidance.text.toString())
                        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, f.guidance.accessibilityLiveRegion)
                        assertEquals(guidance.width(), f.guidance.width)
                        assertEquals(guidance.height(), f.guidance.height)
                        assertSame(retained[1], f.decisions.getChildAt(0))
                        assertSame(retained[2], (f.decisions.getChildAt(1) as FrameLayout).getChildAt(0))
                        assertEquals(0, f.clicks)
                        f.selecting()
                        assertEquals(guidance, f.bounds(f.guidance))
                        assertEquals(View.GONE, f.group.visibility)
                        assertEquals(reserved, f.panel.measuredHeight)
                        f.ready(false) // Same retained rows, natural Preparing placement.
                        assertEquals("Natural placement restored", natural, f.bounds(f.decisions))
                        assertEquals(comparison, f.bounds(f.before))
                        assertEquals(guidance, f.bounds(f.guidance))
                        assertTrue(f.discard.requestFocus())
                    }
                    // An intervening warning must not be crossed, even when the decision
                    // group itself still fits and uses its unchanged bottom anchor.
                    f.warning.visibility = View.VISIBLE
                    f.ready(false)
                    val warningComparison = f.bounds(f.before)
                    val warningDecision = f.bounds(f.decisions)
                    f.ready(true)
                    assertEquals(guidance, f.bounds(f.guidance))
                    assertTrue(f.bounds(f.guidance).bottom <= f.bounds(f.warning).top)
                    val warningDelta = reserved - f.panel.paddingBottom - warningDecision.bottom
                    val missingWarningGap = (f.actionGap - (warningDecision.top - warningComparison.bottom)).coerceAtLeast(0)
                    val warningExtra = if (warningDelta >= missingWarningGap) missingWarningGap else 0
                    assertEquals(Rect(warningComparison).apply { offset(0, warningDelta - warningExtra) }, f.bounds(f.before))
                    assertEquals(Rect(warningDecision).apply { offset(0, warningDelta) }, f.bounds(f.decisions))
                    assertEquals(f.group.measuredHeight + warningExtra, f.group.height)
                    assertTrue(f.bounds(f.group).contains(f.bounds(f.before)))
                    assertTrue(f.bounds(f.group).contains(f.bounds(f.decisions)))
                    f.warning.visibility = View.GONE
                    // Force a layout at a nonzero scroll offset to validate framework frames.
                    // This does not prove or require scroll-only re-anchoring.
                    f.panel.clearFocus() // Coordinate cases must not trigger focus-driven scrolling.
                    f.scroll.scrollTo(0, f.dp(24))
                    f.ready(true)
                    assertEquals(f.dp(24), f.scroll.scrollY)
                    val rect = Rect(0, 0, f.panel.width, f.panel.height)
                    f.scroll.offsetDescendantRectToMyCoords(f.panel, rect)
                    assertEquals(f.body.top + f.panel.top, rect.top)
                    assertEquals(f.body.left + f.panel.left, rect.left)
                    val drawing = Rect(); f.scroll.getDrawingRect(drawing)
                    assertEquals(f.scroll.scrollY, drawing.top)
                    assertEquals(f.scroll.scrollY + f.scroll.height, drawing.bottom)
                    f.assertAnchoredGroup(comparison, natural, reserved)
                    // At the next forced layout the panel is clipped at the top: natural placement.
                    // Scrolling alone need not relayout or reposition the decision row.
                    f.scroll.scrollTo(0, f.body.top + f.panel.top + f.dp(30))
                    f.ready(true)
                    assertTrue(f.scroll.scrollY + f.scroll.paddingTop > f.body.top + f.panel.top)
                    assertEquals(natural, f.bounds(f.decisions))
                    assertEquals(comparison, f.bounds(f.before))
                    assertEquals(guidance, f.bounds(f.guidance))
                    // A short viewport also refuses anchoring, independently of scroll position.
                    f.scroll.scrollTo(0, 0); f.viewportHeight = f.dp(180); f.ready(true)
                    assertTrue(f.panel.height > f.scroll.height - f.scroll.paddingTop - f.scroll.paddingBottom)
                    assertEquals(natural, f.bounds(f.decisions))
                    assertEquals(comparison, f.bounds(f.before))
                    assertEquals(guidance, f.bounds(f.guidance))
                    // Details after the decision group retains normal document flow.
                    f.viewportHeight = f.dp(600); f.details.visibility = View.VISIBLE; f.ready(true)
                    assertEquals(natural, f.bounds(f.decisions))
                    assertEquals(comparison, f.bounds(f.before))
                    assertEquals(guidance, f.bounds(f.guidance))
                    assertTrue(f.bounds(f.details).top >= f.bounds(f.decisions).bottom)
                    // Real wrapped labels, narrow font1/font2: no compression to force fitting.
                    f.details.visibility = View.GONE
                    f.width = f.dp(240); f.viewportHeight = f.dp(180)
                    f.discard.text = "Discard preview without applying changes"
                    f.apply.text = "Apply this preview to the photo"
                    f.ready(false); val narrow = f.bounds(f.decisions)
                    val narrowComparison = f.bounds(f.before)
                    val narrowGuidance = f.bounds(f.guidance)
                    val naturalHeight = f.panel.measuredHeight
                    f.ready(true)
                    assertEquals(naturalHeight, f.panel.measuredHeight)
                    assertEquals(narrow, f.bounds(f.decisions))
                    assertEquals(narrowComparison, f.bounds(f.before))
                    assertEquals(narrowGuidance, f.bounds(f.guidance))
                    f.assertDecisionSlots()
                    assertTrue(f.discard.height >= f.dp(48) && f.apply.height >= f.dp(48))
                    for (button in listOf(f.discard, f.apply)) {
                        assertTrue(button.width >= f.dp(48))
                        val text = checkNotNull(button.layout)
                        assertTrue(text.height <= button.height - button.compoundPaddingTop - button.compoundPaddingBottom)
                        assertEquals(button.text.length, text.getLineEnd(text.lineCount - 1))
                        repeat(text.lineCount) {
                            assertEquals(0, text.getEllipsisCount(it))
                            assertTrue(text.getLineLeft(it) >= -1f && text.getLineRight(it) <= text.width + 1f)
                        }
                    }
                    assertTrue(f.bounds(f.before).bottom <= narrow.top)
                    assertFalse(Rect.intersects(f.bounds(f.discard), f.bounds(f.apply)))
                    assertEquals(0, f.clicks)
                    f.discard.performClick(); assertEquals(1, f.clicks)
                    f.apply.performClick(); assertEquals(2, f.clicks)
                } finally { f.panel.clearFocus(); f.scroll.removeAllViews() }
            }
        }

    @Test fun readyRowGapUsesOnlyCompleteReservedSlackAndRestoresNaturalBounds() = onMain {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        for (font in listOf(1f, 2f)) for (rtl in listOf(false, true)) {
            val context = ContextThemeWrapper(target, android.R.style.Theme_Material_NoActionBar).apply {
                applyOverrideConfiguration(Configuration(target.resources.configuration).apply {
                    fontScale = font
                    setLayoutDirection(if (rtl) Locale.forLanguageTag("ar") else Locale.US)
                })
            }
            val f = Fixture(context, rtl)
            try {
                f.viewportHeight = f.dp(1000)
                // Already reserved guidance clearance is not available to spend a second time.
                (f.guidance.layoutParams as LinearLayout.LayoutParams).bottomMargin = f.actionGap
                f.ready(false)
                val naturalHeight = f.panel.measuredHeight
                val comparison = f.bounds(f.before)
                val decision = f.bounds(f.decisions)
                val group = f.bounds(f.group)
                val targets = listOf(f.before, f.discard, f.apply).map { it.width to it.height }
                assertEquals(0, decision.top - comparison.bottom)
                assertTrue(f.actionGap > 1)
                assertTrue(f.discard.requestFocus())
                // Full gap, insufficient slack, exact fit, no slack, full gap again: no sticky expansion.
                for (slack in listOf(f.actionGap + f.dp(17), f.actionGap - 1, f.actionGap, 0, f.actionGap + 1)) {
                    f.panel.reservation = naturalHeight + slack
                    f.ready(true)
                    val extra = if (slack >= f.actionGap) f.actionGap else 0
                    assertEquals(naturalHeight + slack, f.panel.measuredHeight)
                    assertEquals(group.height(), f.group.measuredHeight)
                    assertEquals(group.height() + extra, f.group.height)
                    assertEquals(Rect(comparison).apply { offset(0, slack - extra) }, f.bounds(f.before))
                    assertEquals(Rect(decision).apply { offset(0, slack) }, f.bounds(f.decisions))
                    assertEquals(extra, f.bounds(f.decisions).top - f.bounds(f.before).bottom)
                    assertEquals(targets, listOf(f.before, f.discard, f.apply).map { it.width to it.height })
                    assertTrue(f.bounds(f.group).contains(f.bounds(f.before)))
                    assertTrue(f.bounds(f.group).contains(f.bounds(f.apply)))
                    assertTrue(f.panel.clipChildren && f.group.clipChildren)
                    assertSame(f.discard, f.panel.findFocus())
                    f.assertDecisionSlots()
                    // Route through the expanded parent, including its area beyond measuredHeight.
                    val hit = f.bounds(f.apply).apply { offset(-f.group.left, -f.group.top) }
                    val seen = mutableListOf<Int>()
                    f.apply.setOnTouchListener { recipient, event ->
                        assertSame(f.apply, recipient); seen += event.actionMasked; true
                    }
                    val time = SystemClock.uptimeMillis()
                    try {
                        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                            val event = MotionEvent.obtain(time, time, action, hit.exactCenterX(), hit.bottom - 1f, 0)
                            try { assertTrue(f.group.dispatchTouchEvent(event)) } finally { event.recycle() }
                        }
                        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), seen)
                    } finally { f.apply.setOnTouchListener(null) }
                    f.ready(false)
                    assertEquals(group, f.bounds(f.group))
                    assertEquals(comparison, f.bounds(f.before))
                    assertEquals(decision, f.bounds(f.decisions))
                    assertEquals(f.group.measuredHeight, f.group.height)
                    assertEquals(0, f.clicks)
                }
                // With no natural guidance gap, one gap's slack belongs to guidance first.
                (f.guidance.layoutParams as LinearLayout.LayoutParams).bottomMargin = 0
                f.panel.reservation = 0
                f.ready(false)
                val tightHeight = f.panel.measuredHeight
                val tightComparison = f.bounds(f.before)
                val tightDecision = f.bounds(f.decisions)
                f.panel.reservation = tightHeight + f.actionGap
                f.ready(true)
                assertEquals(f.group.measuredHeight, f.group.height)
                assertEquals(Rect(tightComparison).apply { offset(0, f.actionGap) }, f.bounds(f.before))
                assertEquals(Rect(tightDecision).apply { offset(0, f.actionGap) }, f.bounds(f.decisions))
                assertEquals(f.actionGap, f.bounds(f.before).top - f.bounds(f.guidance).bottom)
            } finally { f.panel.clearFocus(); f.scroll.removeAllViews() }
        }
    }

    @Test fun readyDecisionAnchorsAfterViewportResizeClampsScrollOffset() =
        onMain {
            val target = InstrumentationRegistry.getInstrumentation().targetContext
            val f = Fixture(target, rtl = false, trailingHeightDp = 48)
            try {
                f.viewportHeight = f.dp(240)
                f.selecting()
                val reserved = f.panel.measuredHeight
                f.panel.reservation = reserved
                f.ready(false)
                val natural = f.bounds(f.decisions)
                val comparison = f.bounds(f.before)
                val retained = listOf(f.before, f.discard, f.apply)
                assertTrue(natural.bottom < reserved - f.panel.paddingBottom)

                f.panel.clearFocus()
                f.scroll.scrollTo(0, f.body.height)
                f.ready(true)
                val panelRect = Rect(0, 0, f.panel.width, f.panel.height)
                f.scroll.offsetDescendantRectToMyCoords(f.panel, panelRect)
                val oldOffset = f.scroll.scrollY
                assertTrue(oldOffset + f.scroll.paddingTop > panelRect.top)
                assertEquals(natural, f.bounds(f.decisions))
                assertEquals(comparison, f.bounds(f.before))

                // Keep the same content but shrink the scroll range to a nonzero offset.
                val finalOffset = f.dp(24)
                assertTrue(oldOffset > finalOffset)
                f.viewportHeight = f.body.height + f.scroll.paddingTop + f.scroll.paddingBottom - finalOffset
                f.ready(true)
                assertEquals(finalOffset, f.scroll.scrollY)
                panelRect.set(0, 0, f.panel.width, f.panel.height)
                f.scroll.offsetDescendantRectToMyCoords(f.panel, panelRect)
                assertTrue(panelRect.top >= finalOffset + f.scroll.paddingTop)
                assertTrue(panelRect.bottom <= finalOffset + f.scroll.height - f.scroll.paddingBottom)
                assertEquals(reserved, f.panel.measuredHeight)
                f.assertAnchoredGroup(comparison, natural, reserved)
                assertSame(retained[0], f.group.getChildAt(0))
                assertSame(retained[1], f.decisions.getChildAt(0))
                assertSame(retained[2], (f.decisions.getChildAt(1) as FrameLayout).getChildAt(0))
            } finally { f.panel.clearFocus(); f.scroll.removeAllViews() }
        }

    @Test fun comparisonPairFitsTheDecisionSlotWithoutMovingDiscardOrApply() = onMain {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        for (font in listOf(1f, 2f)) for (rtl in listOf(false, true)) {
            val context = ContextThemeWrapper(target, android.R.style.Theme_Material_NoActionBar).apply {
                applyOverrideConfiguration(Configuration(target.resources.configuration).apply {
                    fontScale = font
                    setLayoutDirection(if (rtl) Locale.forLanguageTag("ar") else Locale.US)
                })
            }
            val old = Fixture(context, rtl, wrappedComparison = true)
            val f = Fixture(context, rtl, wrappedComparison = true, pairedComparison = true)
            val row = checkNotNull(f.adaptive)
            val choices = checkNotNull(f.choices)
            val options = listOf(NativeChoice("before", "Before"), NativeChoice("after", "After"))
            val modes = mutableListOf<Boolean>()
            row.onModeChanged = { modes += row.showingChoices }
            fun place(dock: Boolean, anchor: Boolean) {
                for (fixture in listOf(old, f)) {
                    fixture.group.wrapToContent = dock
                    fixture.ready(anchor)
                }
                assertEquals(old.group.measuredHeight, f.group.measuredHeight)
                assertEquals(old.bounds(old.discard), f.bounds(f.discard))
                assertEquals(old.bounds(old.apply), f.bounds(f.apply))
            }
            try {
                choices.bind(options, "after")
                for (fixture in listOf(old, f)) {
                    fixture.width = fixture.dp(640)
                    fixture.discard.text = "Discard"
                    fixture.panel.reservation = fixture.dp(440)
                    fixture.apply.isEnabled = false
                }
                place(dock = false, anchor = false)
                assertTrue(row.showingChoices)
                for (fixture in listOf(old, f)) fixture.apply.isEnabled = true
                place(dock = false, anchor = true)
                place(dock = true, anchor = false)
                val bounds = options.map {
                    val chip = checkNotNull(choices.choiceView(it.id))
                    assertTrue(chip.width >= f.dp(48) && chip.height >= f.dp(48))
                    assertEquals(1, chip.layout.lineCount)
                    assertEquals(0, chip.layout.getEllipsisCount(0))
                    assertEquals(it.label.length, chip.layout.getLineEnd(0))
                    f.bounds(chip)
                }
                assertEquals(bounds[0].centerY(), bounds[1].centerY())
                assertEquals(rtl, bounds[0].left > bounds[1].left)
                assertFalse(Rect.intersects(bounds[0], bounds[1]))
                for (b in bounds) {
                    assertTrue(f.bounds(f.group).contains(b))
                    assertFalse(Rect.intersects(b, f.bounds(f.discard)))
                    assertFalse(Rect.intersects(b, f.bounds(f.apply)))
                }
                choices.bind(options, "before")
                place(dock = true, anchor = false)
                assertEquals(listOf(true), modes)

                // This exact width fits the pair above the decisions, but is one pixel
                // short beside them. Exercise both placement policies in the same fixture.
                val occupied = if (rtl) f.bounds(f.discard).right - f.bounds(f.group).left
                    else f.bounds(f.group).right - f.bounds(f.discard).left
                val threshold = f.width - f.group.width + occupied + f.dp(8) + choices.width
                for (fixture in listOf(old, f)) {
                    fixture.width = threshold - 1
                    fixture.apply.isEnabled = false
                }
                assertFalse(f.group.reserveInlineComparisonWidth)
                place(dock = false, anchor = false)
                assertTrue(row.showingChoices)
                assertTrue(f.bounds(choices).bottom <= f.bounds(f.decisions).top)
                val stackedDiscard = f.bounds(f.discard)
                val stackedApply = f.bounds(f.apply)
                for (fixture in listOf(old, f)) fixture.apply.isEnabled = true
                place(dock = false, anchor = false)
                assertEquals(listOf(true), modes)
                assertEquals(stackedDiscard, f.bounds(f.discard))
                assertEquals(stackedApply, f.bounds(f.apply))

                // A retained portrait panel and a compact Clone dock both reserve the ready
                // width during Preparing. Neither enabling Apply nor placing the row swaps it.
                f.group.reserveInlineComparisonWidth = true
                for (fixture in listOf(old, f)) fixture.apply.isEnabled = false
                place(dock = false, anchor = false)
                assertFalse(row.showingChoices)
                assertEquals(stackedDiscard, f.bounds(f.discard))
                assertEquals(stackedApply, f.bounds(f.apply))
                for (fixture in listOf(old, f)) fixture.apply.isEnabled = true
                place(dock = false, anchor = true)
                assertEquals(f.bounds(f.discard).exactCenterY(), f.bounds(f.before).exactCenterY(), 1f)
                place(dock = true, anchor = false)
                assertEquals(f.decisions.measuredHeight, f.group.measuredHeight)
                assertEquals(listOf(true, false), modes)

                f.group.reserveInlineComparisonWidth = false
                place(dock = false, anchor = false)
                assertTrue(row.showingChoices)
                assertEquals(stackedDiscard, f.bounds(f.discard))
                assertEquals(stackedApply, f.bounds(f.apply))
                for (fixture in listOf(old, f)) fixture.width = threshold
                f.group.reserveInlineComparisonWidth = true
                place(dock = true, anchor = false)
                assertTrue(row.showingChoices)

                val translated = listOf(NativeChoice("before", "Avant la réparation localisée"),
                    NativeChoice("after", "Après la réparation localisée"))
                choices.bind(translated, "after")
                f.width = f.dp(240); old.width = f.width
                place(dock = false, anchor = false)
                assertFalse(row.showingChoices)
                place(dock = false, anchor = true)
                place(dock = true, anchor = false)
                assertEquals(old.bounds(old.before), f.bounds(f.before))
                assertEquals(listOf(true, false, true, false), modes)
                for (fixture in listOf(old, f)) {
                    fixture.group.getChildAt(0).visibility = View.GONE
                    fixture.apply.visibility = View.INVISIBLE
                    fixture.discard.text = "Cancel"
                }
                place(dock = false, anchor = false)
            } finally {
                choices.close()
                (f.before as NativeChip).close()
                (old.before as NativeChip).close()
            }
        }
    }

    @Test fun onePixelModeChangeTransfersOnlyComparisonFocusAndRejectsHiddenClicks() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = instrumentation.startActivitySync(Intent(instrumentation.context,
            NativeMenuAccessibilityTestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        var root: FrameLayout? = null
        val palette = NativeColorScheme.fallback(false).pageControls
        withRetiringTestActivity(activity, root = { root }) {
            val deadline = SystemClock.uptimeMillis() + 5000
            var focused = false
            while (!focused && SystemClock.uptimeMillis() < deadline) {
                onMain { focused = activity.window.decorView.hasWindowFocus() }
                if (!focused) SystemClock.sleep(16)
            }
            assertTrue("Owned comparison window focused", focused)
            onMain {
                val style = GalleryHealControlsStyle.comparisonChoice
                val choices = NativeSegmentedChoice(activity, palette, style, singleRow = true)
                val compact = NativeChip(activity, palette, style)
                try {
                    val options = listOf(NativeChoice("before", "Before repair"), NativeChoice("after", "After"))
                    choices.bind(options, "after")
                    compact.bind("Compare", false)
                    val before = checkNotNull(choices.choiceView("before"))
                    val after = checkNotNull(choices.choiceView("after"))
                    var pairClicks = 0
                    var compactClicks = 0
                    choices.onSelectionRequest = { pairClicks++; true }
                    compact.onActivationRequest = { compactClicks++; true }
                    val row = GalleryHealComparisonRow(activity, choices, compact)
                    val sibling = Button(activity).apply { isFocusableInTouchMode = true }
                    val host = FrameLayout(activity).apply {
                        addView(row, FrameLayout.LayoutParams(-1, -2))
                        addView(sibling, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM))
                    }
                    root = host
                    activity.setContentView(host)
                    val decor = activity.window.decorView
                    host.measure(View.MeasureSpec.makeMeasureSpec(decor.width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(decor.height, View.MeasureSpec.EXACTLY))
                    host.layout(0, 0, host.measuredWidth, host.measuredHeight)
                    for (chip in listOf(compact, before, after)) chip.isFocusableInTouchMode = true
                    fun place(width: Int) {
                        row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.UNSPECIFIED)
                        row.layout(0, 0, width, row.measuredHeight)
                    }
                    place((600 * activity.resources.displayMetrics.density).roundToInt())
                    assertTrue(row.showingChoices)
                    val fit = choices.width
                    assertTrue(after.requestFocus())
                    assertTrue(after.performClick())
                    after.isPressed = true
                    place(fit - 1)
                    assertFalse(row.showingChoices)
                    assertSame(compact, row.findFocus())
                    assertFalse(after.isPressed)
                    assertFalse(after.performClick())
                    assertEquals(1, pairClicks)
                    assertTrue(compact.performClick())
                    place(fit)
                    assertTrue(row.showingChoices)
                    assertSame(after, row.findFocus())
                    assertFalse(compact.performClick())
                    assertEquals(1, compactClicks)
                    // The longer label must fit at selected weight in the same two cells.
                    choices.bind(options, "before")
                    place(fit)
                    assertTrue(row.showingChoices)
                    assertEquals(1, before.layout.lineCount)
                    assertEquals(0, before.layout.getEllipsisCount(0))
                    assertTrue(before.layout.getLineWidth(0) <= before.width - before.compoundPaddingLeft - before.compoundPaddingRight)
                    assertTrue(sibling.requestFocus())
                    place(fit - 1); place(fit)
                    assertSame(sibling, activity.window.decorView.findFocus())
                    assertEquals("before", choices.selectedId)
                } finally {
                    choices.close()
                    compact.close()
                }
            }
        }
    }

    private fun onMain(block: () -> Unit) {
        var result: Result<Unit>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(block) }
        checkNotNull(result).getOrThrow()
    }

    /** Mirrors only the existing app's reserved-height contract, not its Heal state machine. */
    private class ReservedPanel(context: Context) : GalleryHealControlsLayout(context) {
        var reservation = 0
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            if (reservation > measuredHeight) setMeasuredDimension(measuredWidthAndState,
                resolveSizeAndState(reservation, heightMeasureSpec, measuredState shl MEASURED_HEIGHT_STATE_SHIFT))
        }
    }

    private class Fixture(val context: Context, rtl: Boolean, trailingHeightDp: Int = 600,
        wrappedComparison: Boolean = false, pairedComparison: Boolean = false) {
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
        val actionGap get() = (GalleryDesign.appearance.modals.sheet.actionsGapDp *
            context.resources.displayMetrics.density).roundToInt().coerceAtLeast(0)
        var clicks = 0
        var width = dp(640)
        var viewportHeight = dp(600)
        private fun button(label: String) = Button(context).apply {
            text = label; setSingleLine(false); maxLines = Int.MAX_VALUE; ellipsize = null
            minHeight = dp(48); minimumHeight = dp(48)
            isFocusableInTouchMode = true
            setOnClickListener { clicks++ }
        }
        val before: TextView = if (wrappedComparison) NativeChip(context,
            NativeColorScheme.fallback(false).pageControls, GalleryHealControlsStyle.comparisonChoice).apply {
                setSingleLine(false); maxLines = Int.MAX_VALUE; ellipsize = null
                isFocusableInTouchMode = true
                bind("Before heal", checked = false)
            } else button("Before heal")
        val discard = button("Discard preview")
        val apply = button("Apply")
        val details = button("Details").apply { visibility = View.GONE }
        val decisions = GalleryHealDecisionRow(context, discard, apply)
        val choices = if (pairedComparison) NativeSegmentedChoice(context,
            NativeColorScheme.fallback(false).pageControls, GalleryHealControlsStyle.preparationPairChoice,
            singleRow = true, activateOnFocusNavigation = false) else null
        val adaptive = choices?.let { GalleryHealComparisonRow(context, it, before as NativeChip) }
        val group = GalleryHealDecisionGroup(context, adaptive ?: if (wrappedComparison)
            GalleryActionRow(context, gapDp = 8f, verticalGapDp = 4f, alignEnd = true).apply { addView(before) }
            else before, decisions)
        val guidance = TextView(context).apply {
            text = "Check the preview before applying."
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val warning = TextView(context).apply { text = "Cleanup required"; visibility = View.GONE }
        val selection = View(context)
        val panel = ReservedPanel(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(9), dp(11), dp(13))
            addView(guidance, LinearLayout.LayoutParams(-1, -2))
            addView(selection, LinearLayout.LayoutParams(-1, dp(320)))
            addView(warning, LinearLayout.LayoutParams(-1, -2))
            addView(group, LinearLayout.LayoutParams(-1, -2))
            addView(details, LinearLayout.LayoutParams(-1, -2))
            reservedDecisionGroup = group
            reservedReadyGuidance = guidance
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(5), dp(7), dp(9), dp(11))
            addView(View(context), LinearLayout.LayoutParams(-1, dp(96)))
            addView(panel, LinearLayout.LayoutParams(-1, -2))
            addView(View(context), LinearLayout.LayoutParams(-1, dp(trailingHeightDp)))
        }
        val scroll = ScrollView(context).apply {
            layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding(dp(13), dp(17), dp(19), dp(23))
            isSmoothScrollingEnabled = false
            addView(body, FrameLayout.LayoutParams(-1, -2))
        }
        fun layout() {
            // Force descendant layout; the detached fixture delivers pre-draw after ScrollView clamps.
            panel.forceLayout(); group.forceLayout(); body.forceLayout(); scroll.forceLayout()
            scroll.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(viewportHeight, View.MeasureSpec.EXACTLY))
            scroll.layout(0, 0, width, viewportHeight)
            panel.viewTreeObserver.dispatchOnPreDraw()
        }
        fun selecting() {
            panel.anchorReadyDecision = false; group.visibility = View.GONE; selection.visibility = View.VISIBLE
            layout()
        }
        fun ready(anchor: Boolean) {
            selection.visibility = View.GONE; group.visibility = View.VISIBLE; panel.anchorReadyDecision = anchor
            layout()
        }
        fun assertDecisionSlots() {
            val cancelBounds = bounds(discard)
            val applyBounds = bounds(apply)
            val slot = bounds(apply.parent as View)
            assertTrue("Apply stays inside its reserved slot", slot.contains(applyBounds))
            assertFalse("Cancel/Discard can never overlap actual Apply", Rect.intersects(cancelBounds, applyBounds))
            val compact = discard.layout?.lineCount == 1 && apply.layout?.lineCount == 1 &&
                discard.width >= dp(48) && apply.width >= dp(48)
            if (compact) assertEquals("Short actions share the original 8dp gap", 2 * dp(4),
                if (decisions.layoutDirection == View.LAYOUT_DIRECTION_RTL) cancelBounds.left - applyBounds.right
                else applyBounds.left - cancelBounds.right)
            else {
                assertTrue("Wrapped fallback retains equal halves", kotlin.math.abs(cancelBounds.width() - slot.width()) <= 1)
                assertFalse(Rect.intersects(cancelBounds, slot))
            }
            if (decisions.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                assertEquals("Apply aligns to logical end", slot.left, applyBounds.left)
                assertTrue(applyBounds.right <= cancelBounds.left)
            } else {
                assertEquals("Apply aligns to logical end", slot.right, applyBounds.right)
                assertTrue(cancelBounds.right <= applyBounds.left)
            }
            for (button in listOf(discard, apply)) {
                assertTrue(button.width >= dp(48) && button.height >= dp(48))
            }
        }
        fun assertAnchoredGroup(comparison: Rect, decision: Rect, reserved: Int) {
            val delta = reserved - panel.paddingBottom - decision.bottom
            assertTrue("The fixture must exercise positive reserved slack", delta > 0)
            val naturalGap = decision.top - comparison.bottom
            val missingGap = (actionGap - naturalGap).coerceAtLeast(0)
            val extra = if (delta >= missingGap) missingGap else 0
            val expectedComparison = Rect(comparison).apply { offset(0, delta - extra) }
            val expectedDecision = Rect(decision).apply { offset(0, delta) }
            assertEquals("Comparison spends only reserved slack on clearance", expectedComparison, bounds(before))
            assertEquals("Decision slots retain their bottom anchor and dimensions", expectedDecision, bounds(decisions))
            assertEquals("Actual group bounds include only the admitted gap", group.measuredHeight + extra, group.height)
            assertEquals("Complete action gap or unchanged natural spacing", naturalGap + extra,
                bounds(decisions).top - bounds(before).bottom)
            assertTrue(bounds(group).contains(bounds(before)))
            assertTrue(bounds(group).contains(bounds(decisions)))
            assertEquals("Guidance belongs immediately above comparison, without moving its slots",
                actionGap, bounds(before).top - bounds(guidance).bottom)
            assertTrue(panel.indexOfChild(guidance) < panel.indexOfChild(group))
            assertEquals(reserved, panel.measuredHeight)
        }
        fun bounds(view: View) = Rect(0, 0, view.width, view.height).also {
            panel.offsetDescendantRectToMyCoords(view, it)
        }
    }
}
