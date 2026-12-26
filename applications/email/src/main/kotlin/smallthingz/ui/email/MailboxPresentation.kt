package smallthingz.ui.email

import java.text.NumberFormat
import kotlin.math.roundToInt

/** Nullable values mean the server has not verified that account count. */
data class MailAccountCounts(val unread: Long? = null, val starred: Long? = null, val observedAtMillis: Long? = null)

internal fun MailAccountCounts.spokenCounts(numbers: NumberFormat): String {
    val inbox = unread?.takeIf { it >= 0 }?.let { "${numbers.format(it)} unread in Inbox" }
        ?: "Inbox unread count unavailable"
    val stars = starred?.takeIf { it >= 0 }?.let { "${numbers.format(it)} starred" }
        ?: "Starred count unavailable"
    return "$inbox, $stars"
}

/** Decide from measured space after the avatar, badges and localized time.
 * Avoid shaping the entire subject again when eight em already fit. */
internal inline fun shouldStackMailHeader(room: Int, textSize: Float, desiredTitle: () -> Float): Boolean =
    room < 8f * textSize && desiredTitle() > room

internal fun mailboxHeadingWidth(density: Float, fontScale: Float): Int =
    ((32f + 32f * fontScale.coerceIn(1f, 2f)) * density).roundToInt()

internal fun mailboxSlots(available: Int, slot: Int, navigation: Boolean, actions: Int): Int =
    (available / slot - 1 - (if (navigation) 1 else 0)).coerceIn(0, actions)
