package smallthingz.ui.scroll

import org.junit.Assert.*
import org.junit.Test

class NativePendingListPositionTest {
    @Test fun keyedPlacementSurvivesEmptyLayoutAndRetainsOffsetAcrossReorders() {
        val positions = NativePendingListPosition(null)
        positions.request(NativeListSavedPosition(2, 17), "target")
        assertNull(positions.pendingForPlacement(0) { -1 })
        positions.placed(null)
        assertEquals("target", positions.requestedKey)
        assertEquals(NativeListSavedPosition(1, 17), positions.pendingForPlacement(3) { 1 })
        val placed = positions.pendingForPlacement(3) { 0 }
        assertEquals(NativeListSavedPosition(0, 17), placed)
        positions.placed(placed)
        assertFalse(positions.hasKeyedRequest)
        assertNull(positions.pendingForPlacement(3) { 2 })
    }

    @Test fun missingKeyInPopulatedCatalogRetiresRequest() {
        val positions = NativePendingListPosition(null)
        positions.request(NativeListSavedPosition(1, 17), "removed")
        assertNull(positions.pendingForPlacement(3) { -1 })
        assertFalse(positions.hasKeyedRequest)
    }
}
