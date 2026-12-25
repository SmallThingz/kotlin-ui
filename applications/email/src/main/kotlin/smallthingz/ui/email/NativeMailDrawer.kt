package smallthingz.ui.email

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import smallthingz.ui.R
import smallthingz.ui.common.DropdownContent
import smallthingz.ui.components.NativeBadge
import smallthingz.ui.components.NativeBadgeStyle
import smallthingz.ui.components.NativeDecorativeIconView
import smallthingz.ui.components.NativeDropdownChoicePresentation
import smallthingz.ui.components.NativeDropdownFooter
import smallthingz.ui.components.NativeDropdownOptionContent
import smallthingz.ui.components.NativeSurfaceStyle
import java.text.BreakIterator
import java.text.NumberFormat
import kotlin.math.roundToInt

private val accountTones = listOf(
    0xffD4E6FF.toInt() to 0xff204E82.toInt(),
    0xffD0EFEA.toInt() to 0xff145A53.toInt(),
    0xffFBE2CB.toInt() to 0xff7C421C.toInt(),
    0xffE6DEFA.toInt() to 0xff513B82.toInt(),
    0xffF9DCE5.toInt() to 0xff80314F.toInt(),
    0xffD9EDD1.toInt() to 0xff335F2A.toInt(),
    0xffF7E9BE.toInt() to 0xff675011.toInt(),
    0xffD3EDF9.toInt() to 0xff1B546D.toInt(),
    0xffF3DEF7.toInt() to 0xff6B3872.toInt(),
    0xffFADDD6.toInt() to 0xff843E30.toInt(),
    0xffE4E6FB.toInt() to 0xff3D4682.toInt(),
    0xffDCE9DF.toInt() to 0xff345942.toInt(),
)

// Same normalized UTF-16 hash and tone pairs as the desktop account action.
internal fun accountTone(email: String) =
    accountTones[(email.trim().lowercase().hashCode() and Int.MAX_VALUE) % accountTones.size]

/** Nullable values mean the server has not verified that account count. */
data class MailAccountCounts(val unread: Long? = null, val starred: Long? = null, val observedAtMillis: Long? = null)

/** The account action and folder heading each own their existing toolbar anchor. */
class NativeMailDrawer(private val toolbar: NativeMailToolbar) : AutoCloseable {
    private val context = toolbar.context
    private val colors = context.nativeColorScheme()
    private val numbers = NumberFormat.getIntegerInstance(context.resources.configuration.locales[0])
    private val accountMenu = MailChoiceDropdown(toolbar.navigationAnchor)
    private val fallbackMenu = MailChoiceDropdown(toolbar)
    private val folderMenu = MailChoiceDropdown(toolbar.folderAnchor)
    private val accountAnchor = HomeMenuAnchor(toolbar.accountAccessibilityAnchor) { accountMenu.isShowing }
    private val folderAnchor = HomeMenuAnchor(toolbar.folderAnchor) { folderMenu.isShowing }
    private var presented: String? = null
    private val folderPage = MailFolderPageScope()

    fun bind(user: String?, chooseFolder: (() -> Unit)?, page: Any? = null) {
        val scopedChoice = chooseFolder.takeIf { page != null }
        if (folderPage.bind(page.takeIf { scopedChoice != null })) folderMenu.close()
        if (user.isNullOrBlank()) accountAnchor.unbind() else {
            accountAnchor.bind()
            accountAnchor.setSelection(user)
        }
        if (presented != user) {
            presented = user
            toolbar.setNavigationAvatar(when {
                user.isNullOrBlank() -> null
                user == "Unified inbox" -> icon(R.drawable.ic_group).apply {
                    val side = (48f * resources.displayMetrics.density).roundToInt()
                    layoutParams = FrameLayout.LayoutParams(side, side)
                }
                else -> avatar(user, false)
            })
        }
        if (scopedChoice == null) folderAnchor.unbind() else folderAnchor.bind()
        toolbar.setFolderClickListener(scopedChoice)
    }

