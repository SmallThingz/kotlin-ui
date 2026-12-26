package smallthingz.ui.email

import org.junit.Assert.*
import org.junit.Test

class PassiveNoticeOwnershipTest {
    @Test fun replacingNoticeRetiresPreviousEvenIfItsFinallyRunsImmediately() {
        val owner = PassiveNoticeOwnership()
        val first = Any()
        val second = Any()
        val cancelled = mutableListOf<String>()
        owner.replace(first) {
            cancelled += "first"
            owner.finish(first)
            assertFalse(owner.dismiss(first))
        }
        owner.replace(second) { cancelled += "second"; owner.finish(second) }
        assertEquals(listOf("first"), cancelled)
        owner.finish(first)
        assertFalse(owner.dismiss(first))
        assertTrue(owner.dismiss(second))
        assertFalse(owner.dismiss(second))
        assertEquals(listOf("first", "second"), cancelled)
    }

    @Test fun finishingCurrentNoticeDoesNotCancelItOrAReplacement() {
        // Equality is insufficient: a gesture from an equal but different
        // key can never dismiss the new view.
        data class Key(val text: String)
        val owner = PassiveNoticeOwnership()
        val first = Key("same")
        val second = Key("same")
        var cancelled = 0
        owner.replace(first) { cancelled++ }
        owner.finish(first)
        assertFalse(owner.dismiss(first))
        owner.replace(second) { cancelled++ }
        owner.finish(first)
        assertFalse(owner.dismiss(first))
        assertEquals(0, cancelled)
        assertTrue(owner.dismiss(second))
        assertEquals(1, cancelled)
        assertFalse(owner.dismiss(second))
    }
}
