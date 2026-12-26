package smallthingz.ui.components

import org.junit.Assert.*
import org.junit.Test

class NativeNoticeSwipePolicyTest {
    private val pending = NativeNoticeSwipePhase.Pending
    private val dragging = NativeNoticeSwipePhase.Dragging

    @Test fun axisClaimRejectsVerticalLongPressAndShortTaps() {
        assertEquals(pending, pending.move(5f, 0f, 8f, true))
        assertEquals(dragging, pending.move(-22f, 3f, 8f, true))
        val rejected = pending.move(6f, 20f, 8f, true)
        assertEquals(NativeNoticeSwipePhase.Rejected, rejected)
        assertEquals(rejected, rejected.move(200f, 0f, 8f, true))
        assertEquals(rejected, pending.move(80f, 0f, 8f, false))
        assertFalse(pending.dismiss(200f, 0f, 0f, 0f, 96f, 8f, 350f))
    }

    @Test fun bothDirectionsRequireDistanceOrAlignedVelocityAtRelease() {
        fun accept(x: Float, y: Float, vx: Float = 0f, vy: Float = 0f) =
            dragging.dismiss(x, y, vx, vy, 96f, 8f, 350f)
        assertTrue(accept(96f, 0f))
        assertTrue(accept(-110f, 3f))
        assertFalse(accept(94f, 0f))
        assertTrue(accept(-30f, 3f, -500f, 10f))
        assertTrue(accept(30f, 1f, 500f, 10f))
        assertFalse(accept(30f, 0f, -500f))
        assertFalse(accept(30f, 0f, 500f, 510f))
        assertFalse(accept(12f, 0f, 900f))
        assertFalse(accept(150f, 135f))
    }
}
