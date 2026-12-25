package smallthingz.ui.zfm

import org.junit.Assert.assertEquals
import org.junit.Test

class ZfmChooserFocusedAnchorTest {
    private val rows = listOf(ZfmChooserRootBounds("edge", 280, 295), ZfmChooserRootBounds("focus", 300, 350))

    @Test fun onePixelAtTheBottomRevealsThePreviouslyFullyVisibleFocusOwner() {
        val anchor = ZfmChooserAnchors.capture(rows, 100, 270, false, clipBottom = 20, focusedKey = "focus")
        assertEquals(listOf("focus", "edge"), anchor.visible.map { it.key })
        // The visible bottom is 301; moving 49px reveals the other 49px.
        assertEquals(149, ZfmChooserAnchors.restore(anchor, rows, 310, 221, 10, 20, "focus"))
        assertEquals(120, ZfmChooserAnchors.restore(anchor, rows, 120, 221, 10, 20, "focus"))
        assertEquals(100, ZfmChooserAnchors.restore(anchor, rows, 310, 270, 10, 20, "focus"))
    }

    @Test fun onePixelAtTheTopRevealsTheOwnerWhenItExactlyFitsBetweenThePads() {
        val root = listOf(ZfmChooserRootBounds("focus", 120, 170))
        val anchor = ZfmChooserAnchors.capture(root, 100, 100, true, clipTop = 20, focusedKey = "focus")
        // The viewport starts at 169. Scroll 51 puts its top and bottom at 120 and 170.
        assertEquals(51, ZfmChooserAnchors.restore(anchor, root, 310, 129, 69, 10, "focus"))
    }

    @Test fun formerlyClippedOrNowOversizedFocusOwnerKeepsItsPartialOffset() {
        val clipped = ZfmChooserAnchors.capture(rows, 100, 269, false, clipBottom = 20, focusedKey = "focus")
        assertEquals(100, ZfmChooserAnchors.restore(clipped, rows, 310, 221, 10, 20, "focus"))

        val full = ZfmChooserAnchors.capture(rows, 100, 270, false, clipBottom = 20, focusedKey = "focus")
        // Only 49px of usable height for the 50px row; the existing pixel stays anchored.
        assertEquals(100, ZfmChooserAnchors.restore(full, rows, 310, 221, 152, 20, "focus"))
    }

    @Test fun fullVisibilityPreferenceDoesNotTransferAfterFocusLossOrRemoval() {
        val anchor = ZfmChooserAnchors.capture(rows, 100, 270, false, clipBottom = 20, focusedKey = "focus")
        assertEquals(100, ZfmChooserAnchors.restore(anchor, rows, 310, 221, 10, 20, currentFocusKey = null))
        assertEquals(100, ZfmChooserAnchors.restore(anchor, rows.take(1), 310, 181, currentFocusKey = "edge"))

        val ordinary = ZfmChooserAnchors.capture(rows, 100, 270, true, clipBottom = 20)
        assertEquals(100, ZfmChooserAnchors.restore(ordinary, rows, 310, 221, 10, 20, currentFocusKey = "focus"))
    }
}
