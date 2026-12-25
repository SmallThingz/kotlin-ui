package app.smallthingz.bettermail

import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.children
import kotlin.math.ceil
import smallthingz.ui.common.DropdownContent
import smallthingz.ui.common.DropdownField
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.components.NativeInputGate
import smallthingz.ui.components.NativeSegmentedChoice
import smallthingz.ui.components.NativeSegmentedControl
import smallthingz.ui.components.NativeThemeMode
import smallthingz.ui.components.NativeThemeSelector
import androidx.appcompat.app.AppCompatDelegate
import smallthingz.ui.common.DropdownGroup
import smallthingz.ui.components.NativeUiAppearance
import smallthingz.ui.text.font.createFontFamilyResolver
import smallthingz.ui.unit.Density

internal fun MainActivity.themeView(dropdowns: DropdownGroup) = ApplicationThemeView(this, dropdowns)

internal class ApplicationThemeView(
    private val ui: MainActivity,
    private val dropdownOwner: DropdownGroup,
) : FrameLayout(ui), AutoCloseable {
    private val prefs = ui.mailSettings
    private val appearance = NativeUiAppearance.Default
    private fun onSelectionRequest(choice: NativeThemeMode): Boolean {
        prefs.set("theme", when (choice) {
            NativeThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            NativeThemeMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
            NativeThemeMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        })
        bindCommittedMode()
        ui.window.decorView.post { if (!ui.isDestroyed) ui.delegate.localNightMode = prefs.nightMode }
        return true
    }
    private var selector: NativeThemeSelector? = null
    private var boundMode: NativeThemeMode? = null

    private var capsule: NativeSegmentedControl? = null
    private var singleLineWidth = 0
    private var fieldWidth = -1
    private var pendingResize: Runnable? = null
    private var latestWidth = 0
    private var dropdown: DropdownField<NativeThemeMode>? = null
    private var dropdownGroup: NativeGroupLayout? = null

    private var touchTarget: ThemeTouchTarget? = null

    init {
        filterTouchesWhenObscured = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (selector == null) {
            val mode = currentMode()
            boundMode = mode
            selector = appearance.settingsSelectors.createThemeSelectorInInsetSection(
                context = context,
                palette = ui.palette.settingsControls,
                selected = mode,
                textDensity = Density(context),
                fontResolver = createFontFamilyResolver(context),
                inputAllowed = { pendingResize == null && touchTarget?.isShown == true && isEnabled && hasWindowFocus() },
                onSelectionRequest = { requested -> onSelectionRequest(requested) },
            ).also { control ->
                capsule = control.children.filterIsInstance<NativeSegmentedControl>().single()
                control.isEnabled = isEnabled
                control.filterTouchesWhenObscured = true
                val target = ThemeTouchTarget(context, control) {
                    isAttachedToWindow && isEnabled && hasWindowFocus()
                }
                target.isEnabled = isEnabled
                touchTarget = target
                addView(target, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (touchTarget != null) {
            val available = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE
                else (MeasureSpec.getSize(widthMeasureSpec)).coerceAtLeast(0)
            latestWidth = available
            val owner = dropdownOwner
            val useDropdown = requiresDropdown(available)
            val willRetire = dropdown != null && (!useDropdown || fieldWidth != available)
            val willCreate = useDropdown && dropdown == null
            if (pendingResize == null) {
                if ((willRetire || willCreate) && owner.isExpanded) {
                    deferResize(owner, dropdown)
                } else {
                    setPresentation(available)
                }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun requiresDropdown(available: Int): Boolean {
        val segments = capsule ?: return false
        if (singleLineWidth == 0) {
            // Measure the actual icon/label cells. The title can occupy its own line.
            val natural = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            segments.measure(natural, natural)
            singleLineWidth = segments.measuredWidth
            selector?.forceLayout()
            touchTarget?.forceLayout()
        }
        return available < singleLineWidth
    }

    private fun deferResize(owner: DropdownGroup, oldField: DropdownField<NativeThemeMode>?) {
        // A live popup is a sibling in the ancestor content frame. Closing its field,
        // detaching its anchor, or rebinding its group theme here can change that frame's
        // child count during measurement. Leave its focus target intact until traversal ends.
        val transition = Runnable {
            pendingResize = null
            if (isAttachedToWindow && dropdownOwner === owner && dropdown === oldField) {
                setPresentation(latestWidth, retireOldField = oldField != null)
                requestLayout()
            }
        }
        pendingResize = transition
        touchTarget?.cancelInput()
        oldField?.view?.let { trigger ->
            trigger.cancelPendingInputEvents()
            trigger.setOnClickListener(null)
            trigger.isClickable = false
        }
        post(transition)
    }

    private fun setPresentation(available: Int, retireOldField: Boolean = false) {
        val target = touchTarget ?: return
        val owner = dropdownOwner
        val useDropdown = requiresDropdown(available)
        val hadFocus = target.hasFocus() || dropdown?.view?.hasFocus() == true
        val focusReturnedToField = (retireOldField || !useDropdown || fieldWidth != available) && retireDropdown()
        fieldWidth = available
        if (useDropdown && target.visibility == VISIBLE) target.cancelInput()
        target.visibility = if (useDropdown) GONE else VISIBLE
        if (useDropdown && dropdown == null) createDropdown(owner)
        if ((hadFocus || focusReturnedToField) && !hasFocus()) {
            if (useDropdown) dropdown?.view?.requestFocus() else target.requestFocus(View.FOCUS_FORWARD)
        }
    }

    private fun content(mode: NativeThemeMode) = DropdownContent(
        context.getString(smallthingz.ui.R.string.native_theme_title), mode, NativeThemeMode.entries,
    ) { context.getString(it.labelRes) }

    private fun createDropdown(owner: DropdownGroup) {
        val group = appearance.groupSurfaces.settingsGroup.create(context)
        val field = owner.field(context, content(checkNotNull(boundMode)), { rootView }) { mode ->
            if (pendingResize == null && dropdownOwner === owner && dropdownGroup === group &&
                group.isShown && isEnabled && hasWindowFocus()
            ) {
                val current = currentMode()
                if (current == boundMode && mode != current) onSelectionRequest(mode)
            }
        }
        dropdown = field
        dropdownGroup = group
        field.view.isEnabled = isEnabled
        field.view.filterTouchesWhenObscured = true
        group.addRow(field.view, NativeGroupLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        appearance.groupSurfaces.settingsGroup.bind(group, ui.palette)
        addView(group, LayoutParams(-1, -2))
    }

    private fun retireDropdown(): Boolean {
        pendingResize?.let { removeCallbacks(it) }
        pendingResize = null
        val field = dropdown ?: return false
        dropdown = null
        val group = dropdownGroup
        dropdownGroup = null
        val trigger = field.view
        var hadKeyboardFocus = trigger.hasFocus()
        // Closing the modal restores its previous focus before the field disables its trigger.
        // A different previous owner keeps focus when this row changes shape.
        trigger.onFocusChangeListener = OnFocusChangeListener { view, focused ->
            if (view.isEnabled && view.isFocusable) hadKeyboardFocus = focused
        }
        try {
            field.close()
        } finally {
            trigger.onFocusChangeListener = null
            if (group != null) removeView(group)
        }
        return hadKeyboardFocus
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // The screen owner dismisses old popup geometry while retaining the focused trigger.
        bindCommittedMode(force = true)
    }

    override fun onDetachedFromWindow() {
        close()
        super.onDetachedFromWindow()
    }

    override fun close() {
        retireDropdown()
        capsule = null
        singleLineWidth = 0
        fieldWidth = -1
        touchTarget?.close()
        touchTarget = null
        selector = null
        boundMode = null
        removeAllViews()
    }


    private fun currentMode() = when (prefs.nightMode) {
        AppCompatDelegate.MODE_NIGHT_YES -> NativeThemeMode.DARK
        AppCompatDelegate.MODE_NIGHT_NO -> NativeThemeMode.LIGHT
        else -> NativeThemeMode.SYSTEM
    }

    private fun bindCommittedMode(force: Boolean = false) {
        val mode = currentMode()
        if (!force && mode == boundMode) return
        boundMode = mode
        singleLineWidth = 0
        selector?.bind(mode, ui.palette.settingsControls, Density(context), createFontFamilyResolver(context))
        dropdown?.bind(content(mode))
        requestLayout()
    }
}

private class ThemeTouchTarget(
    context: Context,
    private val content: View,
    inputAllowed: () -> Boolean = { true },
) : FrameLayout(context), NativeInputGate, AutoCloseable {
    private var inputAllowed: (() -> Boolean)? = inputAllowed
    private var closed = false
    private var forwardedTouchTarget: NativeSegmentedChoice? = null

    override val acceptsNativeInput: Boolean
        get() = !closed && isEnabled && isAttachedToWindow && isShown && hasWindowFocus() &&
            inputAllowed?.invoke() == true

    init {
        require(content is NativeSegmentedControl || content is NativeThemeSelector)
        require(content.parent == null) { "Segmented content already has an owner" }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        filterTouchesWhenObscured = true
        minimumHeight = minimumTargetHeight()
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL))
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!onFilterTouchEventForSecurity(event) || !acceptsNativeInput) {
            cancelAllGestures(event)
            return false
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            cancelForwardedGesture(event)
            val choices = content.findChoiceHost()
            if (choices != null && acceptsForwardedTouch(choices)) {
                val bounds = choiceBounds(choices)
                val extra = ((48f * resources.displayMetrics.density - bounds.height()) / 2f).coerceAtLeast(0f)
                // NativeSegmentedChoice projects only external DOWN into the visual child.
                // Subsequent motion keeps its real geometry for native cancellation.
                if (event.x >= bounds.left && event.x < bounds.right &&
                    event.y >= bounds.top - extra && event.y < bounds.bottom + extra &&
                    (event.y < bounds.top || event.y >= bounds.bottom)
                ) {
                    if (dispatchToChoices(choices, event)) {
                        forwardedTouchTarget = choices
                        return true
                    }
                }
            }
        } else {
            forwardedTouchTarget?.let { choices ->
                if (!acceptsForwardedTouch(choices)) {
                    cancelForwardedGesture(event)
                    return false
                }
                val handled = dispatchToChoices(choices, event)
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    forwardedTouchTarget = null
                }
                return handled
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun View.findChoiceHost(): NativeSegmentedChoice? {
        if (this is NativeSegmentedChoice) return this
        if (this is ViewGroup) {
            for (index in 0 until childCount) {
                getChildAt(index).findChoiceHost()?.let { return it }
            }
        }
        return null
    }

    private fun acceptsForwardedTouch(choices: NativeSegmentedChoice): Boolean {
        if (!choices.isAttachedToWindow || !choices.isShown || !choices.isEnabled ||
            (content as NativeInputGate).acceptsNativeInput.not()
        ) {
            return false
        }
        var ancestor = choices.parent
        while (ancestor != null && ancestor !== this) ancestor = ancestor.parent
        return ancestor === this
    }

    private fun choiceBounds(choices: NativeSegmentedChoice) = Rect(0, 0, choices.width, choices.height).also {
        offsetDescendantRectToMyCoords(choices, it)
    }

    private fun dispatchToChoices(choices: NativeSegmentedChoice, event: MotionEvent): Boolean {
        val bounds = choiceBounds(choices)
        val local = MotionEvent.obtain(event)
        local.offsetLocation(-bounds.left.toFloat(), -bounds.top.toFloat())
        return try {
            choices.dispatchTouchEvent(local)
        } finally {
            local.recycle()
        }
    }

    private fun cancelForwardedGesture(event: MotionEvent? = null) {
        val choices = forwardedTouchTarget ?: return
        forwardedTouchTarget = null
        val now = SystemClock.uptimeMillis()
        val cancel = event?.let { MotionEvent.obtain(it) }
            ?: MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        cancel.action = MotionEvent.ACTION_CANCEL
        try {
            choices.dispatchTouchEvent(cancel)
        } finally {
            cancel.recycle()
        }
    }

    private fun cancelAllGestures(event: MotionEvent? = null) {
        cancelForwardedGesture(event)
        val now = SystemClock.uptimeMillis()
        val cancel = event?.let { MotionEvent.obtain(it) }
            ?: MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        cancel.action = MotionEvent.ACTION_CANCEL
        try {
            super.dispatchTouchEvent(cancel)
        } finally {
            cancel.recycle()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        minimumHeight = minimumTargetHeight()
    }

    /** Cancels a suspended owner's input without closing controls or changing selection/focus. */
    fun cancelInput() {
        cancelAllGestures()
        content.cancelPendingInputEvents()
        // Native choices are Android CheckBoxes. Pending-event cancellation removes posted
        // callbacks, while clearing pressed also prevents a later unmatched confirm-key UP.
        content.findChoiceHost()?.let { choices ->
            for (index in 0 until choices.childCount) choices.getChildAt(index).isPressed = false
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) cancelInput()
    }

    override fun onDetachedFromWindow() {
        cancelInput()
        super.onDetachedFromWindow()
    }

    override fun close() {
        if (closed) return
        cancelInput()
        closed = true
        inputAllowed = null
        (content as AutoCloseable).close()
        removeAllViews()
    }

    private fun minimumTargetHeight(): Int = ceil(48f * resources.displayMetrics.density).toInt()
}
