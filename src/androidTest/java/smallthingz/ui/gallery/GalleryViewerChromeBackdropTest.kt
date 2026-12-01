package smallthingz.ui.gallery

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect as AndroidRect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.core.graphics.ColorUtils
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import smallthingz.ui.geometry.Rect

@RunWith(AndroidJUnit4::class)
class GalleryViewerChromeBackdropTest {
    private val color = 0xda101719.toInt()
    private fun pixels(draw: (Canvas) -> Unit): IntArray {
        val bitmap = Bitmap.createBitmap(120, 100, Bitmap.Config.ARGB_8888)
        return try {
            draw(Canvas(bitmap))
            IntArray(120 * 100).also { bitmap.getPixels(it, 0, 120, 0, 0, 120, 100) }
        } finally { bitmap.recycle() }
    }
    private fun render(drawable: GalleryViewerChromeBackdrop): IntArray = pixels {
        drawable.setBounds(0, 0, 120, 100)
        drawable.draw(it)
    }
    private fun backdrop(groups: List<Rect>, notices: List<Rect> = emptyList(), status: Int = 10) =
        GalleryViewerChromeBackdrop(120, 100, status, groups, notices, color, 12f)

    @Test fun intersectingStatusGroupsAndNoticeHaveSingleCoverage() {
        val actual = render(backdrop(listOf(Rect(10f, 0f, 70f, 70f), Rect(45f, 25f, 110f, 85f)),
            listOf(Rect(0f, 60f, 120f, 100f))))
        val reference = pixels { it.drawColor(color) }
        // Status/group, group/group and group/notice intersections all retain the same paint alpha.
        for ((x, y) in listOf(30 to 5, 55 to 40, 55 to 65, 115 to 90)) {
            assertEquals(reference[y * 120 + x], actual[y * 120 + x])
        }
        assertEquals(Color.TRANSPARENT, actual[35 * 120])
    }

    @Test fun duplicateRoundedContoursMatchEveryAntialiasedPixelOfSingleContour() {
        val rect = Rect(12f, 20f, 100f, 85f)
        val one = render(backdrop(listOf(rect), status = 0))
        assertArrayEquals(one, render(backdrop(listOf(rect, rect, rect), status = 0)))
        assertTrue(one.any { Color.alpha(it) in 1 until Color.alpha(color) })
        assertEquals(0, one[20 * 120 + 12])
    }

    @Test fun copiedGeometryAndDrawableAlphaAreOwnedPerInstance() {
        val source = mutableListOf(Rect(12f, 20f, 100f, 85f))
        val first = backdrop(source)
        val second = backdrop(source)
        val original = render(first)
        source.clear()
        assertArrayEquals(original, render(first))
        first.alpha = 128
        val expected = pixels {
            it.drawRect(0f, 0f, 120f, 100f, Paint().apply {
                this.color = this@GalleryViewerChromeBackdropTest.color
                alpha = (Color.alpha(color) * 128 + 127) / 255
            })
        }
        assertEquals(expected[50 * 120 + 50], render(first)[50 * 120 + 50])
        assertArrayEquals(original, render(second))
        assertNull(first.constantState)
        assertFalse(first.getPadding(AndroidRect()))
        assertEquals(-1, first.intrinsicWidth)
        assertEquals(-1, first.intrinsicHeight)
        first.alpha = 255
        assertArrayEquals(original, render(first))
    }

    @Test fun changedBoundsUseSolidContrastFallbackAndGeometryMatchIsExact() {
        val groups = listOf(Rect(12f, 20f, 100f, 85f))
        val drawable = backdrop(groups)
        assertTrue(drawable.matches(120, 100, 10, groups, emptyList(), color, 12f))
        assertFalse(drawable.matches(120, 100, 11, groups, emptyList(), color, 12f))
        val actual = pixels { drawable.setBounds(0, 0, 119, 100); drawable.draw(it) }
        val expected = pixels { it.drawRect(0f, 0f, 119f, 100f, Paint().apply { this.color = this@GalleryViewerChromeBackdropTest.color }) }
        assertArrayEquals(expected, actual)
    }

    @Test fun whiteAndBusyPhotosKeepExistingContrastInsideBackedTextAndRevealGaps() {
        val palette = GalleryDesign.palette(InstrumentationRegistry.getInstrumentation().targetContext, dark = true)
        val group = Rect(20f, 20f, 100f, 80f)
        for (busy in listOf(false, true)) {
            fun photo(canvas: Canvas) {
                canvas.drawColor(Color.WHITE)
                if (busy) {
                    val paint = Paint()
                    val colors = intArrayOf(Color.BLACK, Color.RED, Color.GREEN, Color.BLUE, Color.WHITE)
                    for (y in 0 until 100 step 4) for (x in 0 until 120 step 4) {
                        paint.color = colors[(x / 4 + y / 4) % colors.size]
                        canvas.drawRect(x.toFloat(), y.toFloat(), (x + 4).toFloat(), (y + 4).toFloat(), paint)
                    }
                }
            }
            val original = pixels(::photo)
            val flat = pixels { photo(it); it.drawColor(color) }
            val grouped = pixels {
                photo(it)
                backdrop(listOf(group)).apply { setBounds(0, 0, 120, 100); draw(it) }
            }
            for (y in 32 until 68) for (x in 32 until 88) {
                val i = y * 120 + x
                assertEquals("Backed text keeps the exact former composite", flat[i], grouped[i])
                for (ink in listOf(palette.ink, palette.muted))
                    assertTrue("Shared text must remain readable over white and busy source pixels",
                        ColorUtils.calculateContrast(ink, grouped[i]) >= 4.5)
            }
            for (y in 20 until 80) for (x in 0 until 8)
                assertEquals("Unoccupied gaps reveal the original pixels", original[y * 120 + x], grouped[y * 120 + x])
        }
    }

    @Test fun invalidGeometryCannotBecomeAPartialBacking() {
        for (rect in listOf(Rect(Float.NaN, 0f, 1f, 1f), Rect(0f, 0f, Float.POSITIVE_INFINITY, 1f),
            Rect(2f, 0f, 2f, 1f), Rect(-1f, 0f, 1f, 1f), Rect(0f, 0f, 121f, 1f))) {
            for (notice in listOf(false, true)) {
                try {
                    if (notice) backdrop(emptyList(), listOf(rect)) else backdrop(listOf(rect))
                    fail("Invalid geometry must be refused")
                } catch (_: IllegalArgumentException) { }
            }
        }
    }
}
