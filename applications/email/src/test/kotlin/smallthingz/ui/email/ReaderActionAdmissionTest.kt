package smallthingz.ui.email

import org.junit.Assert.*
import org.junit.Test

class ReaderActionAdmissionTest {
    @Test fun visibleCurrentPageAllowsPresentationDuringMailboxTransportOnly() {
        val current = Any()
        assertSame(current, admittedReaderPage(current, current, true, true, ReaderActionScope.Presentation))
        assertNull(admittedReaderPage(current, current, true, true, ReaderActionScope.EngineOrCompose))
        assertSame(current, admittedReaderPage(current, current, true, false, ReaderActionScope.EngineOrCompose))
    }

    @Test fun presentationReceiptStillRejectsReplacedHiddenAndRetiredReader() {
        val current = Any()
        val receipt = ReaderPrintAdmission(current, 3)
        fun active(selected: Any?, shown: Boolean) =
            admittedReaderPage(current, selected, shown, true, ReaderActionScope.Presentation)
        assertTrue(receipt.admits(active(current, true), 3))
        assertFalse(receipt.admits(active(Any(), true), 3))
        assertFalse(receipt.admits(active(current, false), 3))
        assertFalse(receipt.admits(active(null, true), 3))
        assertFalse(receipt.admits(active(current, true), 4))
    }
}
