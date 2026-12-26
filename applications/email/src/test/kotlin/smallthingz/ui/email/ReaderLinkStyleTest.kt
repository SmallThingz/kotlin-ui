package smallthingz.ui.email

import org.junit.Assert.*
import org.junit.Test

class ReaderLinkStyleTest {
    @Test fun themeColorIsOpaqueAndZeroPaddedForTextAndFocus() {
        val css = ReaderLinkStyle.css(0xff0050aa.toInt())
        assertEquals(css, ReaderLinkStyle.css(0x0050aa))
        assertTrue(css.startsWith("a{color:#0050aa}"))
        assertTrue(css.contains("a[href]:focus-visible{outline:2px solid #0050aa;outline-offset:2px}"))
    }

    @Test fun paddedActionsFitWithoutTurningInlineLinksIntoButtons() {
        val css = ReaderLinkStyle.css(0)
        val rules = css.substringAfter("a[href]{").substringBefore('}').split(';')
        assertTrue(rules.containsAll(listOf("box-sizing:border-box", "max-width:100%",
            "min-width:0", "overflow-wrap:anywhere", "text-underline-offset:0.16em")))
        for (forbidden in listOf("display:", "white-space:", "background:", "text-decoration:", "!important")) {
            assertFalse(forbidden, css.contains(forbidden))
        }
    }
}
