package smallthingz.ui.email

/** UI-thread lease for a passive notice's timer and exact swipe owner. */
class PassiveNoticeOwnership {
    private data class Entry(val key: Any, val cancel: () -> Unit)
    private var active: Entry? = null

    fun replace(key: Any, cancel: () -> Unit) {
        val previous = active
        require(previous?.key !== key) { "Notice replacements require a fresh identity" }
        // Publish before cancelling; the old coroutine's finally may run
        // immediately and must not retire this new notice.
        active = Entry(key, cancel)
        previous?.cancel?.invoke()
    }

    fun dismiss(key: Any): Boolean {
        val current = active ?: return false
        if (current.key !== key) return false
        active = null
        current.cancel()
        return true
    }

    fun finish(key: Any) {
        if (active?.key === key) active = null
    }
}
