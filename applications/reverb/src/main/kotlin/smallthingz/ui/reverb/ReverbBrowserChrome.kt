package smallthingz.ui.reverb

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Outline
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.text.Spanned
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.ViewOutlineProvider
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView.BufferType
import androidx.annotation.DrawableRes
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import smallthingz.ui.components.NativeDeterminateLinearProgress
import smallthingz.ui.components.NativeTextField
import smallthingz.ui.components.NativeTextFieldStyle
import smallthingz.ui.components.NativeToolbarActionTone
import smallthingz.ui.components.NativeToolbarBackground
import smallthingz.ui.components.acceptsNativeInput
import smallthingz.ui.controls.ControlPalette
import kotlin.math.roundToInt

/** Existing shared glyphs are preferred; a resource is semantic icon content, not a style override. */
sealed interface ReverbBrowserChromeIcon {
    data class Shared(val icon: ReverbIcon) : ReverbBrowserChromeIcon
    data class Resource(@DrawableRes val id: Int) : ReverbBrowserChromeIcon
}

internal fun ReverbBrowserChromeIcon.drawable(context: Context, theme: ReverbTheme, tint: Int = theme.palette.ink): Drawable? = when (this) {
    is ReverbBrowserChromeIcon.Shared -> ReverbIconDrawable(icon, theme.density.density, tint)
    is ReverbBrowserChromeIcon.Resource -> context.getDrawable(id)?.mutate()?.apply { setTint(tint) }
}

data class ReverbBrowserChromeAction(val id: String, val label: String, val icon: ReverbBrowserChromeIcon, val enabled: Boolean = true)

/** Canonical toolbar action with current semantic content and independent input retirement. */
class ReverbBrowserChromeActionView internal constructor(context: Context, private var theme: ReverbTheme,
    initial: ReverbBrowserChromeAction, onAction: (String) -> Unit,
    inputAllowed: () -> Boolean = { true },
) : ReverbToolbarActionView(context, theme.density.density, theme.palette, { null }, initial.label,
    sharedSurface = true, rolePresent = true), AutoCloseable {
    private var action = initial
    private var bindingRevision = 0L
    private var callback: ((String) -> Unit)? = onAction
    private var admission: (() -> Boolean)? = inputAllowed
    private var closed = false
    private var bound = false
    // Retain semantic count across appearance/content bindings, not just a one-off drawable.
    private var tabCount: Int? = null
    private var glyphOffsetDp = 0f
    internal fun bindGlyphOffset(offsetDp: Float) {
        if (closed || glyphOffsetDp == offsetDp) return
        glyphOffsetDp = offsetDp
        bound = false
        bindContent(action)
    }
    init {
        // Browser controls share their parent's material, while each keeps a full input target.
        bindStyle(theme.appearance.toolbars.action.copy(sizeDp = 48f, glyphDp = 22f))
        bindContent(initial)
    }
    internal fun bindTheme(next: ReverbTheme) {
        if (closed || theme === next) return
        theme = next
        bound = false
        bindContent(action)
    }
    internal fun bindTabCount(count: Int) {
        if (closed || tabCount == count) return
        require(count >= 0)
        tabCount = count
        bound = false
        bindContent(action)
    }
    fun bindContent(next: ReverbBrowserChromeAction) {
        if (closed) return
        if (bound && action == next) return
        bound = true
        bindingRevision++
        if (action.id != next.id || !next.enabled) cancelInput()
        action = next
        val drawable = tabCount?.let { ReverbBrowserTabCountDrawable(it, theme.density.density, sampledIconTint) }
            ?: requireNotNull(next.icon.drawable(context, theme, sampledIconTint))
        setGlyph(if (glyphOffsetDp == 0f) drawable else BrowserToolbarGlyph(drawable,
            glyphOffsetDp * theme.density.density), sampledIconTint)
        setDescription(next.label)
        accessibilityAction.tooltipText = next.label
        accessibilityAction.filterTouchesWhenObscured = true
        bindToolbarAction(theme.density.density, theme.palette, next.enabled, NativeToolbarActionTone.MUTED) {
            val current = action
            val revision = bindingRevision
            val deliver = callback
            fun currentOwner() = !closed && isEnabled && current.enabled && action === current && bindingRevision == revision
            if (currentOwner() && accessibilityAction.browserPanelAdmitsInput() && currentOwner() &&
                admission?.invoke() == true && accessibilityAction.browserPanelAdmitsInput() && currentOwner())
                deliver?.invoke(current.id)
        }
    }
    override fun onCancelPendingInputEvents() {
        super.onCancelPendingInputEvents()
        cancelInput()
    }
    override fun close() {
        if (closed) return
        closed = true
        callback = null
        admission = null
        cancelInput()
        bindToolbarAction(theme.density.density, theme.palette, false, NativeToolbarActionTone.MUTED) {}
    }
}

