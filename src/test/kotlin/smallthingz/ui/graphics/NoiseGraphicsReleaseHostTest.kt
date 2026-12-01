package smallthingz.ui.graphics

import android.app.Activity
import android.app.Dialog
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RenderNode
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EdgeEffect
import android.widget.FrameLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import smallthingz.ui.components.CachedPathIconDrawable
import smallthingz.ui.components.NativeBufferSegmentStyle
import smallthingz.ui.components.NativeCaptureControlSurface
import smallthingz.ui.components.NativeCaptureControlsStyle
import smallthingz.ui.components.NativeColorScheme
import smallthingz.ui.components.NativeDecorativeIconView
import smallthingz.ui.components.NativeModalWindowRuntime
import smallthingz.ui.components.NativeTopBarAction
import smallthingz.ui.components.blob.NativeAudioBlobIcons
import smallthingz.ui.input.phase.NativeViewPointerHitLayout
import smallthingz.ui.reverb.ReverbEnvironment
import smallthingz.ui.reverb.ReverbGlyphView
import smallthingz.ui.reverb.ReverbIcon
import smallthingz.ui.reverb.ReverbIconDrawable
import smallthingz.ui.reverb.SpringFineSeekEnvironment
import smallthingz.ui.reverb.createReverbSpringFineSeekView
import smallthingz.ui.reverb.home.ReverbHomeControls
import smallthingz.ui.reverb.home.createHomeBlobReadout
import smallthingz.ui.text.font.createFontFamilyResolver
import smallthingz.ui.common.NativeHorizontalOverscroll
import smallthingz.ui.reverb.onboarding.NativeOnboardingPager
import smallthingz.ui.reverb.onboarding.NativeOnboardingPlacedPagerViewport
import smallthingz.ui.scroll.NativeAxisOverscroll
import smallthingz.ui.scroll.NativeOverscrollSource
import smallthingz.ui.scroll.NativeSourceRecyclerView
import smallthingz.ui.scroll.NativeVerticalNestedHost
import smallthingz.ui.scroll.NativeVerticalOverscroll
import smallthingz.ui.scroll.NativeVerticalScrollSource
import smallthingz.ui.scroll.NativeVerticalScrollState
import smallthingz.ui.scroll.NativeVerticalViewport
import smallthingz.ui.unit.Density

