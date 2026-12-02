package smallthingz.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import smallthingz.ui.reverb.ReverbTransferProgress
import smallthingz.ui.reverb.ReverbTransferSettings
import java.lang.reflect.Modifier

class ReverbTransferLegacyAbiTest {
    @Test fun transferBinderRetainsLegacyAndTypedJvmDescriptors() {
        val settings = ReverbTransferSettings::class.java
        val values = List::class.java
        val progress = ReverbTransferProgress::class.java
        assertEquals(Void.TYPE, settings.getMethod("bind", values, String::class.java).returnType)
        assertEquals(Void.TYPE, settings.getMethod("bind", values, progress).returnType)
        val bridge = settings.getMethod(
            "bind\$default", settings, values, progress, Int::class.javaPrimitiveType!!, Any::class.java,
        )
        assertEquals(Void.TYPE, bridge.returnType)
        assertTrue(bridge.isSynthetic)
        assertTrue(Modifier.isStatic(bridge.modifiers))
    }
}
