package smallthingz.ui.reverb

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.ViewCompat
import smallthingz.ui.common.ToggleState
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.components.NativeToolbarActionTone
import smallthingz.ui.components.NativeChoice
import smallthingz.ui.components.NativeLabeledSegmentedLayout
import smallthingz.ui.components.NativeSettingsRow
import smallthingz.ui.reverb.settings.ReverbSettingsToggle
import smallthingz.ui.reverb.settings.bindSectionTitle
import smallthingz.ui.reverb.settings.settingsSectionTitle
import smallthingz.ui.text.view.ParagraphView
import kotlin.math.roundToInt

/** A shared row handle, not an arbitrary application View slot. */
sealed interface ReverbBrowserPanelRow : AutoCloseable {
    val view: View
    fun bindTheme(theme: ReverbTheme)
}

data class ReverbBrowserPanelSetting(
    val title: String,
    val detail: String? = null,
    val value: String? = null,
    val icon: Drawable? = null,
    val actionId: String? = null,
    val enabled: Boolean = true,
)

class ReverbBrowserPanelSettingRow(context: Context, theme: ReverbTheme,
    initial: ReverbBrowserPanelSetting, onAction: (String) -> Unit = {},
) : NativeSettingsRow(context, theme.palette.settingsControls), ReverbBrowserPanelRow {
    override val view: View get() = this
    private var content = initial
    private var callback: ((String) -> Unit)? = onAction
    private var closed = false
    init { filterTouchesWhenObscured = true; bindContent(initial) }
    override fun bindTheme(theme: ReverbTheme) {
        if (closed) return
        cancelBrowserPanelInput()
        applyPalette(theme.palette.settingsControls)
    }
    fun bindContent(next: ReverbBrowserPanelSetting) {
        if (closed) return
        if (content.actionId != next.actionId || !next.enabled) cancelBrowserPanelInput()
        content = next
        isEnabled = next.enabled
        bind(next.title, next.detail, next.icon, next.value, next.actionId?.let { id -> {
            if (!closed && content === next && browserPanelAdmitsInput() && !closed && content === next)
                callback?.invoke(id)
        } })
    }
    override fun close() {
        if (closed) return
        closed = true
        callback = null
        cancelBrowserPanelInput()
        isEnabled = false
        bind(content.title, content.detail, content.icon, content.value)
    }
}

/** Origin direction is semantic; verification and localized connection text belong to the browser. */
fun reverbBrowserPanelSiteIdentity(context: Context, theme: ReverbTheme, origin: String,
    connection: String?, icon: Drawable?): ReverbBrowserPanelSettingRow =
    ReverbBrowserPanelSettingRow(context, theme, ReverbBrowserPanelSetting(origin, connection, icon = icon)).apply {
        titleView.textDirection = View.TEXT_DIRECTION_LTR
    }

class ReverbBrowserPanelToggle internal constructor(context: Context, private var theme: ReverbTheme,
    val id: String, initial: ToggleState, onChange: (String, Boolean) -> Unit,
) : ReverbBrowserPanelRow {
    private var state = initial
    private var callback: ((String, Boolean) -> Unit)? = onChange
    private var closed = false
    private val toggle = ReverbSettingsToggle(context, theme, initial) { value ->
        val before = state
        if (!closed && before.enabled && view.browserPanelAdmitsInput() && !closed && state === before)
            callback?.invoke(id, value)
    }
    override val view: View get() = toggle.view
    override fun bindTheme(theme: ReverbTheme) {
        if (closed || this.theme === theme) return
        view.cancelBrowserPanelInput()
        this.theme = theme
        toggle.bind(state, theme)
    }
    fun bind(state: ToggleState) {
        if (closed) return
        this.state = state
        toggle.bind(state, theme)
    }
    override fun close() { closed = true; callback = null; toggle.close() }
}

data class ReverbBrowserPanelOption(
    val id: String,
    val label: String,
    val description: String? = null,
    val enabled: Boolean = true,
)

