package smallthingz.ui.inject

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import smallthingz.ui.components.NativePageTransition

/** The same placement recipe as Reverb Main, without a second set of geometry constants. */
typealias InjectMainLayout = smallthingz.ui.reverb.ReverbMainLayout

/**
 * One retained Home/Settings pose: Settings stays below Home, which lowers by progress * height.
 * The host owns input/a11y admission, Back registration and lifecycle. Both roots stay VISIBLE;
 * offscreen placement is not an input fence. No content, focus, listener or model is rebound here.
 *
 * Normal and predictive settlement retain the existing 220ms FastOutSlowIn convention. New
 * requests retire the previous completion and start from the actually published scalar pose.
 * On resize/detach/stop the host calls [settle] with its accepted route (an uncommitted Back still
 * owns Settings). The layout listener only reapplies geometry; it never completes navigation.
 */
class InjectMainSettingsMotion(
    private val viewport: FrameLayout,
    private val home: View,
    private val settings: View,
) : AutoCloseable {
    var progress: Float = 0f
        private set
    val isRunning: Boolean get() = animator != null || pendingStart != null || previewing
    private var animator: ValueAnimator? = null
    private var pendingStart: PendingStart? = null
    private var generation = 0L
    private var previewing = false
    private var previewStart = 1f
    private var previewCommitted: (() -> Unit)? = null
    private var settingsVisible = false
    private var closed = false
    private val layout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        if (!closed) place()
    }

    init {
        require(home !== settings && home.parent === viewport && settings.parent === viewport)
        viewport.addOnLayoutChangeListener(layout)
        place()
    }

    fun showSettings(visible: Boolean, onFinished: () -> Unit = {}) {
        if (closed) return
        retire()
        settingsVisible = visible
        animate(if (visible) 1f else 0f, onFinished)
    }

    /** A gesture begins at the current presented pose, even while entry is unfinished. */
    fun previewBack(onCommitted: () -> Unit): Boolean {
        if (closed) return false
        retire()
        settingsVisible = true
        if (!canAnimate()) {
            progress = 1f
            place()
            return false
        }
        previewStart = progress
        previewing = true
        previewCommitted = onCommitted
        place()
        return true
    }

    fun seekPreview(progress: Float) {
        if (closed || !previewing || !ValueAnimator.areAnimatorsEnabled()) return
        require(progress.isFinite())
        this.progress = previewStart * (1f - progress.coerceIn(0f, 1f))
        place()
    }

    fun cancelPreview(onFinished: () -> Unit = {}) {
        if (closed || !previewing) return
        retire()
        settingsVisible = true
        animate(1f, onFinished)
    }

    fun commitPreview() {
        if (closed || !previewing) return
        val committed = checkNotNull(previewCommitted)
        retire()
        settingsVisible = false
        animate(0f, committed)
    }

    /** Retire all completions and install the host's route, using the current viewport height. */
    fun settle(showSettings: Boolean) {
        if (closed) return
        retire()
        settingsVisible = showSettings
        progress = if (showSettings) 1f else 0f
        place()
    }

    private fun retire() {
        ++generation
        clearPendingStart()
        previewing = false
        previewCommitted = null
        val previous = animator
        animator = null
        // Animator.cancel also invokes onAnimationEnd; identity/generation are retired first.
        previous?.cancel()
    }

    private fun canAnimate(): Boolean = ValueAnimator.areAnimatorsEnabled() &&
        viewport.isAttachedToWindow && viewport.isLaidOut && viewport.width > 0 && viewport.height > 0 &&
        viewport.isShown && viewport.windowVisibility == View.VISIBLE

    private fun animate(target: Float, onFinished: () -> Unit) {
        val expected = generation
        place()
        if (progress == target || !canAnimate()) {
            finishAt(target, expected, onFinished)
            return
        }
        // A laid-out viewport can still contain newly attached, unmeasured Settings content.
        // Keep the current pose until its normal traversal, without cancelling any drawing.
        if (viewport.isLayoutRequested) {
            val pending = PendingStart(target, expected, onFinished, viewport.viewTreeObserver)
            pendingStart = pending
            pending.observer.addOnPreDrawListener(pending)
            viewport.addOnAttachStateChangeListener(pending)
            return
        }
        startAnimator(target, expected, onFinished)
    }

    private fun finishAt(target: Float, expected: Long, onFinished: () -> Unit) {
        progress = target
        place()
        // No state is written after the callback: it may close or start another route.
        if (!closed && generation == expected) onFinished()
    }

    private fun clearPendingStart() {
        val pending = pendingStart
        pendingStart = null
        if (pending != null) {
            if (pending.observer.isAlive) pending.observer.removeOnPreDrawListener(pending)
            viewport.removeOnAttachStateChangeListener(pending)
        }
    }

    private inner class PendingStart(
        val target: Float,
        val expected: Long,
        val onFinished: () -> Unit,
        val observer: ViewTreeObserver,
    ) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private fun current() = !closed && generation == expected && pendingStart === this

        override fun onPreDraw(): Boolean {
            if (!current()) return true
            place()
            if (!current()) return true
            val available = canAnimate()
            if (available && viewport.isLayoutRequested) return true
            clearPendingStart()
            if (!available || progress == target) finishAt(target, expected, onFinished)
            else startAnimator(target, expected, onFinished)
            return true
        }

        override fun onViewAttachedToWindow(view: View) = Unit

        override fun onViewDetachedFromWindow(view: View) {
            if (!current()) return
            clearPendingStart()
            finishAt(target, expected, onFinished)
        }
    }

    private fun startAnimator(target: Float, expected: Long, onFinished: () -> Unit) {
        val next = ValueAnimator.ofFloat(progress, target).apply {
            duration = NativePageTransition.DURATION_MILLIS
            interpolator = NativePageTransition.panelInterpolator()
        }
        animator = next
        next.addUpdateListener {
            if (closed || generation != expected || animator !== next) return@addUpdateListener
            if (!canAnimate()) {
                // end() can synchronously send another update with scale still zero.
                // Retire identity before cancellation instead of recursively ending that update.
                animator = null
                next.cancel()
                progress = target
                place()
                if (!closed && generation == expected) onFinished()
                return@addUpdateListener
            }
            progress = it.animatedValue as Float
            place()
        }
        next.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (closed || generation != expected || animator !== next) return
                animator = null
                progress = target
                place()
                if (!closed && generation == expected) onFinished()
            }
        })
        next.start()
    }

    private fun place() {
        home.visibility = View.VISIBLE
        settings.visibility = View.VISIBLE
        settings.translationY = 0f
        // The caller supplies a dedicated pair viewport. Never reorder it on every frame.
        if (viewport.indexOfChild(home) < viewport.indexOfChild(settings)) viewport.bringChildToFront(home)
        InjectMainLayout.applySettingsMotion(home, settings, viewport.height, progress, settingsVisible)
    }

    override fun close() {
        if (closed) return
        closed = true
        retire()
        viewport.removeOnLayoutChangeListener(layout)
    }
}
