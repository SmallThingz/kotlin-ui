package smallthingz.ui.components

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.animation.LinearInterpolator
import java.nio.file.Paths
import java.time.Duration
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowChoreographer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE, application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class NativeScreenTransitionTest {
    @Test fun transitionClassResourceComesFromExpectedHostClasses() {
        val expectedClasses = System.getProperty("nativeScreenTransition.expectedClasses") ?: return
        val type = NativeScreenTransition::class.java
        val resourcePath = type.name.replace('.', '/') + ".class"
        val resource = checkNotNull(type.getResource("/${resourcePath}"))
        assertEquals(
            Paths.get(expectedClasses).resolve(resourcePath).toRealPath(),
            Paths.get(resource.toURI()).toRealPath(),
        )
    }

    private class DequeueTarget(context: Context) : View(context) {
        private var posted: Runnable? = null

        override fun postOnAnimation(action: Runnable) {
            posted = action
        }

        // Model a callback the frame scheduler already removed from its queue for dispatch.
        fun dequeue(): Runnable = checkNotNull(posted).also { posted = null }
    }

    private fun withTransition(block: (DequeueTarget, NativeScreenTransition) -> Unit) =
        withTarget(::DequeueTarget, block)

    private fun <T : View> withTarget(createTarget: (Context) -> T, block: (T, NativeScreenTransition) -> Unit) {
        val previousFrameDelay = ShadowChoreographer.getFrameDelay()
        val previouslyPaused = ShadowChoreographer.isPaused()
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val target = createTarget(controller.get())
        val transition = NativeScreenTransition(target)
        val previousScale = ValueAnimator.getDurationScale()
        val setScale = ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType)
            .apply { isAccessible = true }
        try {
            controller.get().setContentView(target)
            controller.visible().windowFocusChanged(true)
            shadowOf(Looper.getMainLooper()).idle()
            ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
            ShadowChoreographer.setPaused(true)
            setScale.invoke(null, 1f)
            assertTrue(target.isAttachedToWindow && target.isShown)
            assertEquals(View.VISIBLE, target.windowVisibility)
            assertTrue(ValueAnimator.areAnimatorsEnabled())
            block(target, transition)
        } finally {
            try {
                transition.close()
                controller.pause().stop().destroy()
                shadowOf(Looper.getMainLooper()).idle()
            } finally {
                ShadowChoreographer.setFrameDelay(previousFrameDelay)
                ShadowChoreographer.setPaused(previouslyPaused)
                setScale.invoke(null, previousScale)
            }
        }
    }

    @Test fun dequeuedStartCannotAnimateAfterCancel() = withTransition { target, transition ->
        transition.transitionTo("first")
        transition.transitionTo("second")
        val cancelledStart = target.dequeue()
        assertTrue(transition.isRunning)

        transition.cancel()
        cancelledStart.run()
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)

        assertFalse(transition.isRunning)
        assertEquals(1f, target.alpha, 0f)
        assertEquals(0f, target.translationY, 0f)
    }

    @Test fun dequeuedStartCannotConsumeTheNewerStart() = withTransition { target, transition ->
        transition.transitionTo("first")
        transition.transitionTo("second")
        val staleStart = target.dequeue()
        transition.transitionTo("third")
        val currentStart = target.dequeue()

        staleStart.run()
        assertTrue(transition.isRunning)
        assertEquals(1f, target.alpha, 0f)
        assertEquals(0f, target.translationY, 0f)

        currentStart.run()
        assertTrue(transition.isRunning)
        assertEquals(0f, target.alpha, 0f)
        assertTrue(target.translationY > 0f)
    }

    @Test fun seekEntryRejectsNonfiniteInputAndClampsFiniteBoundaries() = withTransition { target, _ ->
        val density = target.resources.displayMetrics.density
        NativeScreenTransition.seekEntry(target, -1f)
        assertEquals(0f, target.alpha, 0f)
        assertEquals(8f * density, target.translationY, 0f)
        for (invalid in listOf(Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { NativeScreenTransition.seekEntry(target, invalid) }
            assertThrows(IllegalArgumentException::class.java) { NativeScreenTransition.entryFractionForAlpha(invalid) }
            assertEquals(0f, target.alpha, 0f)
            assertEquals(8f * density, target.translationY, 0f)
        }
        NativeScreenTransition.seekEntry(target, 2f)
        assertEquals(1f, target.alpha, 0f)
        assertEquals(0f, target.translationY, 0f)
        assertEquals(0f, NativeScreenTransition.entryFractionForAlpha(-1f), 0f)
        assertEquals(1f, NativeScreenTransition.entryFractionForAlpha(2f), 0f)
    }

    @Test fun seekEntryInterruptsRunningEntryAndLetsCallerSettle() =
        withTarget(::View) { target, transition ->
            val density = target.resources.displayMetrics.density
            val looper = shadowOf(Looper.getMainLooper())
            fun advanceFrame() = looper.idleFor(Duration.ofMillis(16))
            transition.transitionTo("first")
            transition.transitionTo("second")
            // Use the real View frame queue, then observe an interior animator frame.
            for (frame in 0 until 15) {
                if (target.alpha > 0f && target.alpha < 1f) break
                advanceFrame()
            }

            assertTrue("expected entry animator to be running", transition.isRunning)
            val presentedAlpha = target.alpha
            val presentedTranslation = target.translationY
            assertTrue("expected an interior animator frame, alpha=$presentedAlpha",
                presentedAlpha > 0f && presentedAlpha < 1f)
            assertEquals((1f - presentedAlpha) * 8f * density, presentedTranslation, 0.0001f)
            val start = NativeScreenTransition.entryFractionForAlpha(presentedAlpha)
            transition.cancel()
            NativeScreenTransition.seekEntry(target, start)
            assertEquals(presentedAlpha, target.alpha, 0.0001f)
            assertEquals(presentedTranslation, target.translationY, 0.0001f)

            val reversed = start * 0.5f
            NativeScreenTransition.seekEntry(target, reversed)
            val reversedAlpha = target.alpha
            val reversedTranslation = target.translationY
            assertTrue(reversedAlpha < presentedAlpha && reversedTranslation > presentedTranslation)
            repeat(22) { advanceFrame() }
            assertFalse(transition.isRunning)
            assertEquals(reversedAlpha, target.alpha, 0f)
            assertEquals(reversedTranslation, target.translationY, 0f)

            // The gesture owner supplies the settlement animation, as Control does on cancel.
            val settlement = ValueAnimator.ofFloat(reversed, 1f).apply {
                duration = ((1f - reversed) * NativeScreenTransition.ENTRY_DURATION_MILLIS).toLong()
                interpolator = LinearInterpolator()
                addUpdateListener { NativeScreenTransition.seekEntry(target, it.animatedValue as Float) }
            }
            settlement.start()
            repeat(22) { advanceFrame() }
            assertFalse(settlement.isRunning)
            assertEquals(1f, target.alpha, 0f)
            assertEquals(0f, target.translationY, 0f)
            assertFalse(transition.isRunning)
        }
}