/** Capsule with optional labeled heading and an independently admitted Android-recovery action. */
class ReverbBrowserPanelChoice internal constructor(context: Context, private var theme: ReverbTheme,
    val id: String, private val label: String?, options: List<ReverbBrowserPanelOption>, selected: String,
    onSelect: (String, String) -> Boolean, onAction: (String) -> Unit,
) : ReverbBrowserPanelLayout(context), ReverbBrowserPanelRow {
    override val view: View get() = this
    private val environment = ReverbEnvironment(theme).forSettings()
    private var callback: ((String, String) -> Boolean)? = onSelect
    private val request: (String) -> Boolean = { value ->
        browserPanelAdmitsInput() && !panelClosed && callback?.invoke(id, value) == true
    }
    private val selector = theme.appearance.settingsSelectors.createSegmentedControl(context,
        theme.palette.settingsControls, theme.density.density, { browserPanelAdmitsInput() }, ReverbTextSurface::invalidate)
    private val heading = label?.let { settingsSectionTitle(context, it, environment).apply {
        ViewCompat.setAccessibilityHeading(this, true)
    } }
    private val labeled = heading?.let { title -> object : ViewGroup(context) {
        private val recipe = theme.appearance.settingsSelectors.retentionSection
        private val layout = NativeLabeledSegmentedLayout(title, selector)
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO; addView(title); addView(selector) }
        private fun dp(value: Int) = (value * theme.density.density).roundToInt()
        override fun onMeasure(w: Int, h: Int) {
            val width = if (MeasureSpec.getMode(w) == MeasureSpec.UNSPECIFIED)
                layout.preferredWidth(dp(recipe.inlineGapDp)) + 2 * dp(recipe.sideInsetDp) else MeasureSpec.getSize(w)
            val inset = minOf(dp(recipe.sideInsetDp), width / 2)
            layout.measure((width - 2 * inset).coerceAtLeast(0), dp(recipe.inlineGapDp), dp(recipe.stackedGapDp),
                dp(recipe.preferredInlineWidthDp))
            setMeasuredDimension(resolveSize(width, w), resolveSize(layout.measuredHeight, h))
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            layout.layout(width, minOf(dp(recipe.sideInsetDp), width / 2), 0, layoutDirection == LAYOUT_DIRECTION_RTL)
        }
    } }
    private val recovery = ReverbBrowserPanelSettingRow(context, theme, ReverbBrowserPanelSetting(""), onAction)
    init {
        val inset = (8 * theme.density.density).roundToInt()
        setPaddingRelative(0, inset, 0, inset)
        addView(labeled ?: selector, LayoutParams(-1, -2))
        addView(recovery, LayoutParams(-1, -2))
        recovery.visibility = GONE
        selector.onSelectionRequest = request
        bind(options, selected)
    }
    override fun bindTheme(theme: ReverbTheme) {
        if (panelClosed || this.theme === theme) return
        cancelBrowserPanelInput()
        this.theme = theme
        selector.applyPalette(theme.palette.settingsControls)
        heading?.let { bindSectionTitle(it, ReverbEnvironment(theme).forSettings()) }
        recovery.bindTheme(theme)
        ReverbTextSurface.invalidate(this)
    }
    fun bind(options: List<ReverbBrowserPanelOption>, selected: String, recovery: ReverbBrowserPanelSetting? = null) {
        if (panelClosed) return
        require(options.map { it.id }.toSet().size == options.size && options.any { it.id == selected })
        selector.bind(options.map { NativeChoice(it.id, it.label, enabled = it.enabled, contentDescription = it.description) },
            selected, theme.palette.settingsControls, theme.density.density)
        this.recovery.bindContent(recovery ?: ReverbBrowserPanelSetting("", enabled = false))
        this.recovery.visibility = if (recovery == null) GONE else VISIBLE
    }
    override fun close() {
        if (panelClosed) return
        super.close()
        callback = null
        selector.close(); recovery.close()
    }
}

enum class ReverbBrowserPanelSettingsAction { BACK, UNDO, APPLY }

