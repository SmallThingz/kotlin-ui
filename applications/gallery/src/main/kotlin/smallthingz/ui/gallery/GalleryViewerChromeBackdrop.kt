package smallthingz.ui.gallery

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import smallthingz.ui.geometry.Rect

/** One viewer's immutable layout snapshot. No view, listener or shared drawable state is retained. */
class GalleryViewerChromeBackdrop(
    private val width: Int,
    private val height: Int,
    private val statusBottom: Int,
    groups: List<Rect>,
    notices: List<Rect>,
    private val color: Int,
    private val radiusPx: Float,
) : Drawable() {
    private val groups = groups.toList()
    private val notices = notices.toList()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@GalleryViewerChromeBackdrop.color }
    private var drawableAlpha = 255
    private val path = Path().apply {
        require(width > 0 && height > 0 && statusBottom in 0..height)
        require(radiusPx.isFinite() && radiusPx >= 0f)
        fillType = Path.FillType.WINDING
        if (statusBottom > 0) addRect(0f, 0f, width.toFloat(), statusBottom.toFloat(), Path.Direction.CW)
        fun checked(rect: Rect) {
            require(rect.isFinite && !rect.isEmpty && rect.left >= 0f && rect.top >= 0f &&
                rect.right <= width && rect.bottom <= height)
        }
        // Duplicate contours can change Android's antialiased edge coverage even
        // with one drawPath call. Collapse repeated entries before adding their outlines.
        this@GalleryViewerChromeBackdrop.groups.distinct().forEach {
            checked(it)
            addRoundRect(it.left, it.top, it.right, it.bottom, radiusPx, radiusPx, Path.Direction.CW)
        }
        this@GalleryViewerChromeBackdrop.notices.distinct().forEach {
            checked(it)
            addRect(it.left, it.top, it.right, it.bottom, Path.Direction.CW)
        }
    }

    fun matches(width: Int, height: Int, statusBottom: Int, groups: List<Rect>, notices: List<Rect>,
                color: Int, radiusPx: Float): Boolean =
        this.width == width && this.height == height && this.statusBottom == statusBottom &&
            this.groups == groups && this.notices == notices && this.color == color && this.radiusPx == radiusPx

    override fun draw(canvas: Canvas) {
        // An obsolete snapshot must not expose controls while their next layout is pending.
        if (bounds.width() != width || bounds.height() != height) {
            canvas.drawRect(bounds, paint)
            return
        }
        val save = canvas.save()
        try {
            canvas.clipRect(bounds)
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            // Same-direction winding contours, one paint application: intersections do not darken.
            canvas.drawPath(path, paint)
        } finally { canvas.restoreToCount(save) }
    }

    override fun setAlpha(alpha: Int) {
        val next = alpha.coerceIn(0, 255)
        if (drawableAlpha == next) return
        drawableAlpha = next
        paint.alpha = (Color.alpha(color) * next + 127) / 255
        invalidateSelf()
    }
    override fun getAlpha(): Int = drawableAlpha
    override fun setColorFilter(colorFilter: ColorFilter?) {
        if (paint.colorFilter === colorFilter) return
        paint.colorFilter = colorFilter
        invalidateSelf()
    }
    override fun getColorFilter(): ColorFilter? = paint.colorFilter
    @Deprecated("Deprecated in Drawable")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
