package smallthingz.ui.reverb

import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.components.NativeGroupSurfaceRecipe
import smallthingz.ui.components.NativeInputGate
import smallthingz.ui.components.NativeMaterialButtonView
import smallthingz.ui.components.NativeText
import smallthingz.ui.components.NativeTextRole
import smallthingz.ui.components.NativeTextField
import smallthingz.ui.components.NativeToggleRow
import smallthingz.ui.components.nativeTextStyle
import smallthingz.ui.reverb.settings.settingsSectionTitle
import smallthingz.ui.text.NativeTypographyRole
import kotlin.math.roundToInt

/**
 * Window-scoped Control settings composition, using Reverb's settings recipes. Named content
 * slots retain their original views and callbacks; the caller owns values, validity, visibility,
 * input admission and draft lifetime. No app-supplied dimensions, colors or recipes are accepted.
 */
class ReverbControlScreenSections(private val context: Context, environment: ReverbEnvironment) {
    private val environment = environment.forSettings()
    private val theme = this.environment.theme
    private val appearance = theme.appearance
    private val selector = appearance.settingsSelectors
    private val spacing = selector.retentionSection
    private val heading = selector.recordingSection
    private fun dp(value: Int) = (value * theme.density.density).roundToInt()
    private fun row() = LinearLayout.LayoutParams(-1, -2)
    private fun column() = object : LinearLayout(context), ReverbTextSurfaceScope {
        init { orientation = VERTICAL }
    }
    private fun group(recipe: NativeGroupSurfaceRecipe = appearance.groupSurfaces.settingsGroup) =
        recipe.create(context, ReverbTextSurface::invalidate).also { recipe.bind(it, theme.palette) }
    private fun NativeGroupLayout.row(view: View, divided: Boolean = false) {
        addRow(view, NativeGroupLayout.LayoutParams(-1, -2).apply { dividerTop = divided })
    }
    private fun title(label: String, followsTheme: Boolean = false) =
        settingsSectionTitle(context, label, this.environment).apply {
            isAccessibilityHeading = true
            setPaddingRelative(0, if (followsTheme) 0 else dp(heading.titleTopInsetDp),
                0, dp(spacing.stackedGapDp))
        }

    fun access(themeSelector: View, accessLabel: String, permissions: View): View = column().apply {
        addView(themeSelector, row())
        addView(title(accessLabel, followsTheme = true), row())
        addView(permissions, row())
    }

    fun connection(selector: View, body: View, guide: View?): View = column().apply {
        layoutParams = row().apply { topMargin = dp(spacing.stackedGapDp) }
        addView(selector, row())
        guide?.let { addView(it, row().apply {
            marginStart = dp(spacing.sideInsetDp)
            marginEnd = dp(spacing.sideInsetDp)
        }) }
        addView(body, row().apply { topMargin = dp(spacing.bodyGapDp) })
    }

    fun connectionBody(firstProvider: View, secondProvider: View, inputAllowed: () -> Boolean) =
        ReverbControlScreenConnectionBody(context, theme, firstProvider, secondProvider, inputAllowed)

    fun targets(choices: List<View>): View = group().apply {
        layoutParams = row().apply { topMargin = dp(heading.titleTopInsetDp) }
        choices.forEachIndexed { index, choice -> row(choice, divided = index > 0) }
    }

    fun integrations(label: String, providers: View): View = column().apply {
        addView(title(label), row())
        addView(providers, row())
    }

    fun controller(): ReverbControlScreenController {
        val body = column().apply {
            setPaddingRelative(dp(spacing.sideInsetDp), 0, dp(spacing.sideInsetDp), dp(spacing.stackedGapDp))
        }
        return ReverbControlScreenController(column().apply { addView(group().apply { row(body) }, row()) }, body)
    }

    /** Actual bridge connection form with secure native editor flags and retained control handles.
     * Host alone owns credential values, validation, persistence and all operation callbacks. */
    fun bridgeController(editorTheme: ReverbTheme, originLabel: String, pairingLabel: String,
        rememberLabel: String, connectLabel: String, forgetLabel: String,
        onRemember: (Boolean) -> Unit, onConnect: () -> Unit, onForget: () -> Unit): ReverbControlBridgeController {
        val widgets = ReverbApplicationWidgets(context, editorTheme)
        val controller = controller()
        val fields = ReverbColumn(context)
        fun editor(label: String, password: Boolean) = widgets.input().apply {
            setSingleLine()
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            inputType = InputType.TYPE_CLASS_TEXT or (if (password) InputType.TYPE_TEXT_VARIATION_PASSWORD
                else InputType.TYPE_TEXT_VARIATION_URI)
            if (id == View.NO_ID) id = View.generateViewId()
            imeOptions = (if (password) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT) or
                EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            fields.addView(widgets.labeledInput(label, this))
        }
        val origin = editor(originLabel, false)
        val secret = editor(pairingLabel, true)
        origin.nextFocusForwardId = secret.id
        val remember = widgets.toggle(rememberLabel, onRemember)
        val connect = action(connectLabel, primary = true, onClick = onConnect).apply {
            filterTouchesWhenObscured = true
        }
        fields.addView(connect)
        val note = widgets.text(secondary = true).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val forget = action(forgetLabel, onClick = onForget).apply { filterTouchesWhenObscured = true }
        controller.content.addView(fields)
        controller.content.addView(remember)
        controller.content.addView(note)
        controller.content.addView(forget)
        return ReverbControlBridgeController(controller.view, controller.content, fields, origin,
            secret, remember, connect, note, forget)
    }