    fun accounts(labels: List<String>, selected: Int, counts: (Int) -> MailAccountCounts,
                 add: () -> Unit, unified: () -> Unit, select: (Int) -> Unit) {
        close()
        val chooser = if (toolbar.navigationAnchor.isShown) accountMenu else fallbackMenu
        val users = labels.map { it.substringBefore(" · ") }
        val duplicate = users.groupingBy { it }.eachCount()
        val all = labels.size
        chooser.show(DropdownContent("Account list", selected, (0..all).toList()) { i ->
            when {
                i == all -> "Unified inbox"
                labels[i].endsWith(" · Sign in") || duplicate[users[i]] != 1 -> labels[i]
                else -> users[i]
            }
        }, NativeDropdownChoicePresentation(minimumWidthDp = 280, alignLeadingToAnchor = chooser === accountMenu, optionContent = { i, previous ->
            if (i == all) accountOption(previous?.leading ?: icon(R.drawable.ic_group), counts(i), previous)
            else accountOption(previous?.leading ?: avatar(users[i], true), counts(i), previous)
        }, footer = NativeDropdownFooter("Add account", { icon(R.drawable.ic_person_add) }) {
            if (chooser.admitsInput()) add()
        }), showSelectionMark = false) { i ->
            if (i == all) unified() else select(i)
        }
    }

    fun refreshAccountCounts() {
        accountMenu.refresh()
        fallbackMenu.refresh()
    }

