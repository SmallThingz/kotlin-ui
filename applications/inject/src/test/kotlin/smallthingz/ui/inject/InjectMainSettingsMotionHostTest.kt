package smallthingz.ui.inject

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.util.ReflectionHelpers
import smallthingz.ui.reverb.ReverbMainLayout

/** Actual attached Views and public animator seeking; no plugin, policy or simulated pixels. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class InjectMainSettingsMotionHostTest {
    @Test fun laidOutViewportKeepsItsPoseUntilNewSettingsContentHasLayout() = fixture { f ->
        var measured = 0
        f.settings.addView(object : View(f.viewport.context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                measured++
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }, FrameLayout.LayoutParams(-1, 100))
        assertTrue(f.viewport.isLaidOut)
        assertTrue(f.viewport.isLayoutRequested)
        var finished = 0
        f.motion.showSettings(true) { finished++ }
        assertTrue(f.motion.isRunning)
        // A pending first traversal must not own an advancing animation clock.
        assertNull(animatorOrNull(f.motion))
        assertEquals(0, measured)
        assertEquals(0f, f.motion.progress, 0f)
        assertEquals(0f, f.home.translationY, 0f)
        assertFalse("Do not cancel unrelated drawing", f.viewport.viewTreeObserver.dispatchOnPreDraw())
        assertNull(animatorOrNull(f.motion))
        assertEquals(0, finished)
        layout(f.viewport, 600)
        assertTrue(measured > 0)
        assertFalse("Do not cancel unrelated drawing", f.viewport.viewTreeObserver.dispatchOnPreDraw())
        val started = animator(f.motion)
        assertEquals(0L, started.currentPlayTime)
        assertEquals(0f, f.motion.progress, 0f)
        started.currentPlayTime = 110L
        assertTrue(f.motion.progress > 0f && f.motion.progress < 1f)
        f.assertPose()
        started.end()
        assertEquals(1, finished)
    }

    @Test fun settleAndCloseRetireThePendingLayoutOwnerBeforeLatePredraw() {
        for (close in listOf(false, true)) fixture { f ->
            f.settings.requestLayout()
            var finished = 0
            f.motion.showSettings(true) { finished++ }
            assertNull(animatorOrNull(f.motion))
            val observer = f.viewport.viewTreeObserver
            if (close) f.motion.close() else f.motion.settle(true)
            assertFalse(f.motion.isRunning)
            val pose = f.motion.progress
            layout(f.viewport, 600)
            assertFalse("Do not cancel unrelated drawing", observer.dispatchOnPreDraw())
            assertNull(animatorOrNull(f.motion))
            assertEquals(pose, f.motion.progress, 0f)
            assertEquals(0, finished)
        }
    }

    @Test fun reversalWhileWaitingRetainsTheCurrentPoseAndOnlyLatestCompletion() = fixture { f ->
        f.motion.showSettings(true)
        animator(f.motion).currentPlayTime = 110L
        val pose = f.motion.progress
        f.settings.requestLayout()
        var retired = 0
        var latest = 0
        f.motion.showSettings(false) { retired++ }
        assertNull(animatorOrNull(f.motion))
        assertEquals(pose, f.motion.progress, 0f)
        f.motion.showSettings(true) { latest++ }
        assertNull(animatorOrNull(f.motion))
        layout(f.viewport, 600)
        assertFalse("Do not cancel unrelated drawing", f.viewport.viewTreeObserver.dispatchOnPreDraw())
        assertEquals(pose, f.motion.progress, 0f)
        animator(f.motion).end()
        assertEquals(0, retired)
        assertEquals(1, latest)
        f.assertPose()
    }

    @Test fun previewCancellationReplacesPendingOpenWithoutRevivingItsCallback() = fixture { f ->
        f.settings.requestLayout()
        var opened = 0
        var cancelled = 0
        f.motion.showSettings(true) { opened++ }
        assertNull(animatorOrNull(f.motion))
        assertTrue(f.motion.previewBack { fail("Cancellation cannot commit Back") })
        f.motion.seekPreview(.5f)
        assertEquals(0f, f.motion.progress, 0f)
        f.motion.cancelPreview { cancelled++ }
        assertTrue(f.motion.isRunning)
        assertNull(animatorOrNull(f.motion))
        layout(f.viewport, 600)
        assertFalse("Do not cancel unrelated drawing", f.viewport.viewTreeObserver.dispatchOnPreDraw())
        animator(f.motion).end()
        assertEquals(0, opened)
        assertEquals(1, cancelled)
        assertEquals(1f, f.motion.progress, 0f)
    }

    @Test fun pendingReadinessLossSettlesOnceRatherThanStrandingTheHost() {
        for (loss in listOf("scale", "height", "hidden", "detach")) fixture { f ->
            f.settings.requestLayout()
            var finished = 0
            f.motion.showSettings(true) { finished++ }
            assertNull(animatorOrNull(f.motion))
            val observer = f.viewport.viewTreeObserver
            when (loss) {
                "scale" -> setScale(0f)
                "height" -> layout(f.viewport, 0)
                "hidden" -> f.viewport.visibility = View.INVISIBLE
                "detach" -> (f.viewport.parent as ViewGroup).removeView(f.viewport)
            }
            if (observer.isAlive) assertFalse("Do not cancel unrelated drawing", observer.dispatchOnPreDraw())
            assertEquals(loss, 1, finished)
            assertEquals(1f, f.motion.progress, 0f)
            assertFalse(f.motion.isRunning)
            assertNull(animatorOrNull(f.motion))
            if (observer.isAlive) observer.dispatchOnPreDraw()
            assertEquals(1, finished)
        }
    }

    @Test fun retainedLayersUseExactSharedPlacementWithoutOwningAdmission() = fixture { f ->
        var finished = 0
        f.home.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        f.home.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        f.motion.showSettings(true) { finished++ }
        animator(f.motion).currentPlayTime = 110L
        assertTrue(f.motion.progress > 0f && f.motion.progress < 1f)
        f.assertPose()
        assertEquals(0, finished)
        animator(f.motion).end()
        assertEquals(1, finished)
        assertEquals(1f, f.motion.progress, 0f)
        assertEquals(600f, f.home.translationY, 0f)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, f.home.importantForAccessibility)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, f.home.descendantFocusability)
        f.assertPose()
        f.motion.showSettings(false) { finished++ }
        animator(f.motion).end()
        assertEquals(2, finished)
        assertEquals(0f, f.motion.progress, 0f)
        assertEquals(.01f, f.settings.alpha, 0f)
        f.assertPose()
    }

    @Test fun reversalRetiresOldCompletionAndStartsAtActualPresentedPose() = fixture { f ->
        var obsolete = 0
        var current = 0
        f.motion.showSettings(true) { obsolete++ }
        val old = animator(f.motion)
        old.currentPlayTime = 110L
        val presented = f.motion.progress
        f.motion.showSettings(false) { current++ }
        val replacement = animator(f.motion)
        assertNotSame(old, replacement)
        assertEquals(presented, f.motion.progress, 0f)
        old.end()
        assertEquals(presented, f.motion.progress, 0f)
        assertEquals(0, obsolete)
        assertEquals(0, current)
        replacement.end()
        assertEquals(1, current)
        assertEquals(0f, f.motion.progress, 0f)
        assertFalse(f.motion.isRunning)
    }

    @Test fun previewDuringEntryHasNoZeroSeekJumpAndCancelOrCommitOwnOneCompletion() = fixture { f ->
        var opened = 0
        var committed = 0
        var cancelled = 0
        f.motion.showSettings(true) { opened++ }
        animator(f.motion).currentPlayTime = 55L
        val presented = f.motion.progress
        assertTrue(f.motion.previewBack { committed++ })
        f.motion.seekPreview(0f)
        assertEquals(presented, f.motion.progress, 0f)
        f.motion.seekPreview(.5f)
        assertEquals(presented * .5f, f.motion.progress, .000001f)
        f.motion.cancelPreview { cancelled++ }
        assertTrue(f.motion.isRunning)
        animator(f.motion).end()
        assertEquals(1, cancelled)
        assertEquals(0, committed)
        assertEquals(0, opened)
        assertEquals(1f, f.motion.progress, 0f)
        assertTrue(f.motion.previewBack { committed++ })
        f.motion.seekPreview(.7f)
        f.motion.commitPreview()
        val commit = animator(f.motion)
        assertEquals(0, committed)
        commit.end()
        commit.end()
        assertEquals(1, committed)
        assertEquals(0f, f.motion.progress, 0f)
    }

    @Test fun disabledScaleBeforeAndDuringUpdateSettlesOnceWithoutRecursiveEnd() = fixture { f ->
        var finished = 0
        setScale(0f)
        f.motion.showSettings(true) { finished++ }
        assertEquals(1, finished)
        assertFalse(f.motion.isRunning)
        assertEquals(1f, f.motion.progress, 0f)
        assertFalse(f.motion.previewBack { fail("Disabled preview cannot commit") })
        setScale(1f)
        f.motion.showSettings(false) { finished++ }
        val old = animator(f.motion)
        setScale(0f)
        old.currentPlayTime = 55L
        assertEquals(2, finished)
        assertEquals(0f, f.motion.progress, 0f)
        assertFalse(f.motion.isRunning)
        old.end()
        assertEquals(2, finished)
    }

    @Test fun zeroSizeAndResizeUseCurrentHeightWithoutCompletingOrAddingOffsets() = fixture { f ->
        layout(f.viewport, 0)
        var finished = 0
        f.motion.showSettings(true) { finished++ }
        assertEquals(1, finished)
        assertFalse(f.motion.isRunning)
        assertEquals(0f, f.home.translationY, 0f)
        layout(f.viewport, 600)
        assertEquals(600f, f.home.translationY, 0f)
        f.motion.showSettings(false) { finished++ }
        animator(f.motion).currentPlayTime = 110L
        val progress = f.motion.progress
        layout(f.viewport, 400)
        assertEquals(progress * 400, f.home.translationY, 0f)
        assertEquals(1, finished)
        val old = animator(f.motion)
        f.motion.settle(true) // Host resize/pause policy owns route and completion suppression.
        old.end()
        assertEquals(400f, f.home.translationY, 0f)
        assertEquals(1, finished)
        f.assertPose()
    }

    @Test fun unavailableViewportUpdateCompletesOnceAndCloseRejectsLateWork() = fixture { f ->
        var finished = 0
        f.motion.showSettings(true) { finished++ }
        val hiding = animator(f.motion)
        f.viewport.visibility = View.INVISIBLE
        hiding.currentPlayTime = 55L
        assertEquals(1, finished)
        assertFalse(f.motion.isRunning)
        assertEquals(1f, f.motion.progress, 0f)
        f.viewport.visibility = View.VISIBLE
        f.motion.showSettings(false) { finished++ }
        val detached = animator(f.motion)
        (f.viewport.parent as ViewGroup).removeView(f.viewport)
        detached.currentPlayTime = 55L
        assertEquals(2, finished)
        assertEquals(0f, f.motion.progress, 0f)
        f.motion.settle(true)
        assertFalse(f.motion.previewBack { fail("Detached preview cannot commit") })
        f.motion.close()
        layout(f.viewport, 300)
        assertEquals(600f, f.home.translationY, 0f) // Closed listener must not republish placement.
        hiding.end(); detached.end()
        f.motion.showSettings(false) { fail("Closed driver cannot complete") }
        assertEquals(2, finished)
    }

    @Test fun completionMayReenterAndSettleOrCloseRetiresPendingPreview() = fixture { f ->
        var opened = 0
        var returned = 0
        f.motion.showSettings(true) {
            opened++
            f.motion.showSettings(false) { returned++ }
        }
        val opening = animator(f.motion)
        opening.end()
        val returning = animator(f.motion)
        assertNotSame(opening, returning)
        assertTrue(f.motion.isRunning)
        returning.end()
        assertEquals(1, opened)
        assertEquals(1, returned)
        f.motion.settle(true)
        assertTrue(f.motion.previewBack { fail("Retired preview cannot commit") })
        f.motion.seekPreview(.4f)
        f.motion.settle(true)
        f.motion.commitPreview()
        assertEquals(1f, f.motion.progress, 0f)
        f.motion.showSettings(false) { f.motion.close() }
        animator(f.motion).end()
        assertFalse(f.motion.isRunning)
        f.motion.showSettings(true) { fail("Closed driver cannot reenter") }
        assertEquals(0f, f.motion.progress, 0f)
    }

    private class Fixture(val viewport: FrameLayout, val home: FrameLayout, val settings: FrameLayout,
        val motion: InjectMainSettingsMotion) {
        fun assertPose() {
            assertEquals(View.VISIBLE, home.visibility)
            assertEquals(View.VISIBLE, settings.visibility)
            assertEquals(0, viewport.indexOfChild(settings))
            assertEquals(1, viewport.indexOfChild(home))
            assertEquals(0f, settings.translationY, 0f)
            assertEquals(motion.progress * viewport.height, home.translationY, 0f)
            val referenceHome = View(viewport.context)
            val referenceSettings = View(viewport.context)
            ReverbMainLayout.applySettingsMotion(referenceHome, referenceSettings, viewport.height,
                motion.progress, motion.progress > 0f)
            assertEquals(referenceHome.translationY, home.translationY, 0f)
            assertEquals(referenceSettings.alpha, settings.alpha, 0f)
        }
    }

    private fun fixture(block: (Fixture) -> Unit) {
        val paused = ShadowChoreographer.isPaused()
        val delay = ShadowChoreographer.getFrameDelay()
        val scale = ValueAnimator.getDurationScale()
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val activity = Robolectric.buildActivity(Activity::class.java).setup().visible()
        var motion: InjectMainSettingsMotion? = null
        try {
            val viewport = FrameLayout(activity.get())
            val home = FrameLayout(activity.get())
            val settings = FrameLayout(activity.get())
            // Opposite initial order exercises the shared driver's stable Settings-below-Home ownership.
            viewport.addView(home, FrameLayout.LayoutParams(-1, -1))
            viewport.addView(settings, FrameLayout.LayoutParams(-1, -1))
            activity.get().setContentView(viewport)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            assertTrue(viewport.isAttachedToWindow)
            activity.windowFocusChanged(true)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            assertTrue(viewport.hasWindowFocus())
            layout(viewport, 600)
            setScale(1f)
            motion = InjectMainSettingsMotion(viewport, home, settings)
            // Initial draw-order setup can request layout. Real Home is already laid out
            // before the later Settings click; new-content tests request layout separately.
            layout(viewport, 600)
            // Match the real-view app host fixture and diagnose every animation admission input.
            // Attachment/focus alone do not establish a laid-out, shown, visible viewport.
            assertTrue("Fixture animations enabled", ValueAnimator.areAnimatorsEnabled())
            assertTrue("Fixture viewport attached", viewport.isAttachedToWindow)
            assertTrue("Fixture viewport laid out", viewport.isLaidOut)
            assertEquals("Fixture viewport width", 360, viewport.width)
            assertEquals("Fixture viewport height", 600, viewport.height)
            assertTrue("Fixture viewport shown through ancestors", viewport.isShown)
            assertEquals("Fixture window visible", View.VISIBLE, viewport.windowVisibility)
            block(Fixture(viewport, home, settings, motion))
        } finally {
            motion?.close()
            activity.pause().stop().destroy()
            setScale(scale)
            ShadowChoreographer.setFrameDelay(delay)
            ShadowChoreographer.setPaused(paused)
        }
    }

    private fun animator(motion: InjectMainSettingsMotion): ValueAnimator = ReflectionHelpers.getField(motion, "animator")
    private fun animatorOrNull(motion: InjectMainSettingsMotion): ValueAnimator? = ReflectionHelpers.getField(motion, "animator")
    private fun layout(view: View, height: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, 360, height)
    }
    private fun setScale(value: Float) = ValueAnimator::class.java
        .getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType)
        .apply { isAccessible = true }.invoke(null, value)
}
