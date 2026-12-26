package smallthingz.ui.email

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderResponsiveReceiptTest {
    @Test fun rejectsStaleMessageThemeWidthAndDisplayOwner() {
        val page=Any()
        val mobile=ReaderPane(360,false)
        val receipt=ReaderResponsiveReceipt(page,7L,3L,mobile,"default")
        assertTrue(receipt.admits(page,7L,3L,mobile,"default",true))
        assertFalse(receipt.admits(Any(),7L,3L,mobile,"default",true))
        assertFalse(receipt.admits(page,8L,3L,mobile,"default",true))
        assertFalse(receipt.admits(page,7L,4L,mobile,"default",true))
        assertFalse(receipt.admits(page,7L,3L,ReaderPane(420,false),"default",true))
        assertFalse(receipt.admits(page,7L,3L,ReaderPane(360,true),"default",true))
        assertFalse(receipt.admits(page,7L,3L,mobile,"mobile",true))
        assertFalse(receipt.admits(page,7L,3L,mobile,"default",false))
    }

    @Test fun failedRequestReleasesOnlyItsExactPaneForNaturalRetry() {
        val page=Any();val job=Any();val replacement=Any()
        val mobile=ReaderPane(360,false)
        val receipt=ReaderResponsiveReceipt(page,7L,3L,mobile,"default")
        assertTrue(receipt.ownsRequest(page,3L,mobile,job,job))
        assertFalse(receipt.ownsRequest(page,3L,mobile,replacement,job))
        assertFalse(receipt.ownsRequest(page,3L,mobile,null,job))
        assertFalse(receipt.ownsRequest(page,3L,mobile,null,null))
        assertFalse(receipt.ownsRequest(Any(),3L,mobile,job,job))
        assertFalse(receipt.ownsRequest(page,4L,mobile,job,job))
        assertFalse(receipt.ownsRequest(page,3L,ReaderPane(420,false),job,job))
        var latch:ReaderPane?=mobile
        if(receipt.ownsRequest(page,3L,latch,job,job))latch=null
        // The next natural layout at the same pane sees a fresh admission.
        assertTrue(latch!=mobile)
    }
}