/** Real production holders and native graphics; no injected release callback or cache model. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NoiseGraphicsReleaseHostTest {
    // Robolectric's default ShadowEdgeEffect always selects "disabled". Select the API 35
    // stretch behavior so the framework implements the pull, distance and display-list recording.
    @Implements(EdgeEffect::class)
    class StretchBehavior {
        @Implementation
        protected fun getCurrentEdgeEffectBehavior(): Int = 1 // TYPE_STRETCH
    }

    @Test
    @Config(shadows = [StretchBehavior::class])
    fun hiddenWindowReleasesStretchAndResumeRecordsFreshContent() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val runtime = NativeModalWindowRuntime(activity)
        val density = Density(1f)
        val root = FrameLayout(activity)
        val library = NativeSourceRecyclerView(activity)
        val libraryEdge = NativeVerticalOverscroll(activity, density, Color.GRAY, library::invalidate)
        library.sourceOverscroll = libraryEdge
        val vertical = NativeVerticalViewport(activity, NativeVerticalScrollState(), density,
            runtime.frames, runtime.scope, object : NativeVerticalNestedHost {
                override fun preScroll(availableY: Float, source: NativeVerticalScrollSource) = 0f
                override fun postScroll(consumedY: Float, availableY: Float, source: NativeVerticalScrollSource) = 0f
                override suspend fun preFling(availableY: Float) = 0f
                override suspend fun postFling(consumedY: Float, availableY: Float) = 0f
            })
        vertical.addView(View(activity))
        val horizontalEdge = NativeHorizontalOverscroll(activity, density, Color.GRAY, root::invalidate)
        val pager = NativeOnboardingPlacedPagerViewport(activity, NativeOnboardingPager(runtime.scope, density),
            density, List(3) { View(activity) }, horizontalEdge, runtime.frames, runtime.scope) {}
        val hosts = listOf(library to libraryEdge, vertical to (field(vertical, "overscroll") as NativeAxisOverscroll),
            pager to horizontalEdge)
        fun node(owner: NativeAxisOverscroll): RenderNode? =
            field(owner, "stretchRenderer")?.let { field(it, "node") as RenderNode }

        val dialog = Dialog(activity)
        try {
            hosts.forEach { (host, _) -> root.addView(host) }
            activity.setContentView(root)
            size(root, 120, 160)
            fun record(color: Int) = hosts.map { (host, owner) ->
                owner.measured(host.width, host.height)
                owner.scroll(24f, NativeOverscrollSource.USER_INPUT) { 0f }
                assertTrue("platform stretch on ${host.javaClass.simpleName}", owner.isInProgress)
                val frame = RenderNode("host frame")
                val canvas = frame.beginRecording(host.width, host.height)
                try {
                    // Recycler and pager wrap their entire draw; the vertical viewport wraps
                    // dispatchDraw, so its marker belongs on the scrolled child.
                    val content = if (host === vertical) vertical.getChildAt(0) else host
                    var drawnColor: Int? = null
                    content.foreground = object : ColorDrawable(color) {
                        override fun draw(target: Canvas) {
                            assertTrue(target.isHardwareAccelerated)
                            assertNotSame(canvas, target)
                            super.draw(target)
                            drawnColor = getColor()
                        }
                    }
                    host.draw(canvas)
                    assertEquals("fresh content on ${host.javaClass.simpleName}", color, drawnColor)
                    val recorded = checkNotNull(node(owner))
                    assertTrue(recorded.hasDisplayList())
                    recorded
                } finally {
                    frame.endRecording()
                    frame.discardDisplayList()
                }
            }
            val original = record(Color.RED)
            dialog.show()
            controller.windowFocusChanged(false).pause()
            assertTrue(dialog.isShowing)
            hosts.forEachIndexed { i, (_, owner) -> assertSame(original[i], node(owner)) }
            dialog.dismiss()
            controller.stop()
            root.dispatchWindowVisibilityChanged(View.GONE)
            hosts.forEachIndexed { i, (host, owner) ->
                assertNull("hidden ${host.javaClass.simpleName} retained its renderer", node(owner))
                assertFalse(original[i].hasDisplayList())
            }
            controller.restart().start().resume().visible()
            root.dispatchWindowVisibilityChanged(View.VISIBLE)
            hosts.forEach { (_, owner) -> assertNull(node(owner)) }
            record(Color.BLUE).forEachIndexed { i, fresh -> assertNotSame(original[i], fresh) }
        } finally {
            dialog.dismiss()
            controller.destroy()
            runtime.close()
        }
    }

    @Test fun releaseClearsEveryRetainedNoisePaintAndLazyDrawRestoresPhaseAndPixels() {
        NoiseTexture.releaseUiResources()
        try {
            NoiseTexture.prepare()
            val originalTile = awaitTile()
            assertEquals(1024, originalTile.width)
            assertEquals(1024, originalTile.height)
            assertEquals(Bitmap.Config.ARGB_8888, originalTile.config)
            val seeds = listOf(NoiseDrawable.SEED_BACKGROUND, NoiseDrawable.SEED_BACKGROUND,
                NoiseDrawable.SEED_TOP_BAR, 17)
            val owners = seeds.map { NoiseDrawable(Color.rgb(71, 83, 97), it) }.toMutableList()
            // A holder registered without grain must still be released after later activation.
            owners += NoiseDrawable(Color.rgb(71, 83, 97), null).apply { setGrainSeed(29) }
            val callbacks = owners.map { CounterCallback() }
            owners.forEachIndexed { index, owner ->
                owner.callback = callbacks[index]
                owner.setNoiseIntensity(.37f)
                owner.setBounds(0, 0, 64, 64)
            }
            val before = owners.map(::render)
            val phases = owners.map(::phase)
            val shaders = owners.map { checkNotNull(paint(it).shader) }
            assertSame(shaders[0], shaders[1])
            assertTrue("Actual grain must alter pixels", before[0].toSet().size > 1)
            val surfaceRanges = owners.map { it.paintedTextSurface }
            val beforeInvalidations = callbacks.map { it.invalidations }
            // Even an intensity-zero holder must drop an already-held shader.
            owners.last().setNoiseIntensity(0f)
            NoiseTexture.releaseUiResources()
            owners.forEachIndexed { index, owner ->
                assertNull(paint(owner).shader)
                assertTrue(callbacks[index].invalidations > beforeInvalidations[index])
            }
            assertNull(tile().valueOrNull())
            assertNull(field(NoiseTexture, "backgroundShader"))
            assertNull(field(NoiseTexture, "topBarShader"))
            assertFalse(originalTile.isRecycled)
            owners.last().setNoiseIntensity(.37f)
            // Demand resumes through the actual drawable, without a direct prepare() call.
            render(owners.first())
            val replacement = awaitTile()
            assertNotSame(originalTile, replacement)
            owners.forEachIndexed { index, owner ->
                assertArrayEquals(before[index], render(owner))
                assertArrayEquals(phases[index], phase(owner), 0f)
                assertNotSame(shaders[index], paint(owner).shader)
                assertEquals(surfaceRanges[index], owner.paintedTextSurface)
                assertEquals(94, paint(owner).alpha)
            }
            assertFalse(originalTile.isRecycled)
        } finally {
            NoiseTexture.releaseUiResources()
        }
    }

    @Test fun captureMaskReleasesOnHiddenWindowAndDetachAndRebuildsExactBorder() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        try {
            val root = FrameLayout(controller.get())
            controller.get().setContentView(root)
            val view = CaptureSurface(controller.get())
            root.addView(view, FrameLayout.LayoutParams(320, 180))
            size(view, 320, 180)
            assertTrue(view.isAttachedToWindow)
            val before = render(view)
            val original = checkNotNull(field(view, "bitmap") as Bitmap?)
            val count = view.borderMaskRasterizations
            assertTrue(count > 0)
            assertNotNull(field(view, "maskCanvas"))
            view.dispatchWindowVisibilityChanged(View.INVISIBLE)
            assertNull(field(view, "bitmap"))
            assertNull(field(view, "maskCanvas"))
            assertEquals(true, field(view, "borderGeometryDirty"))
            assertFalse(original.isRecycled)
            view.dispatchWindowVisibilityChanged(View.VISIBLE)
            assertArrayEquals(before, render(view))
            val replacement = checkNotNull(field(view, "bitmap") as Bitmap?)
            assertNotSame(original, replacement)
            assertEquals(count + 1, view.borderMaskRasterizations)
            render(view)
            assertEquals(count + 1, view.borderMaskRasterizations)
            root.removeView(view)
            assertFalse(view.isAttachedToWindow)
            assertNull(field(view, "bitmap"))
            assertNull(field(view, "maskCanvas"))
            assertFalse(replacement.isRecycled)
            root.addView(view, FrameLayout.LayoutParams(320, 180))
            size(view, 320, 180)
            assertArrayEquals(before, render(view))
            assertEquals(count + 2, view.borderMaskRasterizations)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun decorativeIconForwardsHiddenAndDetachAndRebuildsExactGlyph() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        try {
            val root = FrameLayout(controller.get())
            controller.get().setContentView(root)
            var rasterizations = 0
            val glyph = CachedPathIconDrawable(1f, Color.RED) { canvas, paint ->
                rasterizations++
                canvas.drawCircle(12f, 12f, 8f, paint)
            }
            val view = NativeDecorativeIconView(controller.get(), glyph, Color.RED)
            root.addView(view, FrameLayout.LayoutParams(48, 48))
            size(view, 48, 48)
            assertTrue(view.isAttachedToWindow)
            val before = render(view)
            assertTrue(before.any { Color.alpha(it) != 0 })
            val original = checkNotNull(field(glyph, "maskBitmap") as Bitmap?)
            assertEquals(1, rasterizations)
            view.visibility = View.INVISIBLE
            assertFalse(glyph.isVisible)
            assertNull(field(glyph, "maskBitmap"))
            assertNull(field(glyph, "maskCanvas"))
            assertFalse(original.isRecycled)
            view.visibility = View.VISIBLE
            assertTrue(glyph.isVisible)
            assertArrayEquals(before, render(view))
            assertEquals(2, rasterizations)
            val replacement = checkNotNull(field(glyph, "maskBitmap") as Bitmap?)
            assertNotSame(original, replacement)
            render(view)
            assertEquals(2, rasterizations)
            root.removeView(view)
            assertNull(field(glyph, "maskBitmap"))
            assertNull(field(glyph, "maskCanvas"))
            assertFalse(glyph.isVisible)
            assertFalse(replacement.isRecycled)
            root.addView(view, FrameLayout.LayoutParams(48, 48))
            size(view, 48, 48)
            assertTrue(glyph.isVisible)
            assertArrayEquals(before, render(view))
            assertEquals(3, rasterizations)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun fineSeekGlyphReleasesOnAncestorHideAndDetachAndRebuildsExactPixels() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val root = FrameLayout(activity)
            activity.setContentView(root)
            NativeModalWindowRuntime(activity).use { runtime ->
                val seek = createReverbSpringFineSeekView(activity, SpringFineSeekEnvironment(
                    NativeColorScheme.fallback(false), Density(1f), 8f, runtime.frames, runtime.scope,
                    root, { false },
                )) { if (it) "Pause" else "Play" }
                root.addView(seek)
                size(seek, 240, 120)
                val view = (seek.puckClickView as ViewGroup).getChildAt(0)
                val glyph = checkNotNull(field(view, "glyph")) as CachedPathIconDrawable
                fun mask() = field(glyph, "maskBitmap") as Bitmap?
                fun assertReleased(previous: Bitmap) {
                    assertNull(mask())
                    assertNull(field(glyph, "maskCanvas"))
                    assertFalse(previous.isRecycled)
                }

                assertTrue(view.isAttachedToWindow)
                val before = render(view)
                assertTrue(before.any { Color.alpha(it) != 0 })
                val original = checkNotNull(mask())
                assertNotNull(field(glyph, "maskCanvas"))

                root.visibility = View.INVISIBLE
                assertTrue(view.isAttachedToWindow)
                assertReleased(original)
                root.visibility = View.VISIBLE
                assertArrayEquals(before, render(view))
                val replacement = checkNotNull(mask())
                assertNotSame(original, replacement)

                root.removeView(seek)
                assertFalse(view.isAttachedToWindow)
                assertReleased(replacement)
                root.addView(seek)
                size(seek, 240, 120)
                assertTrue(view.isAttachedToWindow)
                assertArrayEquals(before, render(view))
                assertNotSame(replacement, checkNotNull(mask()))
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun toolbarGlyphReleasesOnAncestorHideAndDetachAndRestoresExactPixels() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val root = FrameLayout(activity)
            activity.setContentView(root)
            val parent = FrameLayout(activity)
            root.addView(parent)
            val tint = Color.rgb(27, 112, 147)
            val action = NativeTopBarAction(activity, 1f, { root }, "Settings", initialTint = tint)
            val glyph = ReverbIconDrawable(ReverbIcon.Settings, 1f, tint)
            action.setGlyph(glyph, tint)
            parent.addView(action)
            size(action, 48, 48)
            val leaf = action.visual
            fun mask() = field(glyph, "maskBitmap") as Bitmap?
            fun assertReleased(previous: Bitmap) {
                assertNull(mask())
                assertNull(field(glyph, "maskCanvas"))
                assertFalse(previous.isRecycled)
            }

            assertTrue(leaf.isAttachedToWindow && leaf.isShown)
            val pixels = render(leaf)
            assertTrue(tint in pixels)
            val original = checkNotNull(mask())
            assertArrayEquals(pixels, render(leaf))
            assertSame(original, mask())

            parent.visibility = View.INVISIBLE
            assertTrue(leaf.isAttachedToWindow)
            assertFalse(leaf.isShown)
            assertReleased(original)
            parent.visibility = View.VISIBLE
            assertNull(mask())
            assertArrayEquals(pixels, render(leaf))
            val restored = checkNotNull(mask())
            assertNotSame(original, restored)

            // Seed a mask while already hidden so detach must release it again.
            parent.visibility = View.INVISIBLE
            assertReleased(restored)
            assertArrayEquals(pixels, render(leaf))
            val hiddenMask = checkNotNull(mask())
            parent.removeView(action)
            assertFalse(leaf.isAttachedToWindow)
            assertReleased(hiddenMask)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun reverbGlyphReleasesOnAncestorHideAndDetachAndLazilyRestoresExactTint() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val root = FrameLayout(activity)
            activity.setContentView(root)
            val parent = FrameLayout(activity)
            root.addView(parent)
            val tint = Color.rgb(27, 112, 147)
            val view = ReverbGlyphView(activity, ReverbIcon.Add, tint)
            parent.addView(view, FrameLayout.LayoutParams(48, 40))
            size(view, 48, 40)
            assertTrue(view.isAttachedToWindow && view.isShown)

            val glyph = field(view, "glyph") as CachedPathIconDrawable
            fun mask() = field(glyph, "maskBitmap") as Bitmap?
            fun assertNoMask() {
                assertNull(mask())
                assertNull(field(glyph, "maskCanvas"))
            }

            assertNoMask()
            val pixelsBeforeHide = render(view)
            assertTrue("The actual glyph paints the requested opaque tint", tint in pixelsBeforeHide)
            assertTrue("The glyph leaves a transparent margin", pixelsBeforeHide.any { Color.alpha(it) == 0 })
            val original = checkNotNull(mask())
            assertNotNull(field(glyph, "maskCanvas"))

            parent.visibility = View.INVISIBLE
            assertEquals(View.VISIBLE, view.visibility)
            assertTrue(view.isAttachedToWindow)
            assertFalse(view.isShown)
            assertFalse(glyph.isVisible)
            assertNoMask()
            assertFalse(original.isRecycled)

            parent.visibility = View.VISIBLE
            assertTrue(view.isShown && glyph.isVisible)
            assertNoMask()
            assertArrayEquals(pixelsBeforeHide, render(view))
            val restored = checkNotNull(mask())
            assertNotSame(original, restored)

            val newTint = Color.rgb(181, 73, 44)
            view.setTintImmediately(newTint)
            val pixelsBeforeDetach = render(view)
            assertTrue("A retained glyph paints the updated tint", newTint in pixelsBeforeDetach)
            assertFalse(tint in pixelsBeforeDetach)
            assertSame("Tint-only redraws reuse the private mask", restored, mask())

            // Direct drawing is allowed while hidden. Seed a mask while the view
            // is already hidden so detach must release it without a visible-to-hidden transition.
            parent.visibility = View.INVISIBLE
            assertFalse(view.isShown)
            assertFalse(glyph.isVisible)
            assertNoMask()
            assertFalse(restored.isRecycled)
            assertArrayEquals(pixelsBeforeDetach, render(view))
            val hiddenMask = checkNotNull(mask())

            parent.removeView(view)
            assertFalse(view.isAttachedToWindow)
            assertFalse(glyph.isVisible)
            assertNoMask()
            assertFalse(hiddenMask.isRecycled)

            parent.visibility = View.VISIBLE
            parent.addView(view, FrameLayout.LayoutParams(48, 40))
            size(view, 48, 40)
            assertTrue(view.isAttachedToWindow && view.isShown && glyph.isVisible)
            assertNoMask()
            assertArrayEquals(pixelsBeforeDetach, render(view))
            val reattached = checkNotNull(mask())
            assertNotSame(hiddenMask, reattached)
            assertArrayEquals(pixelsBeforeDetach, render(view))
            assertSame(reattached, mask())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun homeControlAndBlobMasksReleaseAllWarmVariantsOnHideAndDetach() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val root = FrameLayout(activity)
            activity.setContentView(root)
            val parent = FrameLayout(activity)
            root.addView(parent)
            NativeModalWindowRuntime(activity).use { runtime ->
                val environment = ReverbEnvironment(Density(1f), createFontFamilyResolver(activity),
                    NativeColorScheme.fallback(false))
                val controls = ReverbHomeControls(activity, environment, { root }, runtime.scope, 0, 1)
                val readout = createHomeBlobReadout(activity, environment)
                parent.addView(controls)
                parent.addView(readout)
                size(controls, 320, 160)
                size(readout, 96, 72)

                val controlContent = controls.getChildAt(0) as ViewGroup
                assertEquals(6, controlContent.childCount)
                val controlGlyphs = (0 until controlContent.childCount).map { index ->
                    (controlContent.getChildAt(index) as ViewGroup).getChildAt(0)
                }
                val blobGlyph = readout.getChildAt(0)
                val variants = field(readout, "icons") as NativeAudioBlobIcons
                val blobDrawables = listOf(variants.ready, variants.active, variants.filled)
                val drawables = controlGlyphs.map { field(it, "drawable") as Drawable } + blobDrawables
                fun mask(drawable: Drawable) = field(drawable, "maskBitmap") as Bitmap?
                fun masks() = drawables.map { checkNotNull(mask(it)) }
                fun assertReleased(previous: List<Bitmap>) {
                    for (drawable in drawables) {
                        assertNull(mask(drawable))
                        assertNull(field(drawable, "maskCanvas"))
                    }
                    assertTrue(previous.none { it.isRecycled })
                }
                fun renderPoses(): List<IntArray> = controlGlyphs.map(::render) + blobDrawables.indices.map { pose ->
                    readout.bind(active = pose == 1, filled = pose == 2, primaryText = null,
                        secondaryText = null, contentAlpha = 1f)
                    assertSame(blobDrawables[pose], field(blobGlyph, "drawable"))
                    render(blobGlyph)
                }

                assertTrue(controls.isAttachedToWindow && readout.isShown)
                val reference = renderPoses()
                assertTrue(reference.all { pixels -> pixels.any { Color.alpha(it) != 0 } })
                val initial = masks()
                val repeated = renderPoses()
                reference.zip(repeated).forEach { (expected, actual) -> assertArrayEquals(expected, actual) }
                initial.zip(masks()).forEach { (before, after) -> assertSame(before, after) }

                parent.visibility = View.INVISIBLE
                assertTrue(readout.isAttachedToWindow)
                assertFalse(readout.isShown)
                assertTrue(drawables.none { it.isVisible })
                assertReleased(initial)

                parent.visibility = View.VISIBLE
                assertTrue(drawables.all { it.isVisible })
                assertReleased(initial) // Showing only re-enables the retained drawables.
                reference.zip(renderPoses()).forEach { (expected, actual) -> assertArrayEquals(expected, actual) }
                val restored = masks()
                initial.zip(restored).forEach { (before, after) -> assertNotSame(before, after) }

                // Seed actual masks while hidden so detach must retire them even without a hide transition.
                parent.visibility = View.INVISIBLE
                assertReleased(restored)
                renderPoses()
                val beforeDetach = masks()
                root.removeView(parent)
                assertFalse(controls.isAttachedToWindow)
                assertFalse(readout.isAttachedToWindow)
                assertReleased(beforeDetach)

                parent.visibility = View.VISIBLE
                root.addView(parent)
                assertTrue(drawables.all { it.isVisible })
                assertReleased(beforeDetach)
                reference.zip(renderPoses()).forEach { (expected, actual) -> assertArrayEquals(expected, actual) }
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private class CaptureSurface(context: Context) : NativeCaptureControlSurface(context) {
        init { bindSurface(NativeColorScheme.fallback(false), 1f,
            NativeCaptureControlsStyle.Default, NativeBufferSegmentStyle()) }
        override fun childHitLayouts(): List<NativeViewPointerHitLayout> = emptyList()
    }

    private class CounterCallback : Drawable.Callback {
        var invalidations = 0
        override fun invalidateDrawable(who: Drawable) { invalidations++ }
        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = Unit
        override fun unscheduleDrawable(who: Drawable, what: Runnable) = Unit
    }

    @Suppress("UNCHECKED_CAST")
    private fun tile() = field(NoiseTexture, "tile") as NoiseTileCache<Bitmap>

    private fun awaitTile(): Bitmap {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            tile().failureOrNull()?.let { throw AssertionError("Actual grain generation failed", it) }
            tile().valueOrNull()?.let { return it }
            Thread.sleep(1)
        }
        throw AssertionError("Actual grain generation did not finish within five seconds")
    }

    private fun paint(drawable: NoiseDrawable) = field(drawable, "noisePaint") as Paint
    private fun phase(drawable: NoiseDrawable): FloatArray {
        val matrix = Matrix()
        checkNotNull(paint(drawable).shader).getLocalMatrix(matrix)
        return FloatArray(9).also(matrix::getValues)
    }
    private fun field(owner: Any, name: String): Any? {
        var type: Class<*>? = owner.javaClass
        while (type != null) {
            val current = type
            try { return current.getDeclaredField(name).apply { isAccessible = true }.get(owner) }
            catch (_: NoSuchFieldException) { type = current.superclass }
        }
        error("Missing production field $name on ${owner.javaClass.name}")
    }
    private fun size(view: View, width: Int, height: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
    }
    private fun render(drawable: Drawable): IntArray = pixels(64, 64) { drawable.draw(it) }
    private fun render(view: View): IntArray = pixels(view.width, view.height) { view.draw(it) }
    private fun pixels(width: Int, height: Int, draw: (Canvas) -> Unit): IntArray {
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(image))
        return IntArray(width * height).also { image.getPixels(it, 0, width, 0, 0, width, height) }
    }
}
