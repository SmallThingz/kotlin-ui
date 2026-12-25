package smallthingz.ui.email

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RendererLeaseIntegrationTest {
    @Test fun rendererLossThenFinishOwnsOnlyOneDisposalAndNotTheReplacement() {
        val lease = RendererLease<Any>()
        val lost = Any()
        lease.admit(lost)
        assertSame(lost, lease.take(lost))
        assertNull(lease.current)
        assertNull(lease.take(lost))
        val replacement = Any()
        lease.admit(replacement)
        assertNull(lease.take(lost))
        assertSame(replacement, lease.current)
        assertSame(replacement, lease.take(replacement))
        assertNull(lease.take(replacement))
    }

    @Test fun separateReaderAndPrintRenderersRetireIndependently() {
        val reader = RendererLease<Any>()
        val print = RendererLease<Any>()
        val viewed = Any()
        val printed = Any()
        reader.admit(viewed)
        print.admit(printed)
        assertNull(reader.take(printed))
        assertSame(printed, print.take(printed))
        assertSame(viewed, reader.current)
        assertNull(print.current)
        assertSame(viewed, reader.take(viewed))
    }
}