    private fun accountOption(leading: View, counts: MailAccountCounts, previous: NativeDropdownOptionContent?): NativeDropdownOptionContent {
        fun badge() = NativeBadge(context, colors.pageControls,
            NativeBadgeStyle(surface = NativeSurfaceStyle(Color.TRANSPARENT), iconSizeDp = 12f,
                horizontalPaddingDp = 0f, verticalPaddingDp = 0f, singleLine = true))
        val row = (previous?.trailing as? LinearLayout)?.takeIf {
            it.childCount == 2 && it.getChildAt(0) is NativeBadge && it.getChildAt(1) is NativeBadge
        } ?: LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            isBaselineAligned = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(badge(), LinearLayout.LayoutParams(-2, -2))
            addView(badge(), LinearLayout.LayoutParams(-2, -2).apply {
                marginStart = (8f * resources.displayMetrics.density).roundToInt()
            })
        }
        fun visible(value: Long?) = value?.takeIf { it >= 0 }?.let { numbers.format(it) } ?: "—"
        (row.getChildAt(0) as NativeBadge).setContent(context.getDrawable(R.drawable.ic_mark_email_unread), visible(counts.unread))
        (row.getChildAt(1) as NativeBadge).setContent(context.getDrawable(R.drawable.message_list_star_filled), visible(counts.starred))
        val unread = counts.unread?.takeIf { it >= 0 }?.let { "${numbers.format(it)} Inbox unread" } ?: "Inbox unread count unavailable"
        val starred = counts.starred?.takeIf { it >= 0 }?.let { "${numbers.format(it)} starred" } ?: "Starred count unavailable"
        val observed = counts.observedAtMillis?.takeIf { it > 0 }?.let {
            android.text.format.DateUtils.formatDateTime(context, it,
                android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_TIME)
        }
        val description = if (observed == null) "$unread, $starred" else "$unread, $starred, last checked $observed"
        return NativeDropdownOptionContent(leading, row, description)
    }

    fun admitsFolderPage(opened: Any, live: Any?): Boolean = folderPage.admits(opened, live)

    fun folders(page: Any, labels: List<String>, selected: Int, unread: (Int) -> Int, select: (Int) -> Unit) {
        if (!folderPage.admits(page, page)) return
        close()
        folderMenu.show(DropdownContent(context.getString(R.string.choose_folder_title), selected,
            labels.indices.toList()) { labels[it] },
            NativeDropdownChoicePresentation(minimumWidthDp = 280, optionContent = { i, previous ->
                option(previous?.leading ?: icon(folderIcon(labels[i])), unread(i), previous)
            })) { if (it != selected && folderPage.admits(page, page)) select(it) }
    }

    private fun option(leading: View, unread: Int, previous: NativeDropdownOptionContent?): NativeDropdownOptionContent {
        if (unread <= 0) return NativeDropdownOptionContent(leading, null, null)
        val badge = previous?.trailing as? NativeBadge ?: NativeBadge(context, colors.pageControls,
            NativeBadgeStyle(surface = NativeSurfaceStyle(Color.TRANSPARENT), iconSizeDp = 12f,
                horizontalPaddingDp = 0f, verticalPaddingDp = 0f, singleLine = true))
        val count = when {
            unread > 1000 -> "1k+"
            unread > 99 -> "99+"
            else -> numbers.format(unread)
        }
        badge.setContent(context.getDrawable(R.drawable.ic_mark_email_unread), count)
        return NativeDropdownOptionContent(leading, badge, "${numbers.format(unread)} unread")
    }

    private fun icon(id: Int) = NativeDecorativeIconView(context, requireNotNull(context.getDrawable(id)), colors.ink)

    private fun folderIcon(label: String) = when (label.substringAfterLast('/').lowercase()) {
        "inbox" -> R.drawable.ic_inbox
        "outbox" -> R.drawable.ic_outbox
        "sent", "sent mail", "sent items" -> R.drawable.ic_send
        "trash", "bin", "deleted items" -> R.drawable.ic_delete
        "drafts" -> R.drawable.ic_draft
        "archive", "all mail" -> R.drawable.ic_archive
        "spam", "junk", "junk email" -> R.drawable.ic_report
        else -> R.drawable.ic_folder
    }

    // Match DefaultAvatarMonogramCreator for both toolbar and compact account choices.
    private fun monogram(user: String): String {
        val name = user.replace(" ", "").ifEmpty { "XX" }
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(name)
        val end = iterator.next(2)
        return (if (end == BreakIterator.DONE) name else name.substring(0, end)).uppercase()
    }

    private fun avatar(user: String, compact: Boolean): View {
        val density = context.resources.displayMetrics.density
        val diameter = ((if (compact) 24 else 48) * density).roundToInt()
        val (fill, ink) = accountTone(user)
        return TextView(context).apply {
            layoutParams = FrameLayout.LayoutParams(diameter, diameter)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(fill)
                setStroke(density.roundToInt(), (ink and 0xffffff) or 0x28000000)
            }
            gravity = Gravity.CENTER
            includeFontPadding = false
            textSize = if (compact) 11f else 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.2f / 16f
            text = monogram(user)
            setTextColor(ink)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }

    override fun close() {
        accountMenu.close()
        fallbackMenu.close()
        folderMenu.close()
    }
}

/** Adds menu state to the existing node, retaining its native role and click action. */
internal class HomeMenuAnchor(private val view: View, private val isShowing: () -> Boolean) {
    private var delegate: AccessibilityDelegateCompat? = null
    private var original: AccessibilityDelegateCompat? = null

    fun bind() {
        if (delegate != null) return
        original = ViewCompat.getAccessibilityDelegate(view)
        val native = (view as? smallthingz.ui.text.view.NativeMergedRowAccessibilityHost)?.mergedRowAccessibility
        delegate = object : AccessibilityDelegateCompat(native ?: View.AccessibilityDelegate()) {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.setCanOpenPopup(true)
                info.expandedState = if (isShowing()) AccessibilityNodeInfoCompat.EXPANDED_STATE_FULL
                    else AccessibilityNodeInfoCompat.EXPANDED_STATE_COLLAPSED
            }
        }.also { ViewCompat.setAccessibilityDelegate(view, it) }
    }

    fun setSelection(label: String?) {
        if (ViewCompat.getStateDescription(view) != label) ViewCompat.setStateDescription(view, label)
    }

    fun unbind() {
        if (delegate == null) return
        setSelection(null)
        ViewCompat.setAccessibilityDelegate(view, original)
        delegate = null
        original = null
    }
}