/** One address silhouette also clips the site action's focus/pressed paint on software canvases. */
private class BrowserAddressSurface(context: Context) : FrameLayout(context) {
    private val clip = Path()
    private fun radius() = minOf(24f * resources.displayMetrics.density, width / 2f, height / 2f)
    init {
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, width, height, radius())
            }
        }
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        refreshGeometry()
    }
    fun refreshGeometry() {
        clip.rewind()
        clip.addRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), radius(), radius(), Path.Direction.CW)
        invalidateOutline()
        invalidate()
    }
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshGeometry()
    }
    override fun draw(canvas: Canvas) {
        if (canvas.isHardwareAccelerated) super.draw(canvas) else {
            val checkpoint = canvas.save()
            try { canvas.clipPath(clip); super.draw(canvas) }
            finally { canvas.restoreToCount(checkpoint) }
        }
    }
}

/** Optical spacing only: adjacent browser utilities retain separate, nonoverlapping48dp targets. */
private class BrowserToolbarGlyph(drawable: Drawable, private val offsetPx: Float) : DrawableWrapper(drawable) {
    override fun draw(canvas: Canvas) {
        val checkpoint = canvas.save()
        try {
            canvas.translate(if (layoutDirection == View.LAYOUT_DIRECTION_RTL) -offsetPx else offsetPx, 0f)
            super.draw(canvas)
        } finally { canvas.restoreToCount(checkpoint) }
    }
}

