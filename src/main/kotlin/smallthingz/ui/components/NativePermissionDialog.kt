package smallthingz.ui.components

import android.app.Activity
import android.app.Dialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.text.Layout
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.doOnLayout
import smallthingz.ui.common.ControlTheme
import smallthingz.ui.graphics.NoiseDrawable
import smallthingz.ui.text.NativeTypographyRole
import smallthingz.ui.text.font.createFontFamilyResolver
import smallthingz.ui.unit.Density
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Trusted, caller-resolved identity. Names belong in the localized question and accessibility. */
data class NativePermissionAppIdentity(
    val icon: Drawable?,
    val name: CharSequence,
    val packageName: String,
)

/**
 * App-to-app consent content in the existing guarded permission window. [summary] is the single
 * localized question (for example, "Allow Reader access to Library?"); no scope is inferred here.
 * Uses the available host width with shared insets, and two stacked full-width actions.
 */
fun createNativeAppAccessPermissionDialog(
    activity: Activity,
    theme: ControlTheme,
    requester: NativePermissionAppIdentity,
    recipient: NativePermissionAppIdentity,
    summary: CharSequence,
    denyLabel: CharSequence,
    allowLabel: CharSequence,
    onDeny: () -> Unit,
    onAllow: () -> Unit,
    onCancel: () -> Unit,
): NativePermissionDialog = NativePermissionDialog(NativePermissionWindow(
    activity, theme.colors, null, "", summary, denyLabel, allowLabel,
    onDeny = onDeny, onAllow = onAllow, onCancel = onCancel,
    appearance = theme.appearance, recipe = theme.appearance.modals.permissionDialog,
    appIdentities = requester to recipient,
))

/** A contained permission recipe; app identity, request text and authorization remain caller-owned. */
data class NativePermissionDialogRecipe(
    val maxWidthDp: Int = 360,
    val windowInsetDp: Int = 24,
    val contentInsetDp: Int = 24,
    val cornerRadiusDp: Float = 28f,
    val iconSizeDp: Int = 40,
    val identityGapDp: Int = 12,
    val requestGapDp: Int = 20,
    val scopeGapDp: Int = 16,
    val actionGapDp: Int = 4,
    val actionRadiusDp: Float = 12f,
    val actionSeamRadiusDp: Float = 4f,
    val actionMinimumHeightDp: Int = 56,
    /** Retained for constructor compatibility. Window grain follows the background material. */
    val noiseSeed: Int? = NoiseDrawable.SEED_BACKGROUND,
    val windowTheme: Int = android.R.style.Theme_Material_Dialog_NoActionBar,
    val dimAmount: Float? = null,
    val windowAnimations: Int? = null,
) {
    fun placeAtBottom(window: Window) = placeAtEdge(window, NativeDialogEdge.BOTTOM)

    internal fun placeAtEdge(window: Window, edge: NativeDialogEdge) {
        val gravity = if (edge == NativeDialogEdge.TOP) Gravity.TOP else Gravity.BOTTOM
        window.setGravity(gravity or Gravity.CENTER_HORIZONTAL)
        window.attributes = window.attributes.apply {
            y = (windowInsetDp * window.context.resources.displayMetrics.density).roundToInt()
        }
    }

    init {
        require(dimAmount == null || dimAmount in 0f..1f)
        require(maxWidthDp > 0 && windowInsetDp >= 0 && contentInsetDp >= 0)
        require(iconSizeDp > 0 && identityGapDp >= 0 && requestGapDp >= 0 && scopeGapDp >= 0 && actionGapDp >= 0)
        require(cornerRadiusDp.isFinite() && cornerRadiusDp >= 0 && actionRadiusDp.isFinite() && actionRadiusDp >= 0)
        require(actionSeamRadiusDp.isFinite() && actionSeamRadiusDp >= 0 && actionMinimumHeightDp >= 48)
    }
}

/**
 * Single-presentation permission window. Programmatic dismissal is silent and retires pending
 * cancellation; user cancellation belongs only to the current presentation. Main thread only.
 */
