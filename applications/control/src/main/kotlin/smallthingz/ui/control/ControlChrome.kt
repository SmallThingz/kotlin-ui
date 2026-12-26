package smallthingz.ui.control

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import smallthingz.ui.components.NativeButtonTouchTarget
import smallthingz.ui.components.NativeColorScheme
import smallthingz.ui.components.NativeMaterialButtonView
import smallthingz.ui.components.NativeSwipeDismissLayout
import smallthingz.ui.components.NativeUiAppearance
import smallthingz.ui.dsl.SettingsSection
import smallthingz.ui.text.font.createFontFamilyResolver
import smallthingz.ui.unit.Density

enum class AddressEdge { Top, Bottom }
data class ChromeAction(val id: String, val label: String, val enabled: Boolean = true)
data class UndoNotice(val id: Long, val message: String, val undoLabel: String)

interface ControlHost {
    fun editAddress()
    fun action(id: String)
    fun undo(id: Long)
    fun dismiss(id: Long)
    fun download(id: Long)
}

/** Supply an inset-safe viewport. The host owns content, notice expiry and accepted state. */
class ControlChrome(
    context: Context,
    private val colors: NativeColorScheme,
    host: ControlHost,
    content: View,
) : LinearLayout(context), AutoCloseable {
    private var owner: ControlHost? = host
    private val density = Density(context)
    private val fonts = createFontFamilyResolver(context)
    private val address = SettingsSection(context, colors)
    private val location = address.row("")
    private val actions = LinearLayout(context)
    private val strip = HorizontalScrollView(context).apply {
        visibility = GONE
        isHorizontalScrollBarEnabled = false
        addView(actions, -2, -2)
    }
    private val bar = LinearLayout(context).apply {
        orientation = VERTICAL
        setBackgroundColor(colors.surface)
        addView(address.view, -1, -2)
        addView(strip, -1, -2)
    }
    private val viewport = FrameLayout(context)
    private val swipe = NativeSwipeDismissLayout(context)
    private val feedback = SettingsSection(context, colors)
    private val noticeRow = feedback.row("")
    private val targets = mutableMapOf<String, NativeButtonTouchTarget>()
    private var previous = emptyList<ChromeAction>()

    init {
        orientation = VERTICAL
        swipe.visibility = GONE
        swipe.addView(feedback.view, -1, -2)
        noticeRow.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        addView(bar, -1, -2)
        viewport.addView(content, -1, -1)
        viewport.addView(swipe, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        addView(viewport, LayoutParams(-1, 0, 1f))
    }

    fun bind(edge: AddressEdge, addressLabel: String, commands: List<ChromeAction>, notice: UndoNotice? = null) {
        val host = checkNotNull(owner)
        require(commands.distinctBy { it.id }.size == commands.size)
        val top = edge == AddressEdge.Top
        if ((getChildAt(0) === bar) != top) {
            val focused = bar.findFocus()
            removeView(bar)
            bar.removeView(address.view)
            bar.addView(address.view, if (top) 0 else 1)
            addView(bar, if (top) 0 else 1)
            focused?.requestFocus()
        }
        location.bind(addressLabel, onClick = host::editAddress)
        bindActions(commands)
        if (notice == null) {
            swipe.bindDismissal(null, null)
            swipe.visibility = GONE
            noticeRow.bind("")
        } else {
            swipe.bindDismissal(notice.id) { host.dismiss(notice.id) }
            noticeRow.bind(notice.message, value = notice.undoLabel) {
                swipe.runNoticeAction { host.undo(notice.id) }
            }
            swipe.visibility = VISIBLE
        }
    }

    private fun bindActions(commands: List<ChromeAction>) {
        if (commands == previous) return
        val ids = commands.mapTo(mutableSetOf()) { it.id }
        targets.entries.removeAll { (id, target) ->
            if (id in ids) false else {
                target.button.close()
                actions.removeView(target)
                true
            }
        }
        commands.forEachIndexed { index, command ->
            val id = command.id
            val target = targets.getOrPut(id) {
                val button = NativeMaterialButtonView(context, NativeUiAppearance.Default.buttons.text,
                    density, fonts) { owner?.action(id) }
                button.filterTouchesWhenObscured = true
                NativeButtonTouchTarget(button).also { actions.addView(it, index, LayoutParams(-2, -2)) }
            }
            target.button.bind(command.label, command.enabled, colors.buttonPalette)
        }
        if (commands.indices.any { actions.getChildAt(it) !== targets[commands[it].id] }) {
            commands.forEach { actions.bringChildToFront(targets.getValue(it.id)) }
        }
        strip.visibility = if (commands.isEmpty()) GONE else VISIBLE
        previous = commands.toList()
    }

    override fun close() {
        if (owner == null) return
        owner = null
        swipe.bindDismissal(null, null)
        noticeRow.bind("")
        location.bind("")
        targets.values.forEach { it.button.close() }
        targets.clear()
        actions.removeAllViews()
        viewport.removeAllViews()
    }
}