/** Candidate browser Settings presentation; drafts, permission recovery and persistence stay in the host. */
open class ReverbBrowserPanelSettings(context: Context, private var theme: ReverbTheme, title: String,
    backLabel: String, undoLabel: String, applyLabel: String,
) : ReverbBrowserPanelLayout(context) {
    var onPanelAction: ((ReverbBrowserPanelSettingsAction) -> Unit)? = null
    private var dirty = false
    private val back = browserPanelToolbarAction(context, theme, backLabel, ReverbIcon.Back) {
        if (!panelClosed) onPanelAction?.invoke(ReverbBrowserPanelSettingsAction.BACK)
    }
    private val undo = browserPanelToolbarAction(context, theme, undoLabel, ReverbIcon.Undo) {
        if (!panelClosed && dirty) onPanelAction?.invoke(ReverbBrowserPanelSettingsAction.UNDO)
    }
    private val apply = browserPanelToolbarAction(context, theme, applyLabel, ReverbIcon.Check) {
        if (!panelClosed && dirty) onPanelAction?.invoke(ReverbBrowserPanelSettingsAction.APPLY)
    }
    private val draftActions = LinearLayout(context).apply { addView(undo); addView(apply) }
    private val groups = LinearLayout(context).apply {
        orientation = VERTICAL
        setPaddingRelative(dp(16), dp(12), dp(16), dp(16))
    }
    private val owned = linkedSetOf<ReverbBrowserPanelRow>()
    private val sectionHeadings = mutableListOf<ParagraphView>()
    private val groupSurfaces = mutableListOf<NativeGroupLayout>()
    private val heading = theme.paragraph(context, title, theme.appearance.toolbars.centeredTitleRole).apply {
        ViewCompat.setAccessibilityHeading(this, true)
    }
    private val toolbar = browserPanelToolbar(context, theme, back, heading, draftActions)

    /** Repaint in place without replaying draft bindings, selections or focus handoff. */
    fun bindTheme(theme: ReverbTheme) {
        if (panelClosed || this.theme === theme) return
        cancelBrowserPanelInput()
        this.theme = theme
        background = theme.appearance.backdrops.pageBackground(theme.palette)
        toolbar.bindTitledToolbar(theme.density.density, theme.palette)
        back.bindTheme(theme); undo.bindTheme(theme); apply.bindTheme(theme)
        theme.bindParagraph(heading, theme.appearance.toolbars.centeredTitleRole)
        val environment = ReverbEnvironment(theme).forSettings()
        sectionHeadings.forEach { bindSectionTitle(it, environment) }
        selectorSurface?.let { theme.appearance.groupSurfaces.settingsChoices.bind(it, theme.palette) }
        groupSurfaces.forEach { theme.appearance.groupSurfaces.settingsGroup.bind(it, theme.palette) }
        owned.forEach { it.bindTheme(theme) }
        ReverbTextSurface.invalidate(this)
    }
    init {
        background = theme.appearance.backdrops.pageBackground(theme.palette)
        ViewCompat.setAccessibilityPaneTitle(this, title)
        addView(toolbar, LayoutParams(-1, -2))
        addView(ScrollView(context).apply { isFillViewport = true; addView(groups, FrameLayout.LayoutParams(-1, -2)) },
            LayoutParams(-1, 0, 1f))
        bindPendingActions(false)
    }
    private var selectorSurface: NativeGroupLayout? = null
    private var selectorField: View? = null

    fun setSelector(field: View) {
        check(!panelClosed)
        if (selectorField === field) return // Retained selector, including its focus and input state.
        require(field.parent == null) { "Browser selector must be unparented" }
        val recipe = theme.appearance.groupSurfaces.settingsChoices
        val surface = recipe.create(context, ReverbTextSurface::invalidate)
        recipe.bind(surface, theme.palette)
        surface.addRow(field, NativeGroupLayout.LayoutParams(-1, -2))
        val previousSurface = selectorSurface
        val previousField = selectorField
        addView(surface, 1, LayoutParams(-1, -2).apply { setMargins(dp(16), dp(12), dp(16), 0) })
        selectorSurface = surface
        selectorField = field
        previousSurface?.let {
            removeView(it)
            previousField?.let(it::removeRow)
        }
    }

    fun attachPage(page: View) {
        (groups.parent as ScrollView).visibility = GONE
        addView(page, LayoutParams(-1, 0, 1f))
    }

    fun focusBackAction() { if (!back.accessibilityAction.requestFocus()) requestFocus() }
    fun bindPendingActions(dirty: Boolean) {
        if (panelClosed) return
        this.dirty = dirty
        if (!dirty) {
            draftActions.cancelBrowserPanelInput()
            if (draftActions.hasFocus()) focusBackAction()
        }
        undo.visibility = if (dirty) VISIBLE else GONE
        apply.visibility = undo.visibility
    }
    fun addGroup(label: String?, rows: List<ReverbBrowserPanelRow>) {
        check(!panelClosed)
        require(rows.all { it.view.parent == null }) { "Browser rows must be unparented" }
        val environment = ReverbEnvironment(theme).forSettings()
        label?.let {
            val recipe = theme.appearance.settingsSelectors
            groups.addView(settingsSectionTitle(context, it, environment).apply {
                sectionHeadings.add(this)
                ViewCompat.setAccessibilityHeading(this, true)
                setPaddingRelative(dp(recipe.recordingSection.sideInsetDp),
                    if (groups.childCount > 0) dp(recipe.recordingSection.titleTopInsetDp) else 0,
                    dp(recipe.recordingSection.sideInsetDp), dp(recipe.retentionSection.stackedGapDp))
            })
        }
        val recipe = theme.appearance.groupSurfaces.settingsGroup
        groups.addView(recipe.create(context, ReverbTextSurface::invalidate).apply {
            groupSurfaces.add(this)
            recipe.bind(this, theme.palette)
            rows.forEachIndexed { index, row ->
                addRow(row.view, NativeGroupLayout.LayoutParams(-1, -2).apply { dividerTop = index > 0 })
                owned.add(row)
            }
        }, LayoutParams(-1, -2))
    }
    fun createToggle(id: String, initial: ToggleState, onChange: (String, Boolean) -> Unit) =
        ReverbBrowserPanelToggle(context, theme, id, initial, onChange).also { check(!panelClosed); owned.add(it) }
    fun createChoice(id: String, label: String?, options: List<ReverbBrowserPanelOption>, selected: String,
        onSelect: (String, String) -> Boolean, onAction: (String) -> Unit = {}) =
        ReverbBrowserPanelChoice(context, theme, id, label, options, selected, onSelect, onAction)
            .also { check(!panelClosed); owned.add(it) }
    fun createSetting(content: ReverbBrowserPanelSetting, onAction: (String) -> Unit = {}) =
        ReverbBrowserPanelSettingRow(context, theme, content, onAction).also { check(!panelClosed); owned.add(it) }
    override fun close() {
        if (panelClosed) return
        super.close()
        onPanelAction = null
        owned.forEach { it.close() }; owned.clear()
    }
    private fun dp(value: Int) = (value * theme.density.density).roundToInt()
    private fun dp(value: Float) = (value * theme.density.density).roundToInt()
}