class NativePermissionDialog internal constructor(private val presentation: NativePermissionPresentation) {
    constructor(
        activity: Activity,
        theme: ControlTheme,
        icon: Drawable?,
        appName: CharSequence,
        summary: CharSequence,
        denyLabel: CharSequence,
        allowLabel: CharSequence,
        scopeBody: View? = null,
        onDeny: () -> Unit,
        onAllow: () -> Unit,
        onCancel: () -> Unit,
        recipe: NativePermissionDialogRecipe = theme.appearance.modals.permissionDialog,
        showDragHandle: Boolean = false,
    ) : this(NativePermissionWindow(activity, theme.colors, icon, appName, summary, denyLabel, allowLabel,
        scopeBody, onDeny, onAllow, onCancel, theme.appearance, recipe, showDragHandle))

    // Retain the legacy window field used by the existing in-module native-window contract tests.
    @Suppress("unused")
    private val dialog: Dialog? = (presentation as? NativePermissionWindow)?.dialog

    fun show() = presentation.show()
    fun showAtBottom() = presentation.showAtBottom()
    fun showAtEdge(edge: NativeDialogEdge) = presentation.showAtEdge(edge)
    fun dismiss() = presentation.dismiss()
    fun setBusy(value: Boolean) = presentation.setBusy(value)
    fun setAllowEnabled(enabled: Boolean) = presentation.setAllowEnabled(enabled)
    fun setProgress(message: CharSequence?) = presentation.setProgress(message)
    fun setError(message: CharSequence?) = presentation.setError(message)
}

/** Raw palette entry for the library's permission-window fixtures. */
@JvmSynthetic
@Suppress("FunctionName")
internal fun NativePermissionDialog(
    activity: Activity,
    colors: NativeColorScheme,
    icon: Drawable?,
    appName: CharSequence,
    summary: CharSequence,
    denyLabel: CharSequence,
    allowLabel: CharSequence,
    scopeBody: View? = null,
    onDeny: () -> Unit,
    onAllow: () -> Unit,
    onCancel: () -> Unit,
    appearance: NativeUiAppearance = NativeUiAppearance.Default,
    recipe: NativePermissionDialogRecipe = appearance.modals.permissionDialog,
    showDragHandle: Boolean = false,
): NativePermissionDialog = NativePermissionDialog(NativePermissionWindow(activity, colors, icon, appName, summary,
    denyLabel, allowLabel, scopeBody, onDeny, onAllow, onCancel, appearance, recipe, showDragHandle))

