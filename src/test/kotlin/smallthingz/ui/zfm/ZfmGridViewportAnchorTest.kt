package smallthingz.ui.zfm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZfmGridViewportAnchorTest {
    private fun select(
        rows: List<ZfmGridViewportRow>,
        reverse: Boolean,
        top: Int = 0,
        bottom: Int = 190,
        eligible: Set<Int> = rows.map { it.index }.toSet(),
    ) = ZfmGridViewportAnchor.select(rows, eligible, top, bottom, reverse)

    @Test fun partialRowsAtBothEndsYieldToFullRowAtLogicalStart() {
        val rows = listOf(
            ZfmGridViewportRow(0, -25, 35),
            ZfmGridViewportRow(1, 35, 95),
            ZfmGridViewportRow(2, 95, 155),
            ZfmGridViewportRow(3, 155, 215),
        )
        assertEquals(2, select(rows, reverse = true))
        assertEquals(1, select(rows, reverse = false))
    }

    @Test fun ineligibleHeaderAndFooterCannotBecomeFileAnchor() {
        val rows = listOf(
            ZfmGridViewportRow(0, 0, 30),
            ZfmGridViewportRow(1, 30, 90),
            ZfmGridViewportRow(2, 90, 150),
            ZfmGridViewportRow(3, 150, 190),
        )
        assertEquals(1, select(rows, reverse = false, eligible = setOf(1, 2)))
        assertEquals(2, select(rows, reverse = true, eligible = setOf(1, 2)))
        assertNull(select(rows, reverse = true, eligible = setOf(4)))
    }

    @Test fun evenSmallFullyVisibleItemOutranksLargerPartialIntersection() {
        val rows = listOf(ZfmGridViewportRow(0, -100, 150), ZfmGridViewportRow(1, 80, 120))
        for (reverse in listOf(false, true)) assertEquals(1, select(rows, reverse))
    }

    @Test fun fallbackUsesGreatestIntersectionBeforeLogicalEdge() {
        val rows = listOf(ZfmGridViewportRow(0, -90, 70), ZfmGridViewportRow(1, 65, 130))
        for (reverse in listOf(false, true)) assertEquals(0, select(rows, reverse, bottom = 100))
    }

    @Test fun tiedPartialIntersectionsPreferTheLogicalEdge() {
        val rows = listOf(ZfmGridViewportRow(0, -30, 40), ZfmGridViewportRow(1, 60, 120))
        assertEquals(0, select(rows, reverse = false, bottom = 100))
        assertEquals(1, select(rows, reverse = true, bottom = 100))
    }

    @Test fun clippingBothEndsChangesVisibilityWithoutChangingOriginalBounds() {
        val rows = listOf(
            ZfmGridViewportRow(0, 0, 30),
            ZfmGridViewportRow(1, 30, 70),
            ZfmGridViewportRow(2, 70, 100),
        )
        for (reverse in listOf(false, true)) {
            assertEquals(1, select(rows, reverse, top = 20, bottom = 80))
        }
        assertEquals(ZfmGridViewportRow(0, 0, 30), rows.first())
        assertEquals(ZfmGridViewportRow(2, 70, 100), rows.last())
    }

    @Test fun clippingFallbackCountsOnlyTheIntersection() {
        val rows = listOf(ZfmGridViewportRow(0, 0, 40), ZfmGridViewportRow(1, 40, 100))
        for (reverse in listOf(false, true)) {
            assertEquals(1, select(rows, reverse, top = 20, bottom = 80))
        }
    }

    @Test fun negativeClipEdgesClampToZeroAndCollapsedWindowsReturnNull() {
        val rows = listOf(ZfmGridViewportRow(0, -5, 5), ZfmGridViewportRow(1, 90, 105))
        for (reverse in listOf(false, true)) {
            assertEquals(1, select(rows, reverse, top = -20, bottom = 100))
            assertNull(select(rows, reverse, top = -20, bottom = -1))
            assertNull(select(rows, reverse, top = 20, bottom = 20))
            assertNull(select(rows, reverse, top = 50, bottom = 20))
        }
    }

    @Test fun invalidOffscreenAndEdgeTouchingItemsAreIgnored() {
        val rows = listOf(
            ZfmGridViewportRow(-1, 10, 40),
            ZfmGridViewportRow(0, 30, 30),
            ZfmGridViewportRow(1, 50, 40),
            ZfmGridViewportRow(2, -50, 0),
            ZfmGridViewportRow(3, 100, 150),
            ZfmGridViewportRow(4, 150, 200),
        )
        for (reverse in listOf(false, true)) assertNull(select(rows, reverse, bottom = 100))
    }

    @Test fun exactViewportEdgesAreFullyVisible() {
        val rows = listOf(ZfmGridViewportRow(7, 20, 80))
        for (reverse in listOf(false, true)) {
            assertEquals(7, select(rows, reverse, top = 20, bottom = 80))
        }
    }

    @Test fun sameGridRowUsesSmallestEligibleIndexRegardlessOfIterationOrder() {
        val rows = listOf(ZfmGridViewportRow(7, 30, 90), ZfmGridViewportRow(3, 30, 90))
        for (reverse in listOf(false, true)) {
            assertEquals(3, select(rows, reverse))
            assertEquals(3, select(rows.reversed(), reverse))
            assertEquals(7, select(rows, reverse, eligible = setOf(7)))
        }
    }

    @Test fun emptyRowsOrEligibleSetHaveNoAnchor() {
        assertNull(select(emptyList(), reverse = false))
        assertNull(select(emptyList(), reverse = true))
        val rows = listOf(ZfmGridViewportRow(0, 0, 50))
        assertNull(select(rows, reverse = true, eligible = emptySet()))
    }

    @Test fun extremeBoundsDoNotOverflowIntersectionOrCreatePhantomFullRows() {
        val rows = listOf(
            ZfmGridViewportRow(0, Int.MIN_VALUE, Int.MAX_VALUE),
            ZfmGridViewportRow(1, Int.MAX_VALUE - 1, Int.MAX_VALUE),
        )
        for (reverse in listOf(false, true)) {
            assertEquals(1, select(rows, reverse, top = Int.MIN_VALUE, bottom = Int.MAX_VALUE))
            assertEquals(0, select(rows.take(1), reverse, top = Int.MIN_VALUE, bottom = Int.MAX_VALUE))
        }
    }
}
