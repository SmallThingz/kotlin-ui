package smallthingz.ui.email

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderSourceJobIntegrationTest {
    @Test fun retiredSamePageCleanupCannotClearReplacementForwardOrFormatJob() {
        val forward=ReaderSourceJob<Any>()
        val format=ReaderSourceJob<Any>()
        for (cell in listOf(forward,format)) {
            val old=Any()
            cell.current=old
            assertSame(old,cell.retire())
            assertNull(cell.current)
            // Cancellation of the detached handle has not finished. Same
            // message is re-shown and a replacement request owns the cell.
            val replacement=Any()
            cell.current=replacement
            assertFalse(cell.clearIf(old,1,2))
            assertFalse(cell.clearIf(replacement,1,2))
            assertSame(replacement,cell.current)
            assertTrue(cell.clearIf(replacement,2,2))
            assertNull(cell.current)
        }
    }
}
