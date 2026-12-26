package smallthingz.ui.email

import org.junit.Assert.*
import org.junit.Test

class MailboxPresentationTest {
    @Test fun drawerAnnouncesExactCountsAndDistinguishesUnknownFromZero() {
        val format = java.text.NumberFormat.getIntegerInstance(java.util.Locale.US)
        assertEquals("0 unread in Inbox, Starred count unavailable",
            MailAccountCounts(unread = 0).spokenCounts(format))
        assertEquals("Inbox unread count unavailable, 12,345 starred",
            MailAccountCounts(unread = -1, starred = 12345).spokenCounts(format))
    }

    @Test fun realTitleRoomWinsOverWindowWidth() {
        assertTrue(shouldStackMailHeader(55, 28f) { 220f })
        assertFalse(shouldStackMailHeader(55, 28f) { 55f })
        assertTrue(shouldStackMailHeader(0, 14f) { 1f })
        assertFalse(shouldStackMailHeader(112, 14f) { error("unnecessary text measurement") })
    }

    @Test fun reserveNavigationAndOverflowBeforeInlineActions() {
        for (d in 1..4) {
            val regular = mailboxHeadingWidth(d.toFloat(), 1f)
            val large = mailboxHeadingWidth(d.toFloat(), 2f)
            assertEquals(64 * d, regular)
            assertEquals(96 * d, large)
            fun slots(width: Int, heading: Int) = mailboxSlots(width * d - heading, 48 * d, true, 2)
            assertEquals(0, slots(170, regular))
            assertEquals(1, slots(224, regular))
            assertEquals(0, slots(224, large))
            assertEquals(1, slots(256, large))
            assertEquals(2, slots(320, large))
            assertEquals(2, mailboxSlots(144 * d, 48 * d, false, 2))
        }
    }
}
