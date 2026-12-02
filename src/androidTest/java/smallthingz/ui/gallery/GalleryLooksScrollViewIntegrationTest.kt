package smallthingz.ui.gallery

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import smallthingz.ui.components.NativeSurface
import smallthingz.ui.components.NativeMenuAccessibilityTestActivity
import smallthingz.ui.components.withRetiringTestActivity
import smallthingz.ui.components.NativeSurfaceStyle
import smallthingz.ui.controls.ControlPalette
import smallthingz.ui.controls.textSurfaceForeground
import smallthingz.ui.scroll.NativeScrollIndicatorStyle
import smallthingz.ui.scroll.horizontalContentGutterPx
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Presentation and owned-window listener checks; no media, global configuration or input injection. */
@RunWith(AndroidJUnit4::class)
class GalleryLooksScrollViewIntegrationTest {
    @Test fun gutterFollowsStyleAtFractionalDensitiesWithoutAccumulatingOrMovingContent() = main {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        for (dpi in listOf(180, 213, 420)) {
            val context = base.createConfigurationContext(Configuration(base.resources.configuration).apply { densityDpi = dpi })
            val palette = GalleryDesign.palette(context, false).pageControls.copy(surfacePreset = null)
            val f = Fixture(context, palette)
            f.scroll.setPadding(7, 3, 11, f.scroll.paddingBottom)
            f.place()
            f.scroll.scrollTo(120, 0)
            val offset = f.scroll.scrollX
            val styles = listOf(GalleryDesign.appearance.scrollIndicator,
                NativeScrollIndicatorStyle(5.5f, 3.25f, 31.5f), GalleryDesign.appearance.scrollIndicator)
            for (style in styles) repeat(2) {
                // Same palette: style/density measurement cannot hide behind palette equality.
                f.scroll.bindAppearance(palette, style)
                f.place()
                assertEquals(style.horizontalContentGutterPx(context.resources.displayMetrics.density), f.scroll.paddingBottom)
                assertEquals(7, f.scroll.paddingLeft)
                assertEquals(11, f.scroll.paddingRight)
                assertEquals(3, f.scroll.paddingTop)
                assertEquals(offset, f.scroll.scrollX)
                assertSame(f.scroll, f.child.parent)
                assertEquals(1, f.scroll.childCount)
                assertFalse(f.scroll.isHorizontalScrollBarEnabled)
                assertFalse(f.scroll.isVerticalScrollBarEnabled)
                assertTrue(f.scroll.clipIndicatorContentToBottomPadding)
                assertTrue(f.scroll.isHorizontalFadingEdgeEnabled)
                assertEquals((12 * context.resources.displayMetrics.density + .5f).toInt(),
                    f.scroll.horizontalFadingEdgeLength)
            }
        }
    }

