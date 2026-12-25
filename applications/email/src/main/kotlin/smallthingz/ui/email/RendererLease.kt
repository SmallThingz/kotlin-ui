package smallthingz.ui.email

/** UI-thread-only ownership for a non-reusable renderer. Clear the exact
 * reference before invoking any external disposal callback. */
class RendererLease<T : Any> {
    var current: T? = null
        private set

    fun admit(renderer: T) {
        check(current == null)
        current = renderer
    }

    fun take(expected: T): T? {
        if (current !== expected) return null
        current = null
        return expected
    }
}