private class NativePermissionWindow(
    activity: Activity,
    private val colors: NativeColorScheme,
    icon: Drawable?,
    appName: CharSequence,
    summary: CharSequence,
    private val denyLabel: CharSequence,
    private val allowLabel: CharSequence,
    scopeBody: View? = null,
    private val onDeny: () -> Unit,
    private val onAllow: () -> Unit,
    private val onCancel: () -> Unit,
    private val appearance: NativeUiAppearance = NativeUiAppearance.Default,
    private val recipe: NativePermissionDialogRecipe = appearance.modals.permissionDialog,
    showDragHandle: Boolean = false,
    private val appIdentities: Pair<NativePermissionAppIdentity, NativePermissionAppIdentity>? = null,
) : NativePermissionPresentation {
    private val hostWindow = activity.window
    private val host = hostWindow.decorView
    private val density = Density(activity)
    private var placementEdge: NativeDialogEdge? = null
    private var edgeHost: PermissionEdgeHost? = null
    private val edgeWidthDp = colors.modalEdgeWidthDp()
    private val edgeBandPx = if (Color.alpha(colors.border) == 0) 0
        else ceil(edgeWidthDp * density.density).toInt()
    private val surfaceStyle = NativeSurfaceStyle(
        fillColor = appearance.modals.sheet.surfaceColor(colors),
        cornerRadiusDp = recipe.cornerRadiusDp,
        outlineColor = colors.border,
        outlineWidthDp = edgeWidthDp,
        noise = appearance.backdrops.windowGrainSeed != null && colors.backgroundGrain > 0f,
        noiseSeed = appearance.backdrops.windowGrainSeed ?: NoiseDrawable.SEED_BACKGROUND,
    )
    private val surface: NativeSurface
    private val fonts = createFontFamilyResolver(activity)
    private val handleRuntime = if (showDragHandle) NativeModalWindowRuntime(activity) else null
    private var busy = false
    private var allowEnabled = true
    private var ended = false
    private var shown = false
    private var inputFocused = false
    private var escapeDown = false
    private var blockedGesture = false
    private val error = text(activity, "", NativeTypographyRole.BODY_MEDIUM, colors.error)
    private val progress = text(activity, "", NativeTypographyRole.BODY_SMALL, colors.muted)
    private val allow: NativeMaterialButtonView = action(activity, appearance.buttons.filled.forDialogAction()) {
        if (!busy && allowEnabled) { setBusy(true); onAllow() }
    }.apply {
        setLeadingIcon(smallthingz.ui.icons.MaterialRoundedIconDrawable(
            smallthingz.ui.icons.MaterialRoundedIcon.Check, density.density, colors.ink))
    }
    private val deny: NativeMaterialButtonView = action(activity, appearance.buttons.text.forDialogAction()) {
        if (!busy) { setBusy(true); onDeny() }
    }.apply {
        setLeadingIcon(smallthingz.ui.icons.MaterialRoundedIconDrawable(
            smallthingz.ui.icons.MaterialRoundedIcon.Close, density.density, colors.ink))
    }
    val dialog: Dialog = object : Dialog(activity, recipe.windowTheme) {
        override fun cancel() {
            if (busy || !ownsInputFocus()) return
            dismiss()
            onCancel()
        }

        override fun dismiss() {
            if (ended) return
            ended = true
            inputFocused = false
            escapeDown = false
            handleRuntime.use { allow.use { deny.use { super.dismiss() } } }
        }

        override fun onWindowFocusChanged(hasFocus: Boolean) {
            inputFocused = false
            // A View can keep local focus while another window owns input. Neither its pending
            // activation nor Escape/Back tracking may survive that window ownership transition.
            cancelPendingInput()
            super.onWindowFocusChanged(hasFocus)
            inputFocused = hasFocus && !ended
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (!ownsInputFocus()) {
                cancelPendingInput()
                return true
            }
            val escape = event.keyCode == KeyEvent.KEYCODE_ESCAPE
            if (escape && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) escapeDown = false
            return try {
                super.dispatchKeyEvent(event)
            } finally {
                // A focused child may consume the UP after our fallback accepted its DOWN.
                if (escape && event.action == KeyEvent.ACTION_UP) escapeDown = false
            }
        }

        // Dialog dispatches to the focused child before these fallback handlers.
        override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
            if (keyCode != KeyEvent.KEYCODE_ESCAPE) return super.onKeyDown(keyCode, event)
            if (event.repeatCount == 0) {
                escapeDown = !busy && ownsInputFocus() && event.hasNoModifiers()
                if (escapeDown) event.startTracking()
            }
            return true
        }

        override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
            if (keyCode != KeyEvent.KEYCODE_ESCAPE) return super.onKeyUp(keyCode, event)
            val accepted = escapeDown && event.isTracking && !event.isCanceled && event.hasNoModifiers() && !busy && ownsInputFocus()
            escapeDown = false
            if (accepted) cancel()
            return true
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (!ownsInputFocus()) {
                cancelPendingInput()
                return true
            }
            if (event.actionMasked == MotionEvent.ACTION_DOWN) blockedGesture = false
            val obscured = event.flags and MotionEvent.FLAG_WINDOW_IS_OBSCURED != 0 ||
                (Build.VERSION.SDK_INT >= 29 && event.flags and MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED != 0)
            if (obscured && !blockedGesture) {
                blockedGesture = true
                // A child filtering obscured touches still needs to receive its terminal cancel.
                val cancel = MotionEvent.obtain(event.downTime, event.eventTime, MotionEvent.ACTION_CANCEL,
                    event.pointerCount,
                    Array(event.pointerCount) { i -> MotionEvent.PointerProperties().also { event.getPointerProperties(i, it) } },
                    Array(event.pointerCount) { i -> MotionEvent.PointerCoords().also { event.getPointerCoords(i, it) } },
                    event.metaState, event.buttonState, event.xPrecision, event.yPrecision, event.deviceId,
                    event.edgeFlags, event.source, 0)
                try {
                    super.dispatchTouchEvent(cancel)
                } finally { cancel.recycle() }
                allow.cancelInput()
                deny.cancelInput()
            }
            return if (blockedGesture) true else super.dispatchTouchEvent(event)
        }
    }
    private val window = requireNotNull(dialog.window)
    private val resize = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
        if (r - l != or - ol || b - t != ob - ot) sizeWindow()
    }

    private fun ownsInputFocus(): Boolean = !ended && shown && inputFocused && dialog.isShowing &&
        window.decorView.let { it.isAttachedToWindow && it.isShown && it.hasWindowFocus() }

    private fun cancelPendingInput() {
        escapeDown = false
        // Only a new focused DOWN can admit another pointer gesture.
        blockedGesture = true
        allow.cancelInput()
        deny.cancelInput()
        window.peekDecorView()?.let { decor ->
            decor.cancelPendingInputEvents()
            decor.keyDispatcherState?.reset()
        }
    }

    init {
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val identity = appIdentities?.let { (requester, recipient) ->
                appAccessIdentity(activity, requester, recipient)
            } ?: LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                if (icon != null) addView(ImageView(activity).apply {
                    setImageDrawable(icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(dp(recipe.iconSizeDp), dp(recipe.iconSizeDp)))
                addView(text(activity, appName, NativeTypographyRole.TITLE_MEDIUM, colors.ink).apply {
                    isAccessibilityHeading = true
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                    if (icon != null) marginStart = dp(recipe.identityGapDp)
                })
            }
            addView(identity, row())
            addView(text(activity, summary, NativeTypographyRole.TITLE_LARGE, colors.ink, centered = true).apply {
                if (appIdentities != null) {
                    isAccessibilityHeading = true
                    // Announce the directional question before the two identity nodes.
                    accessibilityTraversalBefore = (identity as ViewGroup).getChildAt(0).id
                }
            },
                row(recipe.requestGapDp))
            if (scopeBody != null) addView(scopeBody, row(recipe.scopeGapDp))
            error.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            error.visibility = View.GONE
            addView(error, row(recipe.scopeGapDp))
        }
        val actions = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            progress.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            progress.visibility = View.GONE
            addView(progress, row())
            val decisions = if (appIdentities == null)
                NativeMergedActionLayout(activity, listOf(allow, deny), colors).asActionFooter()
            else FrameLayout(activity).apply {
                setPadding(0, 0, 0,
                    (NativeMergedActionLayout.ACTION_FOOTER_BOTTOM_PADDING_DP * density.density).roundToInt())
                addView(NativeGroupLayout(activity, recipe.actionRadiusDp).apply {
                    setSurfacePreset(colors.surfacePreset)
                    setPalette(colors.surfaceContainerHigh, colors.border)
                    listOf(allow, deny).forEachIndexed { index, button ->
                        button.joinActionSurface()
                        addRow(button, NativeGroupLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                            dividerTop = index > 0
                        })
                    }
                }, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
            addView(decisions,
                row(recipe.scopeGapDp))
        }
        val handle = handleRuntime?.let {
            createNativeDialogDragHandle(activity, colors, appearance, it, dialog::cancel)
        }
        val panel = NativeBoundedDialogContentLayout(activity, body, actions, recipe.contentInsetDp,
            availableHeight = { Rect().also(host::getWindowVisibleDisplayFrame).height() }, header = handle)
        surface = NativeSurface(activity, surfaceStyle).apply {
            setNoiseIntensity(colors.backgroundGrain)
            addView(panel, ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        surface.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                host.addOnLayoutChangeListener(resize)
                handleRuntime?.setStarted(true)
            }

            override fun onViewDetachedFromWindow(view: View) {
                host.removeOnLayoutChangeListener(resize)
                handleRuntime?.setStarted(false)
            }
        })
        dialog.setTitle(summary)
        dialog.setContentView(surface)
        if (Build.VERSION.SDK_INT >= 29) window.decorView.isForceDarkAllowed = false
        // A stray outside tap should not discard a permission request during multi-window transitions.
        dialog.setCanceledOnTouchOutside(false)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.setGravity(Gravity.CENTER)
        recipe.windowAnimations?.let(window::setWindowAnimations)
        recipe.dimAmount?.let { amount ->
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(amount)
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        bindActions()
    }

    private fun appAccessIdentity(activity: Activity, requester: NativePermissionAppIdentity,
        recipient: NativePermissionAppIdentity): View {
        fun app(identity: NativePermissionAppIdentity) = LinearLayout(activity).apply {
            id = View.generateViewId()
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            isScreenReaderFocusable = true
            contentDescription = "${identity.name}, ${identity.packageName}"
            addView(ImageView(activity).apply {
                setImageDrawable(identity.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(recipe.iconSizeDp), dp(recipe.iconSizeDp)))
            addView(text(activity, identity.packageName, NativeTypographyRole.BODY_SMALL, colors.muted,
                centered = true).apply {
                // Package identifiers retain their spelling/direction even in an RTL presentation.
                textDirection = View.TEXT_DIRECTION_LTR
                breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
                hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, row(recipe.identityGapDp))
        }
        val from = app(requester)
        val to = app(recipient).apply { accessibilityTraversalAfter = from.id }
        val arrow = object : NativeText(activity, colors.pageControls,
            appearance.modals.typography.nativeTextStyle(NativeTypographyRole.TITLE_LARGE)) {
            override fun onRtlPropertiesChanged(layoutDirection: Int) {
                super.onRtlPropertiesChanged(layoutDirection)
                text = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) "\u2190" else "\u2192"
            }
        }.apply {
            text = "\u2192"
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_LTR
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        return LinearLayout(activity).apply {
            id = View.generateViewId()
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(from, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(arrow, LinearLayout.LayoutParams(WRAP_CONTENT, dp(recipe.iconSizeDp)).apply {
                marginStart = dp(recipe.identityGapDp)
                marginEnd = dp(recipe.identityGapDp)
            })
            addView(to, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
    }

    private fun text(activity: Activity, value: CharSequence, role: NativeTypographyRole, color: Int,
        centered: Boolean = false): NativeText {
        val style = appearance.modals.typography.nativeTextStyle(role)
        return NativeText(activity, colors.pageControls.copy(content = color), style).apply {
            text = value
            gravity = if (centered) Gravity.CENTER else Gravity.START
        }
    }

    private fun action(activity: Activity, source: NativeButtonRecipe, click: () -> Unit): NativeMaterialButtonView =
        object : NativeMaterialButtonView(activity, source.copy(surface = source.surface.copy(
            assignedSize = false, minimumHeightDp = recipe.actionMinimumHeightDp, radiusDp = 0f)),
            density, fonts, onClick = { if (ownsInputFocus()) click() }) {
            override fun performClick(): Boolean = ownsInputFocus() && super.performClick()

            override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
                if (action == AccessibilityNodeInfo.ACTION_CLICK && !ownsInputFocus()) return false
                return super.performAccessibilityAction(action, arguments)
            }
        }

    private fun row(top: Int = 0) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) }
    private fun dp(value: Int) = (value * density.density).roundToInt()

    private fun sizeWindow() {
        val frame = Rect().also(host::getWindowVisibleDisplayFrame)
        val available = minOf(host.width.takeIf { it > 0 } ?: frame.width(), frame.width().takeIf { it > 0 } ?: Int.MAX_VALUE)
        val insetWidth = (available - dp(recipe.windowInsetDp * 2)).coerceAtLeast(1)
        val panelWidth = if (appIdentities != null) insetWidth else minOf(insetWidth, dp(recipe.maxWidthDp))
        val horizontalPaintSpace = if (edgeHost == null) 0
            else minOf(edgeBandPx, (available - panelWidth).coerceAtLeast(0) / 2)
        edgeHost?.setHorizontalPaintSpace(horizontalPaintSpace)
        window.setLayout(panelWidth + 2 * horizontalPaintSpace, WRAP_CONTENT)
    }

    override fun showAtBottom() {
        if (!shown) {
            placementEdge = NativeDialogEdge.BOTTOM
            recipe.placeAtBottom(window)
        }
        show()
    }

    /** Edge placement is opt-in so callers keep their existing consent flow by default. */
    override fun showAtEdge(edge: NativeDialogEdge) {
        if (!shown) {
            placementEdge = edge
            recipe.placeAtEdge(window, edge)
            if (recipe.windowAnimations == null) {
                window.setWindowAnimations(if (edge == NativeDialogEdge.TOP)
                    smallthingz.ui.R.style.NativePermissionEnterFromTop else smallthingz.ui.R.style.NativePermissionEnterFromBottom)
            }
        }
        show()
    }

    override fun show() {
        check(!ended) { "Create a new permission dialog for each presentation" }
        if (shown) return
        shown = true
        try {
            val edge = placementEdge
            if (edge != null && edgeBandPx > 0) {
                (surface.parent as ViewGroup).removeView(surface)
                surface.applyStyle(surfaceStyle.copy(outlineColor = null))
                val host = PermissionEdgeHost(surface, edge, density.density, recipe.cornerRadiusDp,
                    colors.border, edgeWidthDp, edgeBandPx)
                edgeHost = host
                dialog.setContentView(host)
            }
            val secure = WindowManager.LayoutParams.FLAG_SECURE
            window.setFlags(hostWindow.attributes.flags and secure, secure)
            dialog.show()
            sizeWindow()
        } catch (failure: Throwable) {
            try { dismiss() } catch (cleanup: Throwable) { if (cleanup !== failure) failure.addSuppressed(cleanup) }
            throw failure
        }
    }

    override fun dismiss() = dialog.dismiss()

    /** Busy disables both actions and Back; the supplied scope view stays caller-owned. */
    override fun setBusy(value: Boolean) {
        busy = value
        escapeDown = false
        dialog.setCancelable(!value)
        dialog.setCanceledOnTouchOutside(false)
        bindActions()
    }

    private fun bindActions() {
        // Permission actions use the primary pair; keep the normal dialog surface unchanged.
        val palette = colors.buttonPalette.copy(tonalSurface = colors.primary, onTonal = colors.onPrimary)
        allow.bind(allowLabel.toString(), allowEnabled && !busy, palette)
        deny.bind(denyLabel.toString(), !busy, palette)
    }

    /** Retains Allow availability across busy transitions. */
    override fun setAllowEnabled(enabled: Boolean) {
        allowEnabled = enabled
        bindActions()
    }

    /** Optional localized progress supplied by the consumer, without replacing either action label. */
    override fun setProgress(message: CharSequence?) {
        progress.setText(message?.toString().orEmpty())
        progress.visibility = if (message.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    override fun setError(message: CharSequence?) {
        error.setText(message?.toString().orEmpty())
        error.visibility = if (message.isNullOrEmpty()) View.GONE else View.VISIBLE
        if (error.visibility == View.VISIBLE) error.doOnLayout {
            if (error.visibility == View.VISIBLE) error.requestRectangleOnScreen(Rect(0, 0, error.width, error.height))
        }
    }
}

/** Gives the exterior lip its own window pixels while the rounded panel retains clipping and input. */
private class PermissionEdgeHost(
    private val surface: NativeSurface,
    private val entry: NativeDialogEdge,
    private val density: Float,
    private val radiusDp: Float,
    private val edgeColor: Int,
    private val edgeWidthDp: Float,
    band: Int,
) : FrameLayout(surface.context) {
    private val highlight = NativeModalEdgeHighlight()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        val exposedTop = entry == NativeDialogEdge.BOTTOM
        setPadding(0, if (exposedTop) band else 0, 0, if (exposedTop) 0 else band)
        addView(surface, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    fun setHorizontalPaintSpace(pixels: Int) {
        if (paddingLeft != pixels) setPadding(pixels, paddingTop, pixels, paddingBottom)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val radius = minOf(radiusDp * density, minOf(surface.width, surface.height) / 2f)
        highlight.update(surface.width, surface.height, radius, density, entry, edgeColor, edgeWidthDp)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val checkpoint = canvas.save()
        canvas.translate(surface.left.toFloat(), surface.top.toFloat())
        try {
            highlight.draw(canvas)
        } finally {
            canvas.restoreToCount(checkpoint)
        }
    }
}