/** App list and viewer share a title bar, without settings draft controls. */
open class ReverbBrowserAppsPane(context: Context, private val appTheme: ReverbTheme,
    title: String, backLabel: String, back: () -> Unit,
) : ReverbBrowserPanelLayout(context) {
    val heading = appTheme.paragraph(context, title, appTheme.appearance.toolbars.centeredTitleRole).apply {
        ViewCompat.setAccessibilityHeading(this, true)
    }
    private val actions = FrameLayout(context)
    private var incidentsAction: ReverbToolbarActionView? = null
    private var openIncidents: (() -> Unit)? = null
    private val content = LinearLayout(context).apply {
        orientation = VERTICAL
        setPaddingRelative(dp(16), dp(12), dp(16), dp(16))
    }
    private val page = FrameLayout(context)
    init {
        ViewCompat.setAccessibilityPaneTitle(this, title)
        background = appTheme.appearance.backdrops.pageBackground(appTheme.palette)
        val navigation = browserPanelToolbarAction(context, appTheme, backLabel, ReverbIcon.Back, back)
        addView(browserPanelToolbar(context, appTheme, navigation, heading, actions), LayoutParams(-1, -2))
        addView(page, LayoutParams(-1, 0, 1f))
    }
    fun showViewer(headerId: Int, pageId: Int): FrameLayout {
        getChildAt(0).id = headerId
        page.id = pageId
        return page
    }
    fun showList() {
        // A retained list can be requested again by its route owner.
        val existing = content.parent as? ScrollView
        if (existing?.parent === page) return
        if (existing != null) existing.removeView(content)
        page.addView(ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(content, FrameLayout.LayoutParams(-1, -2))
        }, FrameLayout.LayoutParams(-1, -1))
    }
    fun showIncidents(label: String, alert: Boolean, open: () -> Unit) {
        check(!panelClosed)
        val density = appTheme.density.density
        val palette = appTheme.palette
        val action = incidentsAction ?: ReverbToolbarActionView(context, density, palette, { null }, label,
            rolePresent = true).apply {
            accessibilityAction.filterTouchesWhenObscured = true
            setGlyph(ReverbIconDrawable(ReverbIcon.Incidents, density, palette.muted), palette.muted)
            actions.addView(this)
            incidentsAction = this
        }
        action.cancelInput()
        openIncidents = open
        action.setDescription(label)
        action.accessibilityAction.tooltipText = label
        val tone = if (alert) NativeToolbarActionTone.ALERT else NativeToolbarActionTone.MUTED
        action.bindToolbarAction(density, palette, true, tone) {
            if (action.browserPanelAdmitsInput()) openIncidents?.invoke()
        }
    }
    override fun close() {
        if (panelClosed) return
        super.close()
        incidentsAction?.cancelInput()
        openIncidents = null
    }
    fun bindProgressSwitch(row: ReverbBrowserPanelSettingRow, toggle: View) {
        row.setAccessory(toggle, FrameLayout.LayoutParams(dp(64), dp(48)))
    }
    fun addAppGroup(label: String?, rows: List<ReverbBrowserPanelSettingRow>) {
        if (rows.isEmpty()) return
        val widgets = ReverbApplicationWidgets(context, appTheme)
        if (label != null) content.addView(widgets.sectionLabel(label))
        val group = widgets.settingsGroup()
        rows.forEachIndexed { index, row ->
            group.addRow(row.view, NativeGroupLayout.LayoutParams(-1, -2).apply { dividerTop = index > 0 })
        }
        content.addView(group, LayoutParams(-1, -2))
    }
    private fun dp(value: Int) = (value * appTheme.density.density).roundToInt()
}

