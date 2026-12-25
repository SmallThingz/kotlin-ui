package smallthingz.ui.email

import org.junit.Assert.*
import org.junit.Test

class MailFolderPageScopeTest {
    private data class Page(val owner: String, val folder: Int = 0, val destination: String = "archive")

    @Test fun sameFolderAndDestinationAcrossOwnersCannotReuseOldChoice() {
        val scope = MailFolderPageScope()
        val a = Page("a")
        val b = Page("b")
        assertTrue(scope.bind(a))
        assertTrue(scope.admits(a, a))
        assertFalse(scope.bind(a)) // an unchanged same-page render does not close
        assertFalse(scope.admits(a, b)) // live model switched before redraw
        assertTrue(scope.bind(b)) // drawer must close the old anchor on rebinding
        assertFalse(scope.admits(a, b))
        assertTrue(scope.admits(b, b))
        val refreshed = b.copy()
        assertEquals(b, refreshed)
        assertTrue(scope.bind(refreshed)) // equal contents, distinct page receipt
        assertFalse(scope.admits(b, refreshed))
        assertTrue(scope.admits(refreshed, refreshed))
        assertTrue(scope.bind(null)) // reader/settings/selection retire the anchor
        assertFalse(scope.admits(refreshed, refreshed))
    }
}
