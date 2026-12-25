package smallthingz.ui.email

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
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
import java.text.NumberFormat
import kotlin.math.roundToInt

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

    fun bind(user: String?, chooseFolder: (() -> Unit)?) {
        if (user.isNullOrBlank()) accountAnchor.unbind() else {
            accountAnchor.bind()
            accountAnchor.setSelection(user)
        }
        if (presented != user) {
            presented = user
            toolbar.setNavigationAvatar(user?.takeIf { it.isNotBlank() }?.let { avatar(it, false) })
        }
        if (chooseFolder == null) folderAnchor.unbind() else folderAnchor.bind()
        toolbar.setFolderClickListener(chooseFolder)
    }

    fun accounts(labels: List<String>, selected: Int, unread: Int,
                 add: () -> Unit, forget: () -> Unit, select: (Int) -> Unit) {
        close()
        val chooser = if (toolbar.navigationAnchor.isShown) accountMenu else fallbackMenu
        val remove = labels.size
        chooser.show(DropdownContent("Account list", selected, (0..remove).toList()) { i ->
            if (i == remove) "Forget account" else labels[i]
        }, NativeDropdownChoicePresentation(minimumWidthDp = 280, optionContent = { i, previous ->
            if (i == remove) option(previous?.leading ?: icon(R.drawable.ic_delete), 0, previous)
            else option(previous?.leading ?: avatar(labels[i].substringBefore(" · "), true), if (i == selected) unread else 0, previous)
        }, footer = NativeDropdownFooter("Add account", { icon(R.drawable.ic_person_add) }) {
            if (chooser.admitsInput()) add()
        }), showSelectionMark = false) { i ->
            if (i == remove) forget() else select(i)
        }
    }

    fun folders(labels: List<String>, selected: Int, unread: (Int) -> Int, select: (Int) -> Unit) {
        close()
        folderMenu.show(DropdownContent(context.getString(R.string.choose_folder_title), selected,
            labels.indices.toList()) { labels[it] },
            NativeDropdownChoicePresentation(minimumWidthDp = 280, optionContent = { i, previous ->
                option(previous?.leading ?: icon(folderIcon(labels[i])), unread(i), previous)
            })) { if (it != selected) select(it) }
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

    private fun avatar(user: String, compact: Boolean): View {
        val density = context.resources.displayMetrics.density
        val diameter = ((if (compact) 24 else 48) * density).roundToInt()
        val color = when ((user.hashCode() and Int.MAX_VALUE) % 3) {
            1 -> colors.secondary
            2 -> colors.tertiary
            else -> colors.primary
        }
        val fill = ColorUtils.compositeColors(ColorUtils.setAlphaComponent(color, 51), colors.raised)
        return TextView(context).apply {
            layoutParams = FrameLayout.LayoutParams(diameter, diameter)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(fill)
                setStroke((density * if (compact) 1f else 2f).roundToInt(), color)
            }
            gravity = Gravity.CENTER
            includeFontPadding = false
            textSize = if (compact) 11f else 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.2f / 16f
            text = user.take(1).uppercase()
            setTextColor(when {
                ColorUtils.calculateContrast(color, fill) >= 4.5 -> color
                ColorUtils.calculateContrast(Color.BLACK, fill) >= ColorUtils.calculateContrast(Color.WHITE, fill) -> Color.BLACK
                else -> Color.WHITE
            })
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
