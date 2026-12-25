package smallthingz.ui.reverb

import smallthingz.ui.reverb.ReverbBrowserPanelSwipePhase.CANCELED
import smallthingz.ui.reverb.ReverbBrowserPanelSwipePhase.DRAGGING
import smallthingz.ui.reverb.ReverbBrowserPanelSwipePhase.IDLE
import smallthingz.ui.reverb.ReverbBrowserPanelSwipePhase.PENDING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserTabSwipeTest {
    @Test
    fun movementBelowTouchSlopLeavesNormalTapsAlone() {
        val phase = PENDING.move(8f, 0f, 8f, beforeLongPress = true, eligible = true)
        assertEquals(PENDING, phase)
        assertFalse(phase.ownsTouch)
        assertEquals(0, phase.release(8f, 0f, 0f, 56f, 8f, 350f, eligible = true))
    }

    @Test
    fun verticalAndDiagonalDragsStayAvailableForScrolling() {
        val vertical = PENDING.move(2f, 32f, 8f, beforeLongPress = true, eligible = true)
        val diagonal = PENDING.move(16f, 14f, 8f, beforeLongPress = true, eligible = true)
        assertEquals(IDLE, vertical)
        assertEquals(IDLE, diagonal)
        assertFalse(vertical.ownsTouch)
        assertEquals(IDLE, vertical.move(-80f, 4f, 8f, beforeLongPress = true, eligible = true))
        assertEquals(DRAGGING, PENDING.move(-16f, 4f, 8f, beforeLongPress = true, eligible = true))
    }

    @Test
    fun aLongPressDoesNotStartASwipe() {
        assertEquals(IDLE, PENDING.move(-16f, 4f, 8f, beforeLongPress = false, eligible = true))
    }

    @Test
    fun cancellationAfterClaimKeepsTheChildCanceledAndPreventsCompletion() {
        val phase = DRAGGING.cancel()
        assertEquals(CANCELED, phase)
        assertTrue(phase.ownsTouch)
        assertEquals(CANCELED, phase.move(80f, 0f, 8f, beforeLongPress = true, eligible = true))
        assertEquals(0, phase.release(80f, 500f, 0f, 56f, 8f, 350f, eligible = true))
        assertEquals(IDLE, PENDING.cancel())
    }

    @Test
    fun editorFocusBeforeTakeoverLeavesThePendingGestureWithTheEditor() {
        val pending = PENDING.move(4f, 0f, 8f, beforeLongPress = true, eligible = true)
        val afterFocus = pending.move(24f, 0f, 8f, beforeLongPress = true, eligible = false)
        assertEquals(IDLE, afterFocus)
        assertFalse(afterFocus.ownsTouch)
        assertEquals(IDLE, afterFocus.move(48f, 0f, 8f, beforeLongPress = true, eligible = true))
    }

    @Test
    fun editorFocusAfterTakeoverCancelsTheSwitchEvenIfFocusClearsAgain() {
        val dragging = PENDING.move(24f, 0f, 8f, beforeLongPress = true, eligible = true)
        val afterFocus = dragging.move(48f, 0f, 8f, beforeLongPress = true, eligible = false)
        assertEquals(CANCELED, afterFocus)
        assertEquals(0, afterFocus.release(80f, 400f, 0f, 56f, 8f, 350f, eligible = true))
        assertEquals(0, dragging.release(80f, 400f, 0f, 56f, 8f, 350f, eligible = false))
    }

    @Test
    fun aLongDragCommitsInItsDisplacementDirection() {
        assertEquals(-1, DRAGGING.release(-56f, 0f, 0f, 56f, 8f, 350f, eligible = true))
        assertEquals(1, DRAGGING.release(56f, 0f, 0f, 56f, 8f, 350f, eligible = true))
        assertEquals(0, DRAGGING.release(55f, 0f, 0f, 56f, 8f, 350f, eligible = true))
    }

    @Test
    fun aShortFlingNeedsEnoughTravelAndMatchingHorizontalVelocity() {
        assertEquals(1, DRAGGING.release(20f, 400f, 120f, 56f, 8f, 350f, eligible = true))
        assertEquals(-1, DRAGGING.release(-20f, -400f, 120f, 56f, 8f, 350f, eligible = true))
        assertEquals(0, DRAGGING.release(12f, 400f, 0f, 56f, 8f, 350f, eligible = true))
        assertEquals(0, DRAGGING.release(20f, -400f, 0f, 56f, 8f, 350f, eligible = true))
        assertEquals(0, DRAGGING.release(20f, 400f, 350f, 56f, 8f, 350f, eligible = true))
    }
}