class ReverbRepositoryFields(context: Context, theme: ReverbTheme) : LinearLayout(context) {
    private val actions = LinearLayout(context).apply { gravity = android.view.Gravity.END }
    private val size = (48 * theme.density.density).roundToInt()
    init { orientation = VERTICAL }
    fun bindFields(fields: View, authentication: View, automatic: View) {
        require(fields !== authentication && fields !== automatic && authentication !== automatic)
        require(listOf(fields, authentication, automatic).all { it.parent == null || it.parent === this })
        actions.removeAllViews()
        // Rebinding the same retained controls must not detach a focused editor.
        if (childCount == 4 && getChildAt(0) === fields && getChildAt(1) === authentication &&
            getChildAt(2) === automatic && getChildAt(3) === actions) return
        removeAllViews()
        addView(fields)
        addView(authentication)
        addView(automatic)
        addView(actions)
    }
    fun addOperation(view: View) = actions.addView(view, LayoutParams(size, size))
}

object ReverbEmbeddedPage {
    fun notice(dark: Boolean, message: String): String {
        val scheme = if (dark) "dark" else "light"
        return """<meta name="viewport" content="width=device-width"><meta name="color-scheme" content="$scheme">
            <p style="font:1rem system-ui;padding:1rem">${android.text.TextUtils.htmlEncode(message)}</p>"""
    }

    fun prepare(page: View, theme: ReverbTheme) {
        page.background = theme.appearance.backdrops.pageBackground(theme.palette)
        page.isVerticalScrollBarEnabled = false
        page.isHorizontalScrollBarEnabled = false
    }
    fun attach(host: FrameLayout, page: View, title: String) {
        page.accessibilityPaneTitle = title
        host.addView(page, FrameLayout.LayoutParams(-1, -1))
    }
    fun scrollable(content: View) = ScrollView(content.context).apply {
        isVerticalScrollBarEnabled = false
        addView(content)
    }
    fun applyInsets(layout: View, safe: androidx.core.graphics.Insets) =
        layout.setPadding(safe.left, safe.top, safe.right, safe.bottom)
}
