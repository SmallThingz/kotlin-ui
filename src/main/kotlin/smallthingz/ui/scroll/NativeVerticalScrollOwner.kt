/*
 * Copyright 2020 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0.
 * Source-derived from foundation 1.11.2 ScrollableState.kt / Scrollable.kt.
 */
package smallthingz.ui.scroll

import smallthingz.ui.animation.core.FloatDecayAnimationSpec
import smallthingz.ui.animation.core.TargetBasedAnimation
import smallthingz.ui.animation.core.VectorConverter
import smallthingz.ui.animation.core.spring
import smallthingz.ui.foundation.MutatePriority
import smallthingz.ui.runtime.MonotonicFrameClock
import smallthingz.ui.MotionDurationScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlin.coroutines.coroutineContext

/** The existing ancestor chain owns these real suspendable continuations. Units are physical Y. */
interface NativeVerticalFlingHost {
    suspend fun preFling(availableY: Float): Float
    suspend fun postFling(consumedY: Float, availableY: Float): Float
    fun isAttached(): Boolean
}

fun interface NativeVerticalDragScope {
    /** Physical finger delta: down is positive. Legal only inside the admitted drag mutation. */
    fun scrollBy(physicalDeltaY: Float): Float
}

/**
 * One owner per actual scroll host, with mutation state shared per retained page.
 *
 * No private CoroutineScope, frame scheduler or gesture detector is created. The actual node scope
 * owns drag/settling jobs and cancels them at its source-equivalent disposal boundary. A completed
 * or cancelled pointer drag starts onScrollStopped outside the completed UserInput mutation; pointer
 * cancellation supplies zero velocity. Disabling new input alone does not cancel existing jobs.
 *
 * The supplied frame clock must execute its block in the real animation frame phase. Returning a
 * timestamp from an arbitrary posted callback and resuming later is not an equivalent substitute.
 */
class NativeVerticalScrollOwner(
    private val engine: NativeVerticalScrollEngine,
    private val decay: FloatDecayAnimationSpec,
    private val frames: MonotonicFrameClock,
    private val flingHost: NativeVerticalFlingHost,
    private val overscroll: NativeVerticalOverscroll? = null,
) : NativeVerticalDragOwner {
    val state: NativeVerticalScrollState get() = engine.state

    // Sheet paging belongs to the content; only a gesture may move its dismissal anchor.
    internal var localPageScroll = false

    private fun scrollPageBy(logicalDelta: Float): Float = if (localPageScroll) {
        state.scrollBy(logicalDelta)
    } else {
        -engine.dispatch(-logicalDelta, NativeVerticalScrollSource.USER_INPUT)
    }

    var isFlinging = false
        private set

    val shouldScrollImmediately: Boolean
        get() = state.isScrollInProgress || overscroll?.isInProgress == true

    private val dragScope = NativeVerticalDragScope { physicalDeltaY ->
        scrollWithOverscroll(physicalDeltaY, NativeVerticalScrollSource.USER_INPUT)
    }
    private val plainScrollScope = NativeVerticalDragScope { physicalDeltaY ->
        engine.dispatch(physicalDeltaY, NativeVerticalScrollSource.USER_INPUT)
    }

    /** The shared input channel invokes this once per admitted drag, not once per delta. */
    override suspend fun drag(block: suspend NativeVerticalDragScope.() -> Unit) {
        state.mutate(MutatePriority.UserInput) { dragScope.block() }
    }

    /** Source semantics/focus path uses nested scroll but deliberately creates no edge pull. */
    suspend fun scrollWithoutOverscroll(block: suspend NativeVerticalDragScope.() -> Unit) {
        state.mutate(MutatePriority.Default) { plainScrollScope.block() }
    }

    /** Scrollable.semanticsScrollBy: default spring, logical deltas, consumed-distance accumulator. */
    suspend fun semanticsScrollBy(logicalDelta: Float): Float {
        return state.mutate(MutatePriority.Default) {
            frames.animateVerticalScroll(logicalDelta, ::scrollPageBy)
        }
    }

    /**
     * Call only for PageUp/PageDown. Source captures the viewport at the key event, returns true
     * immediately, and launches a separate UserInput mutation for each event. No overscroll wrapper.
     */
    fun pageKey(
        pageDown: Boolean,
        keyDown: Boolean,
        ctrlPressed: Boolean,
        enabled: Boolean,
        nodeScope: CoroutineScope,
    ): Boolean {
        if (!enabled || !keyDown || ctrlPressed) return false
        val amount = if (pageDown) state.viewportSize.toFloat() else -state.viewportSize.toFloat()
        nodeScope.launch {
            state.mutate(MutatePriority.UserInput) {
                scrollPageBy(amount)
            }
        }
        return true
    }

    /**
     * Released ScrollableNestedScrollConnection's local post-scroll contribution. Raw dispatch
     * deliberately does not acquire a mutation or update ordinary last-scroll direction flags.
     */
    fun onNestedPostScroll(availableY: Float, enabled: Boolean): Float =
        if (enabled && !state.isScrollInProgress) engine.dispatchRaw(availableY) else 0f

    /**
     * The direct drag terminal. Pre-fling happens before the Default mutation, post-fling after it.
     * There is intentionally no finally that invents post-fling or edge release after cancellation.
     */
    override suspend fun onScrollStopped(physicalVelocityY: Float) {
        val edge = overscroll
        val start = if (edge != null && (state.canScrollForward || state.canScrollBackward)) {
            edge.beginFling(physicalVelocityY)
        } else null
        val available = start?.remainingVelocity ?: physicalVelocityY
        val leftover = performNestedFling(available)
        if (start != null) edge!!.finishFling(start, leftover)
    }

    private suspend fun performNestedFling(physicalVelocityY: Float): Float {
        val consumedPre = flingHost.preFling(physicalVelocityY)
        val available = physicalVelocityY - consumedPre
        val leftover = doFlingAnimation(available)
        val consumedPost = flingHost.postFling(available - leftover, leftover)
        return leftover - consumedPost
    }

    /**
     * Source's physical-axis fling and mutation boundary. A competing higher/equal priority
     * mutation cancels this coroutine; its coroutineScope boundaries still propagate
     * that cancellation even though the inner default fling catches CancellationException.
     */
    suspend fun doFlingAnimation(availablePhysicalY: Float): Float {
        var result = availablePhysicalY
        state.mutate(MutatePriority.Default) {
            isFlinging = true
            try {
                result = -performDefaultFling(-availablePhysicalY)
            } finally {
                isFlinging = false
            }
        }
        return result
    }

    private suspend fun performDefaultFling(logicalVelocity: Float): Float =
        coroutineScope {
            frames.animateVerticalFling(logicalVelocity, decay) { logicalDelta ->
                // A detached sample returns its remaining velocity to the live nested parent.
                if (logicalDelta != 0f && !flingHost.isAttached()) {
                    throw NativeDetachedScrollFlingCancellation()
                }
                -scrollWithOverscroll(-logicalDelta, NativeVerticalScrollSource.SIDE_EFFECT)
            }
        }

    private fun scrollWithOverscroll(physicalY: Float, source: NativeVerticalScrollSource): Float {
        val edge = overscroll
        return if (edge != null) engine.dispatchWithOverscroll(physicalY, source, edge)
        else engine.dispatch(physicalY, source)
    }
}