/** Presentation-only browser chrome. The host owns the editor's navigation and all renderer lifecycle. */
open class ReverbBrowserChrome(context: Context, private var chromeTheme: ReverbTheme,
    addressHint: String, site: ReverbBrowserChromeAction, tabs: ReverbBrowserChromeAction, menu: ReverbBrowserChromeAction,
) : ReverbBrowserPanelLayout(context) {
    var onChromeAction: ((String) -> Unit)? = null
    var chromeInputAllowed: (() -> Boolean)? = null
    var canSwipeToolbar: (() -> Boolean)? = null
    var onToolbarSwipe: ((Int) -> Unit)? = null
    private fun admitsChromeAction() = !panelClosed && chromeInputAllowed?.invoke() == true
    private fun action(id: String) {
        // All reentrant admission runs inside the button's captured owner/revision check.
        if (!panelClosed) onChromeAction?.invoke(id)
    }
    val siteAction = ReverbBrowserChromeActionView(context, chromeTheme, site, ::action, ::admitsChromeAction)
    val tabsAction = ReverbBrowserChromeActionView(context, chromeTheme, tabs, ::action, ::admitsChromeAction).apply { bindGlyphOffset(6f) }
    val menuAction = ReverbBrowserChromeActionView(context, chromeTheme, menu, ::action, ::admitsChromeAction).apply { bindGlyphOffset(-6f) }
    private val field = chromeTheme.appearance.compactField.style
    // One elongated address surface identifies the native editor. Utility actions retain the
    // continuous toolbar material; the field has neither a button outline nor elevation.
    val addressEditor: NativeTextField = ReverbBrowserChromeAddressEditor(context, chromeTheme.palette.pageControls,
        field.copy(outlined = false, filled = true, radiusDp = 24f, minHeightDp = 48f,
            startPaddingDp = 48f, endPaddingDp = 12f, verticalPaddingDp = 8f)).apply {
        hint = addressHint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setSingleLine(true)
        setSelectAllOnFocus(true)
        textDirection = View.TEXT_DIRECTION_LOCALE
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        isSaveEnabled = false
        imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        includeFontPadding = false
    }
    // The site action is inside the same filled address silhouette. Reserve its complete
    // input target in the editor padding; text selection and composition remain native.
    private val addressSurface = BrowserAddressSurface(context).apply {
        addView(addressEditor, FrameLayout.LayoutParams(-1, -2))
        addView(siteAction, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL))
    }
    val pageHost = FrameLayout(context)
    private lateinit var toolbarBackground: NativeToolbarBackground
    val chromeToolbar: View = ReverbBrowserPanelSwipe(context, { dp(56).toFloat() },
        canSwipe = { !panelClosed && browserPanelAdmitsInput() && canSwipeToolbar?.invoke() == true },
        onSwipe = { if (!panelClosed && canSwipeToolbar?.invoke() == true) onToolbarSwipe?.invoke(it) }).apply {
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val recipe = chromeTheme.appearance.toolbars
            toolbarBackground = NativeToolbarBackground(this, recipe, chromeTheme.palette) { ReverbTextSurface.invalidate(this) }
            minimumHeight = recipe.compactHeightPx(chromeTheme.density.density)
            val inset = (recipe.centeredPaddingDp * chromeTheme.density.density).roundToInt()
            setPaddingRelative(inset, 0, inset, 0)
            addView(addressSurface, LayoutParams(0, -2, 1f))
            addView(tabsAction)
            addView(menuAction)
        }, FrameLayout.LayoutParams(-1, -2))
    }
    private val progress = ReverbBrowserChromeProgress(context, chromeTheme).apply {
        bindSurfacePreset(chromeTheme.palette.surfacePreset)
        visibility = INVISIBLE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    init {
        background = chromeTheme.appearance.backdrops.pageBackground(chromeTheme.palette)
        chromeToolbar.setPadding(0, dp(4), 0, dp(4))
        chromeToolbar.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (toolbarHidden && bottom - top != oldBottom - oldTop) showToolbar()
        }
        addView(chromeToolbar, LayoutParams(-1, -2))
        addView(progress, LayoutParams(-1, -2))
        addView(pageHost, LayoutParams(-1, 0, 1f))
    }
    var toolbarAtBottom = false
        private set
    var toolbarHidden = false
        private set
    private var toolbarAnimation: ValueAnimator? = null

    /** Keep the renderer attached, including its current input and video sessions. */
    fun positionToolbar(atBottom: Boolean) {
        if (panelClosed || toolbarAtBottom == atBottom) return
        showToolbar()
        toolbarAtBottom = atBottom
        // Reorder retained children, not remove/re-add them: the address
        // editor can own an active IME composition and pageHost a WebView.
        if (atBottom) {
            bringChildToFront(progress)
            bringChildToFront(chromeToolbar)
        } else {
            bringChildToFront(chromeToolbar)
            bringChildToFront(progress)
            bringChildToFront(pageHost)
        }
    }

    fun showToolbar() {
        val active = toolbarAnimation
        toolbarAnimation = null
        active?.cancel()
        toolbarHidden = false
        applyToolbarOffset(0)
    }

    /** Change the renderer's viewport along with the bar, including during a reversal. */
    fun animateToolbarHidden(hidden: Boolean) {
        if (panelClosed || toolbarHidden == hidden || chromeToolbar.visibility != VISIBLE) return
        toolbarHidden = hidden
        val active = toolbarAnimation
        toolbarAnimation = null
        active?.cancel()
        val params = chromeToolbar.layoutParams as LayoutParams
        val from = if (toolbarAtBottom) params.bottomMargin else params.topMargin
        val to = if (hidden) -chromeToolbar.height else 0
        if (!isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled() || from == to) {
            applyToolbarOffset(to)
            return
        }
        val motion = ValueAnimator.ofInt(from, to)
        toolbarAnimation = motion
        motion.duration = 180
        motion.interpolator = DecelerateInterpolator()
        motion.addUpdateListener {
            if (toolbarAnimation === motion) applyToolbarOffset(it.animatedValue as Int)
        }
        motion.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (toolbarAnimation === motion) {
                    toolbarAnimation = null
                    applyToolbarOffset(to)
                }
            }
        })
        motion.start()
    }

    private fun applyToolbarOffset(value: Int) {
        val params = chromeToolbar.layoutParams as LayoutParams
        if (params.topMargin + params.bottomMargin == value) return
        params.topMargin = if (toolbarAtBottom) 0 else value
        params.bottomMargin = if (toolbarAtBottom) value else 0
        chromeToolbar.requestLayout()
    }

    /** Match the empty renderer canvas to the requested website scheme before first paint. */
    fun bindRendererScheme(renderer: android.webkit.WebView, dark: Boolean) {
        renderer.setBackgroundColor(if (dark) android.graphics.Color.rgb(18, 18, 18) else android.graphics.Color.WHITE)
    }

    /** Repaint retained presentation only; never bind editor text or touch renderer ownership. */
    fun bindTheme(theme: ReverbTheme) {
        if (panelClosed || chromeTheme === theme) return
        // Retire toolbar presses/swipes only. pageHost contains caller-owned WebViews;
        // retained start/settings/tab panels retire their own input in their bindTheme.
        chromeToolbar.cancelBrowserPanelInput()
        chromeTheme = theme
        background = theme.appearance.backdrops.pageBackground(theme.palette)
        toolbarBackground.bind(theme.appearance.toolbars, theme.palette)
        siteAction.bindTheme(theme); tabsAction.bindTheme(theme); menuAction.bindTheme(theme)
        (addressEditor as ReverbBrowserChromeAddressEditor).bindTheme(theme)
        addressSurface.refreshGeometry()
        progress.bindTheme(theme)
        ReverbTextSurface.invalidate(this)
    }
    /** Retained-owner admission while a shared modal owns window focus. The modal must gate its own input. */
    protected fun browserActionOwnerPresent(owner: View): Boolean {
        fun present() = !panelClosed && owner.isEnabled && owner.isAttachedToWindow && owner.isShown &&
            owner.windowVisibility == VISIBLE
        return present() && owner.acceptsNativeInput() && present()
    }
    fun bindSiteAction(content: ReverbBrowserChromeAction, state: String) {
        if (panelClosed) return
        siteAction.bindContent(content)
        ViewCompat.setStateDescription(siteAction.accessibilityAction, state)
    }
    /** Compatibility binding: update speech without discarding an already bound numeric glyph. */
    fun bindTabCount(description: String) {
        if (!panelClosed) ViewCompat.setStateDescription(tabsAction.accessibilityAction, description)
    }
    /** The host owns the actual count and its localized accessible description. */
    fun bindTabCount(count: Int, description: String) {
        if (panelClosed) return
        tabsAction.bindTabCount(count)
        bindTabCount(description)
    }
    fun bindLoading(value: Float, operation: Long, loading: Boolean, chromeVisible: Boolean) {
        if (panelClosed) return
        progress.bindSurfacePreset(chromeTheme.palette.surfacePreset)
        progress.visibility = if (!chromeVisible) GONE else if (loading) VISIBLE else INVISIBLE
        progress.bind(value, chromeTheme.palette.primary, chromeTheme.palette.pageControls.outline, chromeTheme.density.density,
            operationId = operation, terminal = !loading)
    }
    /** Insets remaining after the outer frame and any panel-owned bottom action dock. */
    fun applyContentSafeInsets(insets: Insets) {
        if (panelClosed) return
        if (paddingLeft != insets.left || paddingTop != insets.top ||
            paddingRight != insets.right || paddingBottom != insets.bottom) {
            setPadding(insets.left, insets.top, insets.right, insets.bottom)
        }
    }
    /** Renderer and shared panels are semantic content slots, not caller-configurable geometry. */
    fun bindAddressDirection(draft: Boolean) {
        addressEditor.textDirection = when {
            addressEditor.text.isNullOrEmpty() -> View.TEXT_DIRECTION_LOCALE
            addressEditor.hasFocus() || draft -> View.TEXT_DIRECTION_FIRST_STRONG
            else -> View.TEXT_DIRECTION_LTR
        }
    }

    fun alignAddressOrigin(committed: String?) {
        val field = addressEditor
        if (committed != null && field.scrollX != 0 && !field.hasFocus() &&
            android.text.TextUtils.equals(field.text, committed)) field.scrollTo(0, field.scrollY)
    }

    fun attachRenderer(renderer: View) { pageHost.addView(renderer, FrameLayout.LayoutParams(-1, -1)) }
    fun attachStartPage(content: ReverbBrowserChromeStartPage) { pageHost.addView(content, FrameLayout.LayoutParams(-1, -1)) }
    fun attachFailurePage(content: ReverbBrowserChromeFailurePage) { pageHost.addView(content, FrameLayout.LayoutParams(-1, -1)) }
    fun attachBrowserPanel(panel: ReverbBrowserPanelLayout) { addView(panel, LayoutParams(-1, 0, 1f)) }
    fun attachToBrowserHost(host: FrameLayout) { host.addView(this, FrameLayout.LayoutParams(-1, -1)) }
    override fun onDetachedFromWindow() {
        showToolbar()
        super.onDetachedFromWindow()
    }
    override fun close() {
        if (panelClosed) return
        showToolbar()
        super.close()
        onChromeAction = null; chromeInputAllowed = null; canSwipeToolbar = null; onToolbarSwipe = null
        siteAction.close(); tabsAction.close(); menuAction.close()
        addressEditor.setOnEditorActionListener(null)
        addressEditor.onFocusChangeListener = null
        addressEditor.setOnScrollChangeListener(null)
    }
    private fun dp(value: Int) = (value * chromeTheme.density.density).roundToInt()
}

