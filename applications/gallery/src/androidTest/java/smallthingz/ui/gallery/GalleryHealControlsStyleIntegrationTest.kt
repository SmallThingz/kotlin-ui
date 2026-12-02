package smallthingz.ui.gallery

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.widget.Button
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import smallthingz.ui.components.NativeButtonColorRole
import smallthingz.ui.components.NativeButtonRecipes
import smallthingz.ui.components.NativeColorScheme
import smallthingz.ui.components.ChoiceArrangement
import smallthingz.ui.components.NativeChoice
import smallthingz.ui.components.NativeChip
import smallthingz.ui.components.NativeSegmentedChoice
import smallthingz.ui.components.NativeSurface
import smallthingz.ui.controls.ControlStyle
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class GalleryHealControlsStyleIntegrationTest {
    @Test fun preparationGroupsRetainChoicesAndWrapWithoutLosingTargets() = main {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        for (dark in listOf(false, true)) for (rtl in listOf(false, true)) for (font in listOf(1f, 2f)) {
            val config = android.content.res.Configuration(base.resources.configuration).apply { fontScale = font }
            val context = base.createConfigurationContext(config)
            val palette = NativeColorScheme.fallback(dark).copy(surfacePreset = null).pageControls
            val pairPalette = GalleryHealControlsStyle.preparationPairPalette(palette)
            val choices = NativeSegmentedChoice(context, pairPalette, GalleryHealControlsStyle.preparationPairChoice,
                arrangement = ChoiceArrangement.Wrap, maxColumns = 2, activateOnFocusNavigation = false)
            try {
                val options = listOf(NativeChoice("heal", "Heal"), NativeChoice("clone", "Clone"))
                choices.bind(options, "heal")
                val heal = checkNotNull(choices.choiceView("heal"))
                val clone = checkNotNull(choices.choiceView("clone"))
                var requests = 0
                choices.onSelectionRequest = { requests++; false }
                val group = GalleryHealControlsStyle.preparationGroup(context, palette, choices)
                group.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                val density = context.resources.displayMetrics.density
                val minimumTarget = (48 * density).roundToInt()
                fun layout(widthDp: Int) {
                    group.measure(View.MeasureSpec.makeMeasureSpec((widthDp * density).roundToInt(), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                    group.layout(0, 0, group.measuredWidth, group.measuredHeight)
                    val content = Rect(group.paddingLeft, group.paddingTop,
                        group.width - group.paddingRight, group.height - group.paddingBottom)
                    for (chip in listOf(heal, clone)) {
                        val detail = "dark=$dark rtl=$rtl font=$font width=$widthDp choice=${chip.text}"
                        assertTrue("48dp target in both dimensions: $detail",
                            chip.width >= minimumTarget && chip.height >= minimumTarget)
                        val bounds = Rect(0, 0, chip.width, chip.height)
                        group.offsetDescendantRectToMyCoords(chip, bounds)
                        assertTrue("Full target inside padded group: $detail", content.contains(bounds))
                        val text = checkNotNull(chip.layout)
                        assertEquals("Complete label: $detail", chip.text.length, text.getLineEnd(text.lineCount - 1))
                        assertTrue("Label height fits: $detail",
                            text.height <= chip.height - chip.compoundPaddingTop - chip.compoundPaddingBottom)
                        for (line in 0 until text.lineCount) {
                            assertEquals("No label ellipsis: $detail", 0, text.getEllipsisCount(line))
                            assertTrue("Label width fits: $detail", text.getLineMax(line) <=
                                chip.width - chip.compoundPaddingLeft - chip.compoundPaddingRight + .5f)
                        }
                    }
                }
                assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, group.importantForAccessibility)
                assertFalse("Wrapper must not add a keyboard focus stop", group.isFocusable)
                assertEquals("Wrapper retains its surface palette", palette.surface, group.paintedFillColor)
                layout(360)
                assertEquals("Wide pair occupies one row", heal.top, clone.top)
                assertTrue("Wide pair follows logical RTL/LTR order",
                    if (rtl) clone.right <= heal.left else heal.right <= clone.left)
                assertChoicePaint(heal, palette.accent, palette.onAccent)
                assertChoicePaint(clone, Color.TRANSPARENT, palette.content)
                assertFocusedPaintInsideGroup(heal, group, palette.accent, palette.onAccent, palette.onAccent)

                layout(if (font == 2f) 112 else 80)
                assertTrue("Narrow pair wraps into separate rows", clone.top >= heal.bottom)
                assertSame("Wrapping retains the focused child", heal, group.findFocus())
                assertEquals("Layout/focus must not activate a choice", 0, requests)
                clone.performClick()
                assertEquals("Existing owner still decides activation", 1, requests)
                assertEquals("heal", choices.selectedId)
                choices.bind(options, "clone")
                assertSame(heal, choices.choiceView("heal"))
                assertSame(clone, choices.choiceView("clone"))
                assertSame("Rebinding selection retains local focus", heal, group.findFocus())
                assertEquals("Authoritative rebind does not dispatch input", 1, requests)
                // The old focused choice is now unselected; both its ink and focus stroke use enabled roles.
                assertChoicePaint(heal, Color.TRANSPARENT, palette.content, palette.accent)
                assertChoicePaint(clone, palette.accent, palette.onAccent)
                layout(if (font == 2f) 112 else 80)
                assertFocusedPaintInsideGroup(clone, group, palette.accent, palette.onAccent, palette.onAccent)
                layout(360)
                assertEquals("Expanded pair returns to one row", heal.top, clone.top)
                assertTrue("Expanded pair retains RTL/LTR order",
                    if (rtl) clone.right <= heal.left else heal.right <= clone.left)
                assertSame("Reflow retains the newly focused child", clone, group.findFocus())
                assertEquals("Focus/reflow does not dispatch input", 1, requests)
                choices.close()
                clone.performClick()
                assertEquals("Retired controls cannot dispatch input", 1, requests)
            } finally {
                choices.close()
            }
        }
    }

    /** Draw retained fill/stroke content without the platform's transient focus ripple or label ink. */
    private fun choicePaint(chip: NativeChip): Bitmap {
        val background = chip.background as RippleDrawable
        background.setBounds(0, 0, chip.width, chip.height)
        val bitmap = Bitmap.createBitmap(chip.width, chip.height, Bitmap.Config.ARGB_8888)
        return try {
            background.getDrawable(0).draw(Canvas(bitmap))
            bitmap
        } catch (failure: Throwable) {
            bitmap.recycle()
            throw failure
        }
    }

    private fun assertChoicePaint(chip: NativeChip, fill: Int, ink: Int, focusStroke: Int? = null) {
        assertEquals("Actual text ink for ${chip.text}", ink, chip.currentTextColor)
        val bitmap = choicePaint(chip)
        try {
            assertEquals("Actual selected/unselected fill for ${chip.text}", fill,
                bitmap.getPixel(chip.width / 2, chip.height / 2))
            if (focusStroke != null) {
                val y = chip.resources.displayMetrics.density.toInt().coerceAtLeast(1)
                assertEquals("Actual focused outline ink for ${chip.text}", focusStroke,
                    bitmap.getPixel(chip.width / 2, y))
            }
        } finally { bitmap.recycle() }
    }

    private fun assertFocusedPaintInsideGroup(chip: NativeChip, group: NativeSurface,
        fill: Int, ink: Int, focusStroke: Int) {
        assertFalse("Local focus fixture remains detached", group.isAttachedToWindow)
        assertFalse("Capture the unfocused paint first", chip.isFocused)
        val before = choicePaint(chip)
        try {
            // Opt in on this fixture node only; do not change device touch mode or input ownership.
            chip.isFocusableInTouchMode = true
            assertTrue("Retained choice accepts local keyboard focus", chip.requestFocus())
            assertSame(chip, group.findFocus())
            assertChoicePaint(chip, fill, ink, focusStroke)
            val after = choicePaint(chip)
            try {
                val outline = Outline().also { group.outlineProvider.getOutline(group, it) }
                val bounds = Rect()
                assertTrue("Wrapper exposes its rounded outline", outline.getRect(bounds))
                assertTrue("Wrapper retains outline clipping", group.clipToOutline)
                val chipBounds = Rect(0, 0, chip.width, chip.height)
                group.offsetDescendantRectToMyCoords(chip, chipBounds)
                val radius = outline.radius
                var changedPixels = 0
                for (y in 0 until after.height) for (x in 0 until after.width) {
                    if (before.getPixel(x, y) == after.getPixel(x, y)) continue
                    changedPixels++
                    val px = chipBounds.left + x + .5f
                    val py = chipBounds.top + y + .5f
                    val dx = maxOf(bounds.left + radius - px, 0f, px - (bounds.right - radius))
                    val dy = maxOf(bounds.top + radius - py, 0f, py - (bounds.bottom - radius))
                    // One pixel allows antialias coverage at the declared rounded boundary.
                    assertTrue("Focused paint stays inside wrapper outline at ($px,$py)",
                        px >= bounds.left && px < bounds.right && py >= bounds.top && py < bounds.bottom &&
                            dx * dx + dy * dy <= (radius + 1f) * (radius + 1f))
                }
                assertTrue("Focus paints a visible outline", changedPixels > 0)
                // This checks local drawable paint against declared geometry, not hardware clipping/scanout.
            } finally { after.recycle() }
        } finally { before.recycle() }
    }

    @Test fun selectionActionsRetainGeometryAndUseDisabledNativeInk() = main {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (dark in listOf(false, true)) {
            val colors = NativeColorScheme.fallback(dark).copy(surfacePreset = null)
            var clicks = 0
            val button = Button(context).apply {
                text = "Clear selection"
                contentDescription = text
                maxLines = 2
                minimumHeight = 52
                setPaddingRelative(7, 4, 9, 6)
                setOnClickListener { clicks++ }
            }
            GalleryHealControlsStyle.paintSelectionAction(button, colors.pageControls)
            val background = layoutBackground(button, 60)
            val enabledInk = button.currentTextColor
            repeat(2) {
                button.isEnabled = false
                assertTrue("Disabled command must have reduced native ink opacity",
                    Color.alpha(button.currentTextColor) < Color.alpha(enabledInk))
                assertSame(background, button.background)
                button.isEnabled = true
                assertEquals(enabledInk, button.currentTextColor)
            }
            assertEquals("Clear selection", button.text.toString())
            assertEquals("Clear selection", button.contentDescription.toString())
            assertEquals(2, button.maxLines)
            assertEquals(52, button.minimumHeight)
            assertEquals(listOf(7, 4, 9, 6),
                listOf(button.paddingStart, button.paddingTop, button.paddingEnd, button.paddingBottom))
            button.performClick()
            assertEquals(1, clicks)
        }
    }

    @Test fun previewUsesWindowRecipeWhileRetainingPlatformButton() = main {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val colors = NativeColorScheme.fallback(false).copy(surfacePreset = null)
        val base = GalleryDesign.appearance
        val recipe = base.buttons.filled
        val custom = base.copy(buttons = NativeButtonRecipes(filled = recipe.copy(
            surface = recipe.surface.copy(radiusDp = 5f),
            enabledPaint = recipe.enabledPaint.copy(container = NativeButtonColorRole.ERROR_SURFACE),
            disabledPaint = recipe.disabledPaint.copy(container = NativeButtonColorRole.QUIET_SURFACE,
                containerOpacity = null),
        )))
        val label = "Preview cropped selection"
        var clicks = 0
        val button = Button(context).apply {
            text = label
            maxLines = 2
            minimumHeight = 52
            setPaddingRelative(7, 4, 9, 6)
            setOnClickListener { clicks++ }
        }
        val density = context.resources.displayMetrics.density

        GalleryHealControlsStyle.emphasizePreview(button, colors, custom)
        val background = layoutBackground(button, 40)
        assertRadius(background, minOf(5f * density, 20f))
        assertEquals(colors.errorContainer, centerPixel(background))
        assertEquals(recipe.contentColor(colors.buttonPalette, enabled = true), button.currentTextColor)

        button.isEnabled = false
        assertSame(background, button.background)
        assertEquals(colors.surfaceContainerHigh, centerPixel(background))
        assertEquals(recipe.contentColor(colors.buttonPalette, enabled = false), button.currentTextColor)

        button.isEnabled = true
        GalleryHealControlsStyle.emphasizePreview(button, colors.pageControls)
        assertSame(background, button.background)
        assertRadius(background, 20f)
        assertSame(background, background.mutate())
        assertSame(background, layoutBackground(button, 60))
        assertRadius(background, 30f)
        assertEquals(Color.TRANSPARENT, pixel(background, 0, 0))
        assertEquals(colors.primary, centerPixel(background))
        assertEquals(label, button.text.toString())
        assertEquals(2, button.maxLines)
        assertEquals(52, button.minimumHeight)
        assertEquals(listOf(7, 4, 9, 6),
            listOf(button.paddingStart, button.paddingTop, button.paddingEnd, button.paddingBottom))
        button.performClick()
        assertEquals(1, clicks)

        val legacy = ControlStyle(context, colors.pageControls)
        legacy.applyButton(button, filled = true)
        assertRadius(layoutBackground(button, 80), legacy.dp(12).toFloat(), maskRadius = false)
    }

    private fun layoutBackground(button: Button, height: Int): RippleDrawable {
        button.layout(0, 0, 120, height)
        return (button.background as RippleDrawable).apply { setBounds(0, 0, 120, height) }
    }

    private fun assertRadius(background: RippleDrawable, expected: Float, maskRadius: Boolean = true) {
        val outline = Outline()
        val content = background.getDrawable(0)
        content.getOutline(outline)
        assertEquals("Content outline radius", expected, outline.radius, .01f)
        if (maskRadius) {
            val mask = background.findDrawableByLayerId(android.R.id.mask) as GradientDrawable
            assertEquals("Installed mask radius", expected, mask.cornerRadius, .01f)
            assertEquals("Installed mask bounds", content.bounds, mask.bounds)
            mask.getOutline(outline)
            assertEquals("Mask outline radius", expected, outline.radius, .01f)
            assertEquals("Mask center", Color.WHITE, pixel(mask, 60, 20))
            assertEquals("Mask clipped corner", Color.TRANSPARENT, pixel(mask, 0, 0))
        }
    }

    private fun centerPixel(background: RippleDrawable): Int = pixel(background, 60, 20)

    private fun pixel(drawable: Drawable, x: Int, y: Int): Int {
        val bitmap = Bitmap.createBitmap(120, 60, Bitmap.Config.ARGB_8888)
        return try {
            drawable.draw(Canvas(bitmap))
            bitmap.getPixel(x, y)
        } finally {
            bitmap.recycle()
        }
    }

    private fun main(block: () -> Unit) {
        var result: Result<Unit>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(block) }
        checkNotNull(result).getOrThrow()
    }
}
