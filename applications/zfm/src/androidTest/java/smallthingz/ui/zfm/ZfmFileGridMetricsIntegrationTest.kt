package smallthingz.ui.zfm

import android.content.Context
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.text.BoringLayout
import android.text.Layout
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.filters.SdkSuppress
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import smallthingz.ui.components.NativeText
import smallthingz.ui.components.NativeTextStyle
import smallthingz.ui.text.font.FontFamily
import smallthingz.ui.text.font.FontWeight
import smallthingz.ui.text.font.createFontFamilyResolver
import smallthingz.ui.unit.Density
import smallthingz.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Actual Android typography/layout metrics; no screenshot sizing or provider access. */
@RunWith(AndroidJUnit4::class)
class ZfmFileGridMetricsIntegrationTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val detailSamples = listOf("1023 MiB", "99.9 MiB", "incomplete", "unavailable")
    private fun main(block: () -> Unit) {
        var result: Result<Unit>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        checkNotNull(result).getOrThrow()
    }

    private fun context(fontScale: Float, weightAdjustment: Int = 0): Context {
        val base = instrumentation.targetContext
        return base.createConfigurationContext(Configuration(base.resources.configuration).apply {
            densityDpi = 160
            this.fontScale = fontScale
            if (Build.VERSION.SDK_INT >= 31) fontWeightAdjustment = weightAdjustment
        })
    }

    private fun assertRendererFits(context: Context, recipe: ZfmFileGridRecipe, paddingDp: Int = 8) {
        val palette = ZfmTheme.resolve(context, dark = false).palette
        val title = ZfmFilenameText(context, palette, recipe.titleStyle).apply {
            bindName("Documents", directory = true)
        }
        val detail = NativeText(context, palette, recipe.detailStyle).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val cellWidth = recipe.minimumCellWidthPx(context, paddingDp)
        val padding = (paddingDp * context.resources.displayMetrics.density).roundToInt()
        val contentWidth = cellWidth - 2 * padding
        val titleWidth = Layout.getDesiredWidth("Documents", title.paint)
        val detailWidth = detailSamples.maxOf { Layout.getDesiredWidth(it, detail.paint) }
        val titleIntrinsic = intrinsicContentWidth(title)
        val detailIntrinsic = detailSamples.maxOf { sample ->
            detail.text = sample
            intrinsicContentWidth(detail)
        }
        val titleBoundsPolicy = if (Build.VERSION.SDK_INT >= 35) title.useBoundsForWidth.toString() else "unavailable"
        val metrics = "cell=$cellWidth content=$contentWidth padding=$padding " +
            "fontScale=${context.resources.configuration.fontScale} " +
            "titleDesired=$titleWidth detailDesired=$detailWidth " +
            "titleIntrinsic=$titleIntrinsic detailIntrinsic=$detailIntrinsic " +
            "titleUseBounds=$titleBoundsPolicy targetSdk=${context.applicationInfo.targetSdkVersion} " +
            "titleAdvance=${title.paint.measureText("Documents")} " +
            "titleSpacing=${title.letterSpacing} detailSpacing=${detail.letterSpacing}"
        assertEquals("Recipe width matches the actual title and detail intrinsic widths: $metrics",
            maxOf((108 * context.resources.displayMetrics.density).roundToInt(),
                maxOf(titleIntrinsic, detailIntrinsic) + 2 * padding), cellWidth)
        assertTrue("Documents desired width fits the padded helper width: $metrics", titleWidth <= contentWidth)
        assertLineFits(title, "Documents", contentWidth, metrics)
        for (sample in detailSamples) {
            detail.text = sample
            assertLineFits(detail, sample, contentWidth, metrics)
        }
    }

    private fun intrinsicContentWidth(view: NativeText): Int {
        view.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        return view.measuredWidth - view.compoundPaddingLeft - view.compoundPaddingRight
    }

    private fun assertLineFits(view: NativeText, expectedText: String, width: Int, metrics: String) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val layout = checkNotNull(view.layout)
        val content = view.width - view.compoundPaddingLeft - view.compoundPaddingRight
        val advance = view.paint.measureText(expectedText)
        val desired = Layout.getDesiredWidth(expectedText, view.paint)
        val lineWidth = layout.getLineWidth(0)
        val boring = BoringLayout.isBoring(expectedText, view.paint)
        val bounds = if (Build.VERSION.SDK_INT >= 35) boring?.drawingBoundingBox else null
        val boundsPolicy = if (Build.VERSION.SDK_INT >= 35) view.useBoundsForWidth.toString() else "unavailable"
        val diagnostic = "$metrics text=$expectedText viewWidth=${view.width} " +
            "compoundContent=$content advance=$advance desired=$desired line=$lineWidth " +
            "boringAdvance=${boring?.width} bounds=$bounds useBounds=$boundsPolicy " +
            "targetSdk=${view.context.applicationInfo.targetSdkVersion} sdk=${Build.VERSION.SDK_INT} " +
            "layout=${layout.javaClass.simpleName} paintWeight=${view.paint.typeface.weight} " +
            "textSize=${view.textSize} textScaleX=${view.textScaleX} spacing=${view.letterSpacing}"
        assertEquals("Exact padded width: $diagnostic", width, view.width)
        assertEquals("Sample must not wrap: $diagnostic", 1, layout.lineCount)
        assertEquals("No ellipsis: $diagnostic", 0, layout.getEllipsisCount(0))
        assertEquals("Full sample retained: $diagnostic", expectedText, view.text.toString())
        assertTrue("Paint advance fits: $diagnostic", advance <= content)
        assertTrue("Desired layout width fits: $diagnostic", desired <= content)
        assertTrue("Actual rendered line fits: $diagnostic", lineWidth <= content)
    }

    @Test fun emTrackedItalicTitleFitsPaddedMinimumAtBothFontScales() = main {
        for (fontScale in listOf(1f, 2f)) {
            val context = context(fontScale)
            val recipe = ZfmFileGridRecipe(
                titleStyle = NativeTextStyle(24f, weight = 500, letterSpacing = 1f,
                    fontFamily = "serif", italic = true),
            )
            assertTrue("Exercise width beyond the untracked recipe",
                recipe.minimumCellWidthPx(context) >
                    recipe.copy(titleStyle = recipe.titleStyle.copy(letterSpacing = 0f)).minimumCellWidthPx(context))
            assertRendererFits(context, recipe, paddingDp = 13)
        }
    }

    @Test fun spTrackingOverridesEmAndDetailTypographyResetsTheSharedPaint() = main {
        for (fontScale in listOf(1f, 2f)) {
            val context = context(fontScale)
            val title = NativeTextStyle(24f, letterSpacing = 1f, letterSpacingSp = 6f,
                fontFamily = "serif", italic = true)
            assertRendererFits(context, ZfmFileGridRecipe(titleStyle = title))
            // The detail wins the width calculation; leaked title tracking/typeface changes it.
            val detail = NativeTextStyle(48f, weight = 700, fontFamily = "monospace")
            assertRendererFits(context, ZfmFileGridRecipe(title, detail))
            assertRendererFits(context, ZfmFileGridRecipe(
                title.copy(letterSpacingSp = 0f),
                detail.copy(letterSpacing = .5f, letterSpacingSp = 3f, italic = true),
            ))
        }
    }

    @Test fun defaultRecipeKeepsPriorWidthAtBothFontScales() = main {
        for (fontScale in listOf(1f, 2f)) {
            val context = context(fontScale)
            val recipe = ZfmFileGridRecipe.Default
            // Freeze the previous untracked/default-font width contract independently.
            val density = Density(context)
            val fonts = createFontFamilyResolver(context)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            fun oldWidth(style: NativeTextStyle, text: String): Float {
                paint.typeface = fonts.resolve(FontFamily.system(style.fontFamily), FontWeight(style.weight)).value
                paint.textSize = with(density) { style.sizeSp.sp.toPx() }
                return paint.measureText(text)
            }
            val textWidth = maxOf(oldWidth(recipe.titleStyle, "Documents"),
                detailSamples.maxOf { oldWidth(recipe.detailStyle, it) })
            val scale = context.resources.displayMetrics.density
            val previous = maxOf((108 * scale).roundToInt(), ceil(textWidth).toInt() + 2 * (8 * scale).roundToInt())
            assertEquals(previous, recipe.minimumCellWidthPx(context))
            assertRendererFits(context, recipe)
        }
    }

    @Test @SdkSuppress(minSdkVersion = 31)
    fun configurationWeightAdjustmentMatchesNativeText() = main {
        val ordinary = context(1f)
        val adjusted = context(1f, weightAdjustment = 300)
        val style = NativeTextStyle(48f, weight = 400, letterSpacing = .2f,
            fontFamily = "sans-serif", italic = true)
        fun title(context: Context) = ZfmFilenameText(context,
            ZfmTheme.resolve(context, dark = false).palette, style)
        val normalTitle = title(ordinary)
        val adjustedTitle = title(adjusted)
        val diagnostic = "config=${adjusted.resources.configuration.fontWeightAdjustment} " +
            "original=${adjustedTitle.typeface.weight} paint=${adjustedTitle.paint.typeface.weight} " +
            "ordinaryAdvance=${normalTitle.paint.measureText("Documents")} " +
            "adjustedAdvance=${adjustedTitle.paint.measureText("Documents")}"
        assertEquals("Exercise the requested configuration: $diagnostic", 300,
            adjusted.resources.configuration.fontWeightAdjustment)
        assertEquals(400, normalTitle.typeface.weight)
        assertEquals("TextView getter retains the original face: $diagnostic", 400, adjustedTitle.typeface.weight)
        assertEquals("Ordinary renderer weight: $diagnostic", 400, normalTitle.paint.typeface.weight)
        assertEquals("Exercise the adjusted renderer weight: $diagnostic", 700, adjustedTitle.paint.typeface.weight)
        assertTrue("The chosen font must expose the metric regression: $diagnostic",
            adjustedTitle.paint.measureText("Documents") != normalTitle.paint.measureText("Documents"))
        assertRendererFits(adjusted, ZfmFileGridRecipe(titleStyle = style))
        assertRendererFits(adjusted, ZfmFileGridRecipe.Default)
    }

    @Test fun normalGridReservesCaptionLinesAndAlignsMetadataAtBothFontScales() = main {
        for (fontScale in listOf(1f, 2f)) for (rtl in listOf(false, true)) {
            val context = context(fontScale)
            val theme = ZfmTheme.resolve(context, dark = false)
            val recipe = theme.fileGrid
            for (width in listOf(120, 220)) {
                fun caption(name: String): Pair<ZfmFilenameText, NativeText> {
                    val title = ZfmFilenameText(context, theme.palette, recipe.titleStyle).apply {
                        gravity = Gravity.END or Gravity.CENTER_VERTICAL
                        bindName(name, directory = false)
                        recipe.bindCompactFilename(this, name, compact = false)
                    }
                    val detail = NativeText(context, theme.palette, recipe.detailStyle).apply {
                        text = "2.0 MiB"
                        setPadding(0, (recipe.metadataGapDp * resources.displayMetrics.density).roundToInt(), 0, 0)
                    }
                    val column = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                        addView(title, LinearLayout.LayoutParams(-1, -2))
                        addView(detail, LinearLayout.LayoutParams(-1, -2))
                    }
                    column.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                    column.layout(0, 0, column.measuredWidth, column.measuredHeight)
                    assertEquals(Gravity.TOP, title.gravity and Gravity.VERTICAL_GRAVITY_MASK)
                    assertEquals(Gravity.END, title.gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK)
                    return title to detail
                }
                val (short, shortDetail) = caption("a.png")
                val (long, longDetail) = caption("gallery_heal_" + "edited_".repeat(12) + "final.png")
                assertEquals("Short names stay natural text, without a synthetic blank line", "a.png", short.text.toString())
                assertEquals(1, checkNotNull(short.layout).lineCount)
                assertEquals(2, checkNotNull(long.layout).lineCount)
                assertEquals("The caption slot uses the current typography for both names", short.height, long.height)
                assertEquals("Metadata shares a baseline within the row",
                    shortDetail.top + shortDetail.baseline, longDetail.top + longDetail.baseline)
                assertEquals(short.textSize, long.textSize, 0f)
            }
        }
    }

    @Test fun compactCaptionKeepsNaturalHeightCreditAndReturnsToReservedGrid() = main {
        for (fontScale in listOf(1f, 2f)) {
            val context = context(fontScale)
            val theme = ZfmTheme.resolve(context, dark = false)
            val recipe = theme.fileGrid
            val width = 220
            val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            for (name in listOf("a.png", "gallery_heal_" + "edited_".repeat(12) + "final.png")) {
                val title = ZfmFilenameText(context, theme.palette, recipe.titleStyle).apply {
                    layoutParams = ViewGroup.LayoutParams(-1, -2)
                    bindName(name, directory = false)
                }
                recipe.bindCompactFilename(title, name, compact = false)
                title.measure(widthSpec, heightSpec)
                val normalHeight = title.measuredHeight
                val textSize = title.textSize
                recipe.bindCompactFilename(title, name, compact = true)
                title.measure(widthSpec, heightSpec)
                val oneLineHeight = title.measuredHeight
                val preview = ZfmFilePreview(context, theme, ColorDrawable()).apply {
                    bindCompactCaption(true, title, name)
                }
                val image = preview.getChildAt(0)
                preview.measure(widthSpec, heightSpec)
                title.measure(widthSpec, heightSpec)
                assertEquals("Extra caption height is paid entirely by the preview",
                    recipe.previewHeightPx(width, compact = true) + oneLineHeight,
                    preview.measuredHeight + title.measuredHeight)
                if (name == "a.png") assertEquals("A short compact caption spends no blank-line credit",
                    oneLineHeight, title.measuredHeight)
                preview.bindCompactCaption(false, title, name)
                preview.measure(widthSpec, heightSpec)
                title.measure(widthSpec, heightSpec)
                assertEquals(normalHeight, title.measuredHeight)
                assertEquals(width, preview.measuredHeight)
                assertEquals(textSize, title.textSize, 0f)
                preview.bindCompactCaption(true, title, name)
                val fixedHeight = recipe.previewHeightPx(width, compact = true)
                preview.measure(widthSpec, View.MeasureSpec.makeMeasureSpec(fixedHeight, View.MeasureSpec.EXACTLY))
                title.measure(widthSpec, heightSpec)
                assertEquals(fixedHeight, preview.measuredHeight)
                assertEquals("An exact preview height cannot pay for a second caption line",
                    oneLineHeight, title.measuredHeight)
                assertEquals(1, checkNotNull(title.layout).lineCount)
                assertSame("Presentation changes retain the thumbnail View", image, preview.getChildAt(0))
            }
        }
    }
}
