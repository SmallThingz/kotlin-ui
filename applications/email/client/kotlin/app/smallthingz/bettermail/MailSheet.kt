package app.smallthingz.bettermail

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import smallthingz.ui.components.*
import smallthingz.ui.email.nativeColorScheme
import smallthingz.ui.geometry.Size
import smallthingz.ui.icons.MaterialRoundedIcon
import smallthingz.ui.icons.MaterialRoundedIconDrawable
import smallthingz.ui.input.NativeAndroidInteropHost
import smallthingz.ui.input.NativeAndroidInteropRequests
import smallthingz.ui.input.phase.NativeAndroidInteropNode
import smallthingz.ui.text.font.createFontFamilyResolver
import smallthingz.ui.unit.Density

private typealias SheetAction = (MailSheet, Int) -> Unit

internal class MailSheet(private val owner: AppCompatActivity) {
    private var title = ""
    private var message = ""
    private var content: View? = null
    private var choices: Array<String>? = null
    private var pick: SheetAction? = null
    private var positive: String? = null
    private var negative: String? = null
    private var confirm: (() -> Unit)? = null
    private var cancel: (() -> Unit)? = null
    private var onCancel: ((MailSheet) -> Unit)? = null
    private var onDismiss: ((MailSheet) -> Unit)? = null
    private var sheet: NativeActionSheet? = null
    val window get() = sheet?.window

    fun setTitle(value: String) = apply { title = value }
    fun setMessage(value: String) = apply { message = value }
    fun setView(value: View) = apply { content = value }
    fun setItems(values: Array<String>, action: SheetAction) = apply { choices = values; pick = action }
    fun setOnCancelListener(listener: (MailSheet) -> Unit) = apply { onCancel = listener }
    fun setOnDismissListener(listener: (MailSheet) -> Unit) = apply { onDismiss = listener }
    fun setPositiveButton(label: String, action: SheetAction?) = apply {
        positive = label
        confirm = { finish { action?.invoke(this, -1) } }
    }
    fun setNegativeButton(label: String, action: SheetAction?) = apply {
        negative = label
        cancel = { finish { action?.invoke(this, -2) } }
    }

    private fun finish(action: () -> Unit) {
        val host = sheet ?: return
        if (host.acceptsContentActions) host.requestAnimatedDismiss(onHidden = {
            host.dismiss()
            if (!owner.isFinishing && !owner.isDestroyed) action()
        }, onInterrupted = {})
    }

    fun dismiss() { sheet?.dismiss() }

    fun show(): MailSheet {
        val appearance = NativeUiAppearance.Default
        val colors = owner.nativeColorScheme()
        val density = Density(owner)
        val fonts = createFontFamilyResolver(owner)
        val style = appearance.actionSheetStyle(density, fonts, colors)
        val heading = title.ifBlank { message.takeIf { it.length <= 64 && it.endsWith('?') } ?: "BetterMail" }
        val host = NativeActionSheet.create(owner.window.decorView, style, heading, {
            dismiss()
            onCancel?.invoke(this)
        })
        sheet = host
        host.setAnimateCloseButton(true)
        if (owner.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) {
            host.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            host.protectSensitiveInput()
        }
        val body = SheetColumn(host.context)
        val actions = SheetColumn(host.context).apply { gravity = Gravity.END }
        val leases = mutableListOf<AutoCloseable>()
        fun input(column: SheetColumn) = NativeAndroidInteropNode(column, column.nativeInteropRequests).let {
            leases += it
            listOf(host.contentContext.hit(column, listOf(it), minimumTouchTarget = Size.Zero))
        }
        if (message.isNotBlank() && message != heading) {
            body.addView(NativeText(host.context, colors.pageControls, NativeTextStyle(16f, 24f)).apply {
                text = message
                setTextColor(colors.onSurface)
            }, -1, -2)
        }
        content?.let { body.addView(it, -1, -2) }
        choices?.let { labels ->
            val recipe = appearance.groupSurfaces.settingsGroup
            val group = recipe.create(host.context)
            recipe.bind(group, colors)
            labels.forEachIndexed { index, label ->
                val row = NativeSettingsRow(host.context, colors.settingsControls)
                row.bind(label) { finish { pick?.invoke(this, index) } }
                group.addRow(row, NativeGroupLayout.LayoutParams(-1, -2).apply { dividerTop = index > 0 })
            }
            body.addView(group, -1, -2)
        }
        fun button(label: String, primary: Boolean, click: (() -> Unit)?): NativeButtonTouchTarget {
            val recipe = if (primary) appearance.buttons.filled else appearance.buttons.text
            val destructive = label in listOf("Revoke", "Discard", "Remove")
            val symbol = when {
                destructive -> MaterialRoundedIcon.Delete
                label == "Save all" -> MaterialRoundedIcon.Save
                label == "Move" -> MaterialRoundedIcon.Folder
                primary -> MaterialRoundedIcon.Check
                else -> MaterialRoundedIcon.Close
            }
            val button = NativeMaterialButtonView(host.context, recipe.forDialogAction(), density, fonts) {
                if (host.acceptsContentActions) click?.invoke()
            }
            button.filterTouchesWhenObscured = true
            button.setLeadingIcon(MaterialRoundedIconDrawable(symbol, density.density, colors.onSurface))
            button.bind(label, true, if (destructive) colors.buttonPalette.copy(
                accent = colors.error, onAccent = colors.onError) else colors.buttonPalette)
            leases += button
            return NativeButtonTouchTarget(button)
        }
        val first = negative?.let { button(it, false, cancel) }
        val second = positive?.let { button(it, true, confirm) }
        val footer = if (first != null && second != null) NativeDialogActionLayout(first, second) else first ?: second
        if (footer != null) {
            actions.addView(footer, if (footer is NativeDialogActionLayout) -1 else -2, -2)
            host.setContentWithPinnedActions(body, actions, input(body), input(actions))
        } else {
            actions.visibility = View.GONE
            host.setContent(body, actions, input(body), scrollable = true)
        }
        host.setOnDismissListener {
            sheet = null
            leases.asReversed().forEach { it.close() }
            onDismiss?.invoke(this)
        }
        host.show()
        return this
    }
}

private class SheetColumn(context: Context) : LinearLayout(context), NativeAndroidInteropHost {
    override val nativeInteropRequests = NativeAndroidInteropRequests()
    init {
        orientation = VERTICAL
        filterTouchesWhenObscured = true
    }
    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        nativeInteropRequests.request(disallowIntercept)
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }
}
