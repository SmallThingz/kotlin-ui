package smallthingz.ui.zfm

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.text.Layout
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import smallthingz.ui.components.NativeForeground
import smallthingz.ui.components.NativeSurface
import smallthingz.ui.components.nativeActionSpinner
import java.lang.ref.WeakReference
import kotlin.math.min
import kotlin.math.roundToInt

/** Presentation only: the host owns thumbnail admission, invalidation and bitmap lifetime. */
class ZfmFilePreview(
    context: Context,
    private val theme: ZfmTheme,
    private val fallback: Drawable,
) : NativeSurface(context, theme.cardStyle()) {
    private val recipe = theme.fileGrid
    private val fallbackTint = ColorStateList.valueOf(theme.muted)
    private var pendingIndicator: View? = null
    private var hasBitmap = false
    private var compact = false
    private var compactCaption: ZfmFilenameText? = null
    private var compactCaptionName = ""
    private data class CaptionMeasurement(val width: Int, val heightSpec: Int,
        val previewHeight: Int, val layout: WeakReference<Layout>, val credit: Int)
    private var captionMeasurement: CaptionMeasurement? = null
    private val image = ImageView(context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
        isFocusable = false
    }

    init {
        theme.bindCard(this)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        isClickable = false
        isFocusable = false
        addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        showFallback()
    }

    /** Opt-in geometry only; the existing constructor keeps the default square presentation. */
    fun bindCompact(value: Boolean) {
        if (compact == value && compactCaption == null) return
        compactCaption?.let { recipe.bindCompactFilename(it, compactCaptionName, value) }
        compactCaption = null
        captionMeasurement = null
        compact = value
        fitBitmapToPresentation()
        requestLayout()
    }

    /** Same-owner caption and preview must have the same inner width; no child is moved. */
    fun bindCompactCaption(value: Boolean, caption: ZfmFilenameText, name: String) {
        if (compact == value && compactCaption === caption && compactCaptionName == name) return
        compact = value
        fitBitmapToPresentation()
        compactCaption = caption
        compactCaptionName = name
        captionMeasurement = null
        recipe.bindCompactFilename(caption, name, value)
        requestLayout()
    }

    /** Paint changes never change the slot, listeners or ownership of the supplied raster. */
    fun bindBitmap(bitmap: Bitmap) {
        clearPending()
        hasBitmap = true
        image.imageTintList = null
        fitBitmapToPresentation()
        image.setPadding(0, 0, 0, 0)
        image.setImageBitmap(bitmap)
    }

    private fun fitBitmapToPresentation() {
        if (hasBitmap) {
            // The shallow Search slot must retain identifying content in diagrams
            // and screenshots. Its measured slot and existing raster owner stay fixed.
            image.scaleType = if (compact) ImageView.ScaleType.FIT_CENTER
                else ImageView.ScaleType.CENTER_CROP
        }
    }

    /** Show progress for an active request when the host has no raster to keep displaying. */
    fun showPending() {
        if (hasBitmap || pendingIndicator != null) return
        val indicator = nativeActionSpinner(context, theme.accent).apply {
            NativeForeground.bindProgress(this, theme.palette)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isClickable = false
            isFocusable = false
        }
        image.visibility = View.INVISIBLE
        image.setImageDrawable(null)
        pendingIndicator = indicator
        val side = dp(24)
        addView(indicator, LayoutParams(side, side, Gravity.CENTER))
    }

    fun showFallback() {
        clearPending()
        hasBitmap = false
        image.imageTintList = fallbackTint
        image.scaleType = ImageView.ScaleType.FIT_CENTER
        image.setImageDrawable(fallback)
        fitFallback(measuredWidth, measuredHeight)
    }

    private fun clearPending() {
        val indicator = pendingIndicator ?: return
        removeView(indicator)
        pendingIndicator = null
        image.visibility = View.VISIBLE
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private val minimumFallbackSidePx get() = dp(32)

    private fun fitFallback(width: Int, height: Int) {
        if (hasBitmap || pendingIndicator != null) return
        val side = min(width, height).coerceAtLeast(0)
        val glyph = (side * 0.4f).roundToInt().coerceIn(minimumFallbackSidePx, dp(72)).coerceAtMost(side)
        val horizontal = (width - glyph).coerceAtLeast(0) / 2
        val vertical = (height - glyph).coerceAtLeast(0) / 2
        image.setPadding(horizontal, vertical, horizontal, vertical)
    }

    private fun captionHeightCredit(width: Int, previewHeight: Int, heightSpec: Int): Int {
        val caption = compactCaption ?: return 0
        val exactWidth = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        val naturalHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        caption.measure(exactWidth, naturalHeight)
        captionMeasurement?.let {
            if (it.width == width && it.heightSpec == heightSpec && it.previewHeight == previewHeight &&
                it.layout.get() === caption.layout) return it.credit
        }
        // Both measurements use this SAME shaped/fitted View, before its parent draws it.
        // Their difference includes font fallback, leading and padding, not a font-size proxy.
        recipe.bindCompactFilename(caption, compactCaptionName, true)
        caption.measure(exactWidth, naturalHeight)
        val singleLineHeight = caption.measuredHeight
        recipe.bindCompactFilename(caption, compactCaptionName, true, twoLineCompact = true)
        caption.measure(exactWidth, naturalHeight)
        val addedHeight = (caption.measuredHeight - singleLineHeight).coerceAtLeast(0)
        val paidHeight = previewHeight - addedHeight
        val floor = minimumFallbackSidePx.coerceAtMost(previewHeight)
        val credit = if (paidHeight >= floor && resolveSize(paidHeight, heightSpec) == paidHeight) {
            addedHeight
        } else {
            // An exact external height cannot pay a second line; keep the old presentation.
            recipe.bindCompactFilename(caption, compactCaptionName, true)
            caption.measure(exactWidth, naturalHeight)
            0
        }
        // Cache the chosen Layout, including a one-line fallback. A width/constraint or
        // actual typography/layout replacement reopens measurement; unchanged passes do not
        // alternate text modes or repeatedly rewrite a fitted filename.
        captionMeasurement = caption.layout?.let {
            CaptionMeasurement(width, heightSpec, previewHeight, WeakReference(it), credit)
        }
        return credit
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = resolveSize(dp(96), widthMeasureSpec)
        val baseHeight = resolveSize(recipe.previewHeightPx(width, compact), heightMeasureSpec)
        val credit = if (compact) captionHeightCredit(width, baseHeight, heightMeasureSpec) else 0
        val height = baseHeight - credit
        fitFallback(width, height)
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }
}
