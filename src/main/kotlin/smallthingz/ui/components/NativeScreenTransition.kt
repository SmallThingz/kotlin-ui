package smallthingz.ui.components

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.sqrt

/**
 * Retained, snapshot-free route entry. Call after binding the new route's content/visibility.
 * First bind and equal keys do not animate. This owner exclusively controls target alpha and
 * translationY; cancellation, hidden windows and detach restore their settled values.
 * Ordinary Android animator duration scaling applies, including disabled animations.
 */
open class NativeScreenTransition(private val target: View) : AutoCloseable {
    private var route: Any? = null
    private var initialized = false
    private var closed = false
    private var animator: ValueAnimator? = null
    private var pending: Runnable? = null
    val isRunning: Boolean get() = pending != null || animator != null
    private val attach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) = cancel()
    }

    init { target.addOnAttachStateChangeListener(attach) }

    fun transitionTo(routeKey: Any) {
        if (closed || initialized && route == routeKey) return
        val first = !initialized
        initialized = true
        route = routeKey
        cancel()
        if (first || !canAnimate()) return
        // Posting lets route visibility/layout settle without retaining the old route's pixels.
        val start = object : Runnable {
            override fun run() {
                // A callback already dequeued for this frame can outlive removeCallbacks().
                if (pending !== this) return
                pending = null
                if (!canAnimate()) { settle(); return }
                val motion = ValueAnimator.ofFloat(0f, 1f)
                animator = motion
                applyEntryPose(target, 0f)
                motion.duration = ENTRY_DURATION_MILLIS
                motion.interpolator = entryCurve
                motion.addUpdateListener {
                    if (animator !== motion) return@addUpdateListener
                    if (!canAnimate()) { cancel(); return@addUpdateListener }
                    applyEntryPose(target, it.animatedValue as Float)
                }
                motion.addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (animator === animation) { animator = null; settle() }
                    }
                })
                motion.start()
            }
        }
        pending = start
        target.postOnAnimation(start)
    }

    private fun canAnimate() = !closed && target.isAttachedToWindow && target.isShown &&
        target.windowVisibility == View.VISIBLE && ValueAnimator.areAnimatorsEnabled()

    fun cancel() {
        pending?.let(target::removeCallbacks)
        pending = null
        val active = animator
        animator = null
        active?.cancel()
        settle()
    }

    private fun settle() { target.alpha = 1f; target.translationY = 0f }

    override fun close() {
        if (closed) return
        closed = true
        cancel()
        target.removeOnAttachStateChangeListener(attach)
    }

    companion object {
        const val ENTRY_DURATION_MILLIS = 180L
        private const val ENTRY_TRANSLATION_DP = 8f
        private val entryCurve = DecelerateInterpolator()

        /** Recovers the linear entry fraction from the currently presented alpha. */
        fun entryFractionForAlpha(alpha: Float): Float {
            require(alpha.isFinite()) { "Entry alpha must be finite" }
            return 1f - sqrt(1f - alpha.coerceIn(0f, 1f))
        }

        /**
         * Applies one pose on the ordinary entry curve without posting or starting an animation.
         * The caller must own the target's motion and stop any competing entry before seeking.
         */
        fun seekEntry(target: View, fraction: Float) {
            require(fraction.isFinite()) { "Entry fraction must be finite" }
            applyEntryPose(target, entryCurve.getInterpolation(fraction.coerceIn(0f, 1f)))
        }

        private fun applyEntryPose(target: View, alpha: Float) {
            target.alpha = alpha
            target.translationY = (1f - alpha) * ENTRY_TRANSLATION_DP * target.resources.displayMetrics.density
        }
    }
}
