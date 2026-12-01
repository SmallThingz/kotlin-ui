package smallthingz.ui.zfm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZfmHomeWideGeometryTest {
    @Test fun landscapePhoneLeavesThreeReadableCategoryCells() {
        // 440 dpi. Use the space inside the Home padding and system insets.
        assertEquals(ZfmHomePaneWidths(770, 1428), zfmHomePaneWidths(
            landscape = true, contentWidth = 2220, viewportHeight = 827,
            minimumViewportHeight = 660, leadingWidth = 770, minimumCategoryWidth = 462, gap = 22,
        ))
    }

    @Test fun portraitShortWindowAndLargeTextKeepOneScrollableColumn() {
        assertNull(zfmHomePaneWidths(false, 2220, 827, 660, 770, 462, 22))
        assertNull(zfmHomePaneWidths(true, 2220, 659, 660, 770, 462, 22))
        assertNull(zfmHomePaneWidths(true, 2177, 827, 660, 770, 462, 22))
        assertNull(zfmHomePaneWidths(true, 2220, 827, 1320, 1540, 924, 22))
    }
}
