package smallthingz.ui.email

/** A menu belongs to one admitted page object, never just a numeric folder or label.
 * A refreshed replacement conservatively retires even if it represents the same mailbox. */
internal class MailFolderPageScope {
    private var bound: Any? = null
    fun bind(page: Any?): Boolean {
        if (bound === page) return false
        bound = page
        return true
    }
    fun admits(opened: Any, live: Any?): Boolean = bound === opened && live === opened
}
