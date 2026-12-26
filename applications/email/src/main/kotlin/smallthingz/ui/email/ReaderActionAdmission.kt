package smallthingz.ui.email

/** Independent presentation must not wait behind mailbox transport. Composer
 * and native source requests retain the stricter engine admission. */
enum class ReaderActionScope { Presentation, EngineOrCompose }

fun <T : Any> admittedReaderPage(
    current: T?, selected: T?, visible: Boolean, busy: Boolean, scope: ReaderActionScope
): T? = current?.takeIf {
    it === selected && visible && (scope == ReaderActionScope.Presentation || !busy)
}