    fun exports(label: String): ReverbControlScreenExports {
        val rows = group()
        return ReverbControlScreenExports(column().apply {
            addView(title(label), row())
            addView(rows, row())
        }, rows)
    }

    fun browser(selection: View, installedChoice: View, authorization: View, disableBuiltIn: View): ReverbControlScreenBrowser {
        val installed = group().apply {
            row(installedChoice)
            row(authorization)
            row(disableBuiltIn, divided = true)
        }
        return ReverbControlScreenBrowser(column().apply {
            // The preceding shared theme selector owns this section boundary.
            layoutParams = row()
            addView(selection, row())
            addView(installed, row().apply { topMargin = dp(spacing.bodyGapDp) })
        }, installed)
    }

    fun requests(label: String, enabled: View, notifications: View, overlay: View, overlayPermission: View): View = column().apply {
        layoutParams = row().apply { topMargin = dp(spacing.trailingInsetDp) }
        addView(title(label), row())
        addView(group().apply {
            row(enabled)
            row(overlay, divided = true)
        }, row())
        // Permission requests own their warning-card surface, rather than inheriting
        // a toggle group's ordinary paint or appearing as a loose button underneath.
        addView(notifications, row().apply { topMargin = dp(spacing.stackedGapDp) })
        addView(overlayPermission, row().apply { topMargin = dp(spacing.stackedGapDp) })
    }

    fun debuggingDisclosure(message: String, actions: View): View = group(appearance.groupSurfaces.settingsWarning).apply {
        layoutParams = row().apply { bottomMargin = dp(spacing.stackedGapDp) }
        row(column().apply {
            setPaddingRelative(dp(heading.warningHorizontalInsetDp), dp(heading.warningVerticalInsetDp),
                dp(heading.warningHorizontalInsetDp), dp(heading.warningVerticalInsetDp))
            addView(environment.paragraph(context, message, ReverbTextRole.BODY_MEDIUM, theme.palette.onSurface), row())
            addView(actions, row())
        })
    }

    /** A standalone Control action; group and frame slots may replace its standalone spacing. */
    fun action(label: String, primary: Boolean = false, onClick: () -> Unit) = NativeMaterialButtonView(
        context, if (primary) appearance.buttons.filled else appearance.buttons.neutralText,
        theme.density, theme.fontResolver, onClick = onClick,
    ).apply {
        bind(label, true, theme.palette.buttonPalette, emphasized = primary)
        layoutParams = row().apply { topMargin = dp(spacing.stackedGapDp) }
    }
}

class ReverbControlScreenConnectionBody internal constructor(
    context: Context,
    theme: ReverbTheme,
    firstProvider: View,
    secondProvider: View,
    private val inputAllowed: () -> Boolean,
) : LinearLayout(context), NativeInputGate, ReverbTextSurfaceScope {
    override val acceptsNativeInput get() = inputAllowed()
    val note = NativeText(context, theme.palette.pageControls,
        theme.appearance.typography.nativeTextStyle(NativeTypographyRole.BODY_SMALL), NativeTextRole.MUTED).apply {
        visibility = GONE
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        val spacing = theme.appearance.settingsSelectors.retentionSection
        fun dp(value: Int) = (value * theme.density.density).roundToInt()
        setPaddingRelative(dp(spacing.sideInsetDp), dp(spacing.stackedGapDp),
            dp(spacing.sideInsetDp), dp(spacing.trailingInsetDp))
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {
                visibility = if (text.isNullOrEmpty()) GONE else VISIBLE
            }
            override fun afterTextChanged(text: Editable?) = Unit
        })
    }
    init {
        orientation = VERTICAL
        addView(firstProvider, LayoutParams(-1, -2))
        addView(secondProvider, LayoutParams(-1, -2))
        addView(note, LayoutParams(-1, -2))
    }
}

class ReverbControlScreenController internal constructor(val view: View, val content: LinearLayout)
class ReverbControlScreenExports internal constructor(val view: View, val rows: NativeGroupLayout)
class ReverbControlScreenBrowser internal constructor(val view: View, val installedSettings: View)

class ReverbControlBridgeController internal constructor(
    val view: View,
    val content: LinearLayout,
    val fields: LinearLayout,
    val origin: NativeTextField,
    val secret: NativeTextField,
    val remember: NativeToggleRow,
    val connect: NativeMaterialButtonView,
    val note: NativeText,
    val forget: NativeMaterialButtonView,
)
