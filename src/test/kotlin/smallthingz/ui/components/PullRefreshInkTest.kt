// SPDX-License-Identifier: Apache-2.0
package smallthingz.ui.components

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test
import smallthingz.ui.animation.CapturedFrameClock
import smallthingz.ui.animation.core.LinearEasing
import smallthingz.ui.animation.core.tween

class PullRefreshInkTest {
    private val fade = tween<Float>(100, easing = LinearEasing)

    @Test fun detachedBindsUseLatestOpacityWithoutFrames() = runBlocking {
        val clock = CapturedFrameClock()
        val ink = PullRefreshInk(CoroutineScope(coroutineContext + clock), .3f) { fail() }
        ink.bind(1f, fade)
        ink.bind(.5f, fade)
        yield()
        assertEquals(0, clock.pendingCount)
        ink.attach()
        assertEquals(.5f, ink.value, 0f)
        ink.detach()
    }

    @Test fun reattachAfterInterruptedFadeRestoresTargetAndIgnoresCapturedFrame() = runBlocking {
        val clock = CapturedFrameClock()
        var draws = 0
        val ink = PullRefreshInk(CoroutineScope(coroutineContext + clock), .3f) { draws++ }
        ink.attach()
        ink.bind(1f, fade)
        yield()
        clock.frame(0L)
        yield()
        clock.frame(50_000_000L)
        yield()
        assertEquals(.65f, ink.value, .001f)
        val stale = clock.capture()
        val before = draws
        ink.detach()
        ink.attach()
        ink.bind(1f, fade)
        stale(80_000_000L)
        yield()
        assertEquals(1f, ink.value, 0f)
        assertEquals(before, draws)
        assertEquals(0, clock.pendingCount)
        ink.detach()
    }

    @Test fun detachBeforeQueuedReversalStartsRetiresBothRequests() = runBlocking {
        val clock = CapturedFrameClock()
        val ink = PullRefreshInk(CoroutineScope(coroutineContext + clock), .3f) { fail() }
        ink.attach()
        ink.bind(1f, fade)
        yield()
        assertEquals(1, clock.pendingCount)
        ink.bind(.3f, fade)
        ink.detach()
        ink.attach()
        yield()
        assertEquals(.3f, ink.value, 0f)
        assertEquals(0, clock.pendingCount)
        ink.detach()
    }
}