    @Test fun overflowFadeChangesOnlyAvailableContentEdgesAndPreservesIndicatorGutter() = main {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (dark in listOf(false, true)) for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            val palette = GalleryDesign.palette(context, dark).pageControls.copy(surfacePreset = null)
            val f = Fixture(context, palette)
            f.scroll.layoutDirection = direction
            f.scroll.clipToPadding = false
            f.place()
            val width = f.scroll.width
            val range = f.child.width - width
            val fade = f.scroll.horizontalFadingEdgeLength
            assertTrue(fade > 0 && fade * 2 < width)
            for (offset in listOf(0, range / 2, range)) {
                f.scroll.scrollTo(offset, 0)
                assertEquals(offset, f.scroll.scrollX)
                f.scroll.isHorizontalFadingEdgeEnabled = false
                val plain = f.pixels()
                f.scroll.isHorizontalFadingEdgeEnabled = true
                val faded = f.pixels()
                val row = 20 * width
                assertEquals("Probe samples actual preset content", palette.accent, plain[row + width / 2])
                assertEquals("Left edge fades only with content remaining to the left", offset > 0,
                    (0 until fade).any { plain[row + it] != faded[row + it] })
                assertEquals("Right edge fades only with content remaining to the right", offset < range,
                    (width - fade until width).any { plain[row + it] != faded[row + it] })
                for (x in fade until width - fade) {
                    assertEquals("Interior content stays unchanged", plain[row + x], faded[row + x])
                }
                for (y in f.scroll.height - f.scroll.paddingBottom until f.scroll.height) {
                    for (x in 0 until width) {
                        assertEquals("Platform fade must not alter the indicator gutter",
                            plain[y * width + x], faded[y * width + x])
                    }
                }
                assertEquals(offset, f.scroll.scrollX)
                assertSame(f.scroll, f.child.parent)
            }
            f.child.layoutParams = f.child.layoutParams.apply { this.width = 20 }
            f.place()
            assertFalse(f.scroll.canScrollHorizontally(-1))
            assertFalse(f.scroll.canScrollHorizontally(1))
            f.scroll.isHorizontalFadingEdgeEnabled = false
            val fitting = f.pixels()
            f.scroll.isHorizontalFadingEdgeEnabled = true
            assertArrayEquals("Fitting content receives no fade", fitting, f.pixels())
        }
    }

    @Test fun indicatorUsesPaintedPanelAndProtectedGutterAndDisappearsWhenContentFits() = main {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (dark in listOf(false, true)) for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            val palette = GalleryDesign.palette(context, dark).pageControls.copy(surfacePreset = null)
            val f = Fixture(context, palette)
            f.scroll.layoutDirection = direction
            f.scroll.clipToPadding = false
            f.place()
            f.scroll.scrollTo(120, 0)
            val offset = f.scroll.scrollX
            val painted = f.pixels()
            f.child.visibility = View.INVISIBLE
            val withoutChild = f.pixels()
            val firstGutterRow = f.scroll.height - f.scroll.paddingBottom
            for (y in firstGutterRow until f.scroll.height) for (x in 0 until f.scroll.width) {
                assertEquals("Child overpaint must not enter the indicator gutter", withoutChild[y * 240 + x], painted[y * 240 + x])
            }
            val expectedInk = textSurfaceForeground(f.panel.paintedTextSurface, palette.muted)
            assertNotEquals("Fixture forces contrast against actual paint, not palette.surface", palette.muted, expectedInk)
            assertTrue(withoutChild.any { it == expectedInk })
            assertEquals(offset, f.scroll.scrollX)

            // Change the actual panel while retaining exactly the same indicator palette.
            f.panel.applyStyle(NativeSurfaceStyle(palette.surface, cornerRadiusDp = 0f))
            val rebound = f.pixels()
            assertTrue(rebound.any { it == textSurfaceForeground(f.panel.paintedTextSurface, palette.muted) })
            assertEquals(offset, f.scroll.scrollX)

            f.child.layoutParams = f.child.layoutParams.apply { width = 20 }
            f.place()
            assertFalse(f.scroll.canScrollHorizontally(-1))
            assertFalse(f.scroll.canScrollHorizontally(1))
            assertTrue("No thumb when content fits", f.pixels().all { it == f.panel.paintedFillColor })
            f.child.layoutParams = f.child.layoutParams.apply { width = 720 }
            f.place()
            assertTrue("Overflow restores the shared thumb", f.pixels().any { it != f.panel.paintedFillColor })
        }
    }

    @Test fun attachedUnderlayRefreshRetiresAndReattachesExactlyOneObserver() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = instrumentation.startActivitySync(Intent(instrumentation.context,
            NativeMenuAccessibilityTestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val attached = CountDownLatch(1)
        var panel: NativeSurface? = null
        var scroll: GalleryLooksScrollView? = null
        var samples = 0
        var invalidations = 0
        val attachment = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) { attached.countDown() }
            override fun onViewDetachedFromWindow(view: View) = Unit
        }
        withRetiringTestActivity(activity, root = { panel }, cleanup = {
            scroll?.removeOnAttachStateChangeListener(attachment)
            panel?.removeAllViews()
        }) {
            main {
                val palette = GalleryDesign.palette(activity, false).pageControls.copy(muted = Color.BLACK, surfacePreset = null)
                val ownedPanel = NativeSurface(activity, NativeSurfaceStyle(Color.WHITE, cornerRadiusDp = 0f))
                panel = ownedPanel
                val ownedScroll = object : GalleryLooksScrollView(activity, palette, {
                    samples++
                    ownedPanel.paintedTextSurface
                }) {
                    override fun invalidate() {
                        invalidations++
                        super.invalidate()
                    }
                }
                scroll = ownedScroll
                ownedScroll.addOnAttachStateChangeListener(attachment)
                ownedPanel.addView(ownedScroll, FrameLayout.LayoutParams(240, 100))
                activity.setContentView(ownedPanel)
            }
            assertTrue("Owned Looks viewport did not attach", attached.await(5, TimeUnit.SECONDS))
            main {
                val ownedPanel = checkNotNull(panel)
                val ownedScroll = checkNotNull(scroll)
                assertTrue(ownedScroll.isAttachedToWindow)
                val observer = ownedPanel.viewTreeObserver
                assertTrue(observer.isAlive)
                observer.dispatchOnPreDraw() // Seed the currently painted white underlay.
                // Snap this owned panel's local transition while hidden; its window stays attached.
                ownedPanel.visibility = View.INVISIBLE
                ownedPanel.applyStyle(NativeSurfaceStyle(Color.BLACK, cornerRadiusDp = 0f))
                ownedPanel.visibility = View.VISIBLE
                assertEquals(Color.BLACK, ownedPanel.paintedFillColor)
                samples = 0
                invalidations = 0
                observer.dispatchOnPreDraw() // Do not call draw(): it has its own underlay refresh.
                assertEquals("One attached observer must sample the changed panel", 1, samples)
                assertTrue("Changed underlay must invalidate the viewport", invalidations > 0)
                samples = 0
                invalidations = 0
                observer.dispatchOnPreDraw()
                assertEquals(1, samples)
                assertEquals("Unchanged underlay must not create a redraw loop", 0, invalidations)

                ownedPanel.removeView(ownedScroll)
                assertFalse(ownedScroll.isAttachedToWindow)
                assertTrue(observer.isAlive) // The parent window remains attached.
                samples = 0
                observer.dispatchOnPreDraw()
                assertEquals("Detached viewport must retire its old observer", 0, samples)

                ownedPanel.addView(ownedScroll, FrameLayout.LayoutParams(240, 100))
                assertTrue(ownedScroll.isAttachedToWindow)
                ownedPanel.visibility = View.INVISIBLE
                ownedPanel.applyStyle(NativeSurfaceStyle(Color.WHITE, cornerRadiusDp = 0f))
                ownedPanel.visibility = View.VISIBLE
                assertEquals(Color.WHITE, ownedPanel.paintedFillColor)
                samples = 0
                invalidations = 0
                ownedPanel.viewTreeObserver.dispatchOnPreDraw()
                assertEquals("Reattachment must register exactly one observer", 1, samples)
                assertTrue("Reattached viewport must observe the current panel", invalidations > 0)
            }
        }
    }

    private class Fixture(context: Context, palette: ControlPalette) {
        // Deliberately differ from palette.surface: the adapter must sample the actual panel.
        val panel = NativeSurface(context, NativeSurfaceStyle(palette.muted, cornerRadiusDp = 0f))
        val scroll = GalleryLooksScrollView(context, palette) { panel.paintedTextSurface }
        val child = object : View(context) {
            private val paint = Paint().apply { color = palette.accent }
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                // HorizontalScrollView supplies UNSPECIFIED width. Give this paint-only fixture
                // a desired width, including subsequent LayoutParams resize probes.
                setMeasuredDimension(resolveSize(layoutParams.width.coerceAtLeast(0), widthMeasureSpec), measuredHeight)
            }
            override fun onDraw(canvas: Canvas) {
                canvas.drawRect(0f, 0f, width.toFloat(), height + 100f, paint)
            }
        }
        init {
            scroll.addView(child, FrameLayout.LayoutParams(720, 80))
            panel.addView(scroll, FrameLayout.LayoutParams(240, 100))
        }
        fun place() {
            panel.measure(View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY))
            panel.layout(0, 0, 240, 100)
            assertEquals("Fixture viewport width", 240, scroll.width)
            assertEquals("Fixture child measured width", child.layoutParams.width, child.measuredWidth)
            assertEquals("Fixture child laid-out width", child.layoutParams.width, child.width)
            val expectedOverflow = child.layoutParams.width > scroll.width - scroll.paddingLeft - scroll.paddingRight
            assertEquals("Fixture must exercise the intended overflow/fit state", expectedOverflow,
                scroll.canScrollHorizontally(-1) || scroll.canScrollHorizontally(1))
        }
        fun pixels(): IntArray {
            val bitmap = Bitmap.createBitmap(240, 100, Bitmap.Config.ARGB_8888)
            return try {
                panel.draw(Canvas(bitmap))
                IntArray(240 * 100).also { bitmap.getPixels(it, 0, 240, 0, 0, 240, 100) }
            } finally { bitmap.recycle() }
        }
    }

    private fun main(block: () -> Unit) {
        var result: Result<Unit>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(block) }
        checkNotNull(result).getOrThrow()
    }
}
