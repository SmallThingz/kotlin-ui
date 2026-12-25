package smallthingz.ui.zfm

import android.content.Context
import android.graphics.Paint
import android.os.Build
import android.text.BoringLayout
import android.text.Layout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import smallthingz.ui.components.NativeTextStyle
import smallthingz.ui.text.font.FontFamily
import smallthingz.ui.text.font.FontStyle
import smallthingz.ui.text.font.FontWeight
import smallthingz.ui.text.font.createFontFamilyResolver
import smallthingz.ui.unit.Density
import smallthingz.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Shared filename/metadata hierarchy for grid rendering and adaptive width measurement. */
data class ZfmFileGridRecipe(
    val titleStyle: NativeTextStyle = NativeTextStyle(12f, weight = 500),
    val detailStyle: NativeTextStyle = NativeTextStyle(11f),
    val metadataGapDp: Int = 4,
) {
    init { require(metadataGapDp >= 0) }

    /** Category Search keeps this geometry while its keyboard opens and closes. */
    fun compactMediaSearch(landscape: Boolean, fontScale: Float): Boolean =
        landscape && fontScale.isFinite() && fontScale > 0f && fontScale <= 1.15f

    val compactVerticalPaddingDp: Int get() = 2
    val compactLabelGapDp: Int get() = 3
    val compactMetadataGapDp: Int get() = minOf(metadataGapDp, 1)

    /** The width remains the thumbnail request bound; only its presentation height changes. */
    fun previewHeightPx(width: Int, compact: Boolean): Int {
        require(width >= 0)
        return if (compact) ((width.toLong() * 9 + 8) / 16).toInt() else width
    }

    /** Normal grid captions reserve two font-scaled lines; compact captions grow only when paid. */
    fun bindCompactFilename(label: ZfmFilenameText, name: String, compact: Boolean) {
        bindCompactFilename(label, name, compact, twoLineCompact = false)
    }

    /** Keep natural wrapping for the preview's measured two-line height-credit probe. */
    fun bindCompactFilename(label: ZfmFilenameText, name: String, compact: Boolean,
        twoLineCompact: Boolean) {
        val singleLine = compact && !twoLineCompact
        label.setSingleLine(singleLine)
        label.minLines = if (compact) 1 else 2
        label.maxLines = if (singleLine) 1 else 2
        // Start at the same caption baseline without replacing horizontal/bidi alignment.
        label.gravity = (label.gravity and Gravity.VERTICAL_GRAVITY_MASK.inv()) or Gravity.TOP
        label.ellipsize = if (singleLine) TextUtils.TruncateAt.MIDDLE else TextUtils.TruncateAt.END
        // The previous two-line fit may contain a synthetic newline or ellipsis.
        // The owner has already bound this SAME raw name through bindName.
        if (!TextUtils.equals(label.text, name)) label.text = name
        label.requestLayout()
    }

    /** Cache per configuration; callers subtract their own viewport insets before choosing spans. */
    fun minimumCellWidthPx(context: Context, horizontalPaddingDp: Int = 8): Int {
        require(horizontalPaddingDp >= 0)
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
        val compactWidth = dp(108)
        val density = Density(context)
        val fonts = createFontFamilyResolver(context)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        val boringMetrics = BoringLayout.Metrics()
        fun useTypography(style: NativeTextStyle) {
            // Keep configuration weight adjustment and match NativeText's italic/tracking.
            paint.typeface = fonts.resolve(FontFamily.system(style.fontFamily), FontWeight(style.weight),
                if (style.italic) FontStyle.Italic else FontStyle.Normal).value
            paint.textSize = with(density) { style.sizeSp.sp.toPx() }
            paint.letterSpacing = style.letterSpacingSp?.let {
                val emWidth = paint.textSize * paint.textScaleX
                if (emWidth.isFinite() && emWidth != 0f) with(density) { it.sp.toPx() } / emWidth else 0f
            } ?: style.letterSpacing
        }
        fun sampleWidth(text: String): Float {
            val metrics = BoringLayout.isBoring(text, paint, boringMetrics)
                ?: return Layout.getDesiredWidth(text, paint)
            if (Build.VERSION.SDK_INT >= 35) {
                // Match bounds-aware TextView's intrinsic width, including negative left ink.
                val bounds = metrics.drawingBoundingBox
                return maxOf(bounds.right, metrics.width.toFloat()) - minOf(bounds.left, 0f)
            }
            return metrics.width.toFloat()
        }
        useTypography(titleStyle)
        // Fit a usual folder name and keep a size or status word intact on its own line.
        val nameWidth = sampleWidth("Documents")
        useTypography(detailStyle)
        val textWidth = maxOf(nameWidth, sampleWidth("1023 MiB"), sampleWidth("99.9 MiB"),
            sampleWidth("incomplete"), sampleWidth("unavailable"))
        return maxOf(compactWidth, ceil(textWidth).toInt() + 2 * dp(horizontalPaddingDp))
    }

    companion object {
        val Default = ZfmFileGridRecipe()
    }
}