/** Native single-line editing keeps its input budget; binding a committed URL or draft is lossless. */
private class ReverbBrowserChromeAddressEditor(context: Context, palette: ControlPalette, style: NativeTextFieldStyle) :
    NativeTextField(context, palette, style) {
    private var settingText = 0
    private var accessibilityInput = 0
    private val focusRadiusDp = style.radiusDp
    private val focusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.accent
        this.style = Paint.Style.STROKE
    }
    init {
        // TextView otherwise adds its own 5,000-character filter, including on setText(). A
        // LengthFilter subclass also prevents later setSingleLine/inputType calls replacing it.
        val userLimit = object : InputFilter.LengthFilter(5000) {
            override fun filter(source: CharSequence, start: Int, end: Int, dest: Spanned,
                dstart: Int, dend: Int): CharSequence? =
                if (settingText > 0 && accessibilityInput == 0) null else super.filter(source, start, end, dest, dstart, dend)
        }
        filters = filters.filterNot { it is InputFilter.LengthFilter }.toTypedArray() + userLimit
        setSingleLine(true)
    }
    fun bindTheme(theme: ReverbTheme) {
        // Palette binding leaves Editable, composing spans, selection and input listeners intact.
        applyPalette(theme.palette.pageControls)
        focusPaint.color = theme.palette.pageControls.accent
        invalidate()
    }
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val connection = super.onCreateInputConnection(outAttrs) ?: return null
        // Chromium's UrlBar separates native word selection from the keyboard's URI hints.
        // The host configures a plain-text editor; only IME metadata gets URI variation.
        outAttrs.inputType = (outAttrs.inputType and InputType.TYPE_MASK_VARIATION.inv()) or
            InputType.TYPE_TEXT_VARIATION_URI
        return connection
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!isFocused || !isEnabled || isInTouchMode) return
        // Touch editing keeps the browser pill borderless; keyboard focus still has a cue.
        // The focus cue follows the address silhouette without taking the host's listener.
        // TextView scrolls its canvas for long URLs; keep the outline in viewport coordinates.
        val density = resources.displayMetrics.density
        val halfStroke = density.coerceAtMost(minOf(width, height) / 2f)
        if (halfStroke <= 0f) return
        focusPaint.strokeWidth = 2f * halfStroke
        val radius = (minOf(focusRadiusDp * density, width / 2f, height / 2f) - halfStroke).coerceAtLeast(0f)
        canvas.drawRoundRect(scrollX + halfStroke, scrollY + halfStroke,
            scrollX + width - halfStroke, scrollY + height - halfStroke, radius, radius, focusPaint)
    }
    override fun setText(text: CharSequence?, type: BufferType?) {
        // TextView's constructor can call this override before this subclass is initialized.
        settingText++
        try { super.setText(text, type) } finally { settingText-- }
    }
    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (action != AccessibilityNodeInfo.ACTION_SET_TEXT) return super.performAccessibilityAction(action, arguments)
        // Native ACTION_SET_TEXT uses setText too, but is user input rather than an owner bind.
        accessibilityInput++
        return try { super.performAccessibilityAction(action, arguments) } finally { accessibilityInput-- }
    }
}

/** Paint-only progress binding preserves its operation, authoritative value and motion. */
private class ReverbBrowserChromeProgress(context: Context, theme: ReverbTheme) :
    NativeDeterminateLinearProgress(context, theme.palette.primary,
        theme.palette.pageControls.outline, theme.density.density) {
    fun bindTheme(theme: ReverbTheme) {
        bindSurfacePreset(theme.palette.surfacePreset)
        if (bindAppearance(theme.palette.primary, theme.palette.pageControls.outline, theme.density.density)) requestLayout()
        invalidate()
    }
}