private class NativeDetachedScrollFlingCancellation : CancellationException(
    "The scroll node detached during a nonzero fling sample"
)

/** Logical deltas. Each frame catches up from actual consumption, including nested scrolling. */
suspend fun MonotonicFrameClock.animateVerticalScroll(
    logicalDelta: Float,
    consume: (Float) -> Float,
): Float {
    var consumed = 0f
    val animation = TargetBasedAnimation(spring<Float>(), Float.VectorConverter, 0f, logicalDelta)
    val clock = ScrollPlayTime()
    val duration = coroutineContext[MotionDurationScale]
    // Initialize the platform scale cache before the first frame, then read the live scale.
    duration?.scaleFactor
    var finished = false
    val sample: (Long) -> Unit = { time ->
        val playTime = clock.advance(time, duration?.scaleFactor ?: 1f)
        consumed += consume(animation.getValueFromNanos(playTime) - consumed)
        finished = animation.isFinishedFromNanos(playTime)
    }
    while (!finished) withFrameNanos(sample)
    return consumed
}

/** The caller owns the mutation and nested pre/post-fling. Returns unused logical velocity. */
suspend fun MonotonicFrameClock.animateVerticalFling(
    logicalVelocity: Float,
    decay: FloatDecayAnimationSpec,
    consume: (Float) -> Float,
): Float {
    val duration = coroutineContext[MotionDurationScale]
    var leftover = logicalVelocity
    val fling = NativeVerticalFling(decay, consume) { leftover = it }
    val sample: (Long) -> Unit = { fling.frame(it, duration?.scaleFactor ?: 1f) }
    fling.start(logicalVelocity)
    try {
        if (fling.isRunning) duration?.scaleFactor
        while (fling.isRunning) withFrameNanos(sample)
    } catch (_: CancellationException) {
        leftover = fling.remainingVelocity
    } finally {
        fling.cancel()
    }
    return leftover
}
