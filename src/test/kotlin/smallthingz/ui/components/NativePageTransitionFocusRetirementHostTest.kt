package smallthingz.ui.components

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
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

/** Real attached focus traversal; no model, permission, plugin or synthetic focus state. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class NativePageTransitionFocusRetirementHostTest {
    @Test fun forwardRetiresDescendantFocusBeforeAndroidSearchesForReplacement() =
        verify(NativePageTransition.Direction.FORWARD)

    @Test fun backRetiresDescendantFocusBeforeAndroidSearchesForReplacement() =
        verify(NativePageTransition.Direction.BACK)

    private fun verify(direction: NativePageTransition.Direction) {
        val paused = ShadowChoreographer.isPaused()
        val delay = ShadowChoreographer.getFrameDelay()
        val scale = ValueAnimator.getDurationScale()
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val activity = Robolectric.buildActivity(Activity::class.java).setup().visible()
        var motion: NativePageTransition.Panels? = null
        try {
            val context = activity.get()
            val host = NativePageTransition.InputRoot(context)
            val outgoing = FrameLayout(context).apply {
                descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            }
            val parking = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                configureNativeFocusParking()
            }
            val choice = RadioButton(context).apply {
                text = "Retained page choice"
                isFocusableInTouchMode = true
            }
            parking.addView(choice, LinearLayout.LayoutParams(240, 56))
            outgoing.addView(parking, FrameLayout.LayoutParams(-1, -1))
            val destination = TextView(context).apply {
                text = "Destination action"
                isFocusableInTouchMode = true
            }
            val incoming = FrameLayout(context).apply {
                descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                addView(destination, FrameLayout.LayoutParams(240, 56))
                visibility = View.GONE
            }
            // Keep the outgoing parking subtree first in natural focus-search order.
            host.addView(outgoing, FrameLayout.LayoutParams(-1, -1))
            host.addView(incoming, FrameLayout.LayoutParams(-1, -1))
            context.setContentView(host)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            assertTrue(host.isAttachedToWindow)
            activity.windowFocusChanged(true)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            layout(host)
            setScale(1f)
            assertTrue(host.hasWindowFocus())
            assertTrue(host.isLaidOut)
            assertTrue(host.isShown)
            assertEquals(View.VISIBLE, host.windowVisibility)
            assertTrue(ValueAnimator.areAnimatorsEnabled())
            assertFalse("The page wrapper is not a focus destination", outgoing.isFocusable)
            assertTrue(choice.requestFocusFromTouch())
            assertSame(choice, host.findFocus())
            var reacquired = 0
            choice.setOnFocusChangeListener { _, focused -> if (focused) reacquired++ }
            parking.setOnFocusChangeListener { _, focused -> if (focused) reacquired++ }

            val panels = NativePageTransition.Panels(host)
            motion = panels
            var obsolete = 0
            var returned = 0
            panels.show(incoming, outgoing, direction) { obsolete++ }
            assertTrue("Exercise the live animated path", panels.isRunning)
            assertEquals(View.VISIBLE, outgoing.visibility)
            assertEquals("Clear must not transiently reselect the retiring subtree", 0, reacquired)
            assertNull("Retiring page must have no focused descendant", outgoing.findFocus())
            assertFalse(choice.requestFocus())
            assertFalse(parking.requestFocus())
            assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, outgoing.descendantFocusability)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
                outgoing.importantForAccessibility)
            assertFalse("Retirement must not rewrite root focusability", outgoing.isFocusable)
            assertEquals("Exactly one temporary input shield", 3, host.childCount)
            choice.onFocusChangeListener = null
            parking.onFocusChangeListener = null

            val opening = animator(panels)
            opening.currentPlayTime = 110L
            val reverse = if (direction == NativePageTransition.Direction.FORWARD)
                NativePageTransition.Direction.BACK else NativePageTransition.Direction.FORWARD
            panels.show(outgoing, incoming, reverse) { returned++ }
            val returning = animator(panels)
            assertNotSame(opening, returning)
            assertEquals(ViewGroup.FOCUS_AFTER_DESCENDANTS, outgoing.descendantFocusability)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO, outgoing.importantForAccessibility)
            assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, incoming.descendantFocusability)
            opening.end()
            assertEquals("Obsolete completion stays retired", 0, obsolete)
            assertEquals(0, returned)
            returning.end()
            assertEquals(1, returned)
            assertEquals(View.VISIBLE, outgoing.visibility)
            assertEquals(View.GONE, incoming.visibility)
            assertEquals(2, host.childCount)
            assertEquals(ViewGroup.FOCUS_AFTER_DESCENDANTS, incoming.descendantFocusability)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, incoming.importantForAccessibility)
            assertTrue(choice.requestFocusFromTouch())
            assertSame(choice, host.findFocus())

            // An uncommitted preview cancels back to the same retained focus-capable page.
            assertTrue(panels.preview(incoming, outgoing, direction) { fail("Preview did not commit") })
            assertNull(outgoing.findFocus())
            panels.seekPreview(.5f)
            panels.cancel()
            assertEquals(View.VISIBLE, outgoing.visibility)
            assertEquals(View.GONE, incoming.visibility)
            assertEquals(ViewGroup.FOCUS_AFTER_DESCENDANTS, outgoing.descendantFocusability)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO, outgoing.importantForAccessibility)
            assertEquals(2, host.childCount)
            assertTrue(choice.requestFocusFromTouch())

            panels.show(incoming, outgoing, direction) { returned++ }
            animator(panels).end()
            assertEquals(2, returned)
            assertEquals(View.GONE, outgoing.visibility)
            assertEquals(View.VISIBLE, incoming.visibility)
            assertTrue(destination.requestFocusFromTouch())
            assertSame(destination, host.findFocus())
            assertEquals(2, host.childCount)
        } finally {
            motion?.close()
            activity.pause().stop().destroy()
            setScale(scale)
            ShadowChoreographer.setFrameDelay(delay)
            ShadowChoreographer.setPaused(paused)
        }
    }

    private fun animator(panels: NativePageTransition.Panels): ValueAnimator =
        ReflectionHelpers.getField(panels, "animator")

    private fun layout(view: View) {
        view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, 360, 600)
    }

    private fun setScale(value: Float) = ValueAnimator::class.java
        .getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType)
        .apply { isAccessible = true }.invoke(null, value)
}
