package smallthingz.ui.email

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderPrintAdmissionIntegrationTest {
    @Test fun staleReaderCannotHandOffAfterBackgroundBackOrSamePageReopen() {
        val message = Any()
        val admitted = ReaderPrintAdmission(message, 4)
        assertTrue(admitted.admits(message, 4))
        // Active page is null while reader hidden/back/settings/paused.
        assertFalse(admitted.admits(null, 4))
        // Same object may reappear after a view retirement.
        assertFalse(admitted.admits(message, 5))
        assertFalse(admitted.admits(Any(), 4))
        val reopened = ReaderPrintAdmission(message, 5)
        assertTrue(reopened.admits(message, 5))
    }
}
