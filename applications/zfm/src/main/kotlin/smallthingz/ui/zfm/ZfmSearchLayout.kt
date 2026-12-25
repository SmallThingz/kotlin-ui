package smallthingz.ui.zfm

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import smallthingz.ui.components.NativeSurface
import smallthingz.ui.components.NativeSurfaceStyle
import smallthingz.ui.components.NativeTextField
import kotlin.math.roundToInt

/**
 * Stable width budget for the bottom query row.
 *
 * [preferredEditorWidth] includes the editor's own padding and cursor. [inputWidth] includes
 * the close control and container padding. Primary-action slots sit inside the editor
 * silhouette, with their width reserved in its logical end padding. The host budgets any
 * result status and secondary actions separately; both legacy fit flags stay false.
 * No text, selection, focus or native horizontal scrolling is changed by this calculation.
 */
data class ZfmSearchLayout(
    val preferredEditorWidth: Int,
    val inputWidth: Int,
    val stackActions: Boolean,
    val inlineStatus: Boolean,
    val contentWidth: Int = inputWidth,
) {
    companion object {
        /**
         * All dimensions are nonnegative physical pixels.
         * [availableWidth] excludes the outer chrome's padding, but includes [inputPaddingWidth].
         * [actionsWidth] reserves internal end padding for every supplied primary-action slot,
         * including a hidden Clear. [preferredEditorWidth] includes that action area.
         * [minimumEditorWidth] admits horizontal scrolling of the row in exceptionally narrow
         * windows; [contentWidth] can exceed [inputWidth], which stays within the viewport.
         * Query/hint, editor padding/cursor and status arguments cannot change this budget.
         * The retained single-line editor handles long text by scrolling;
         * neither typing nor asynchronous status updates relocate the controls.
         */
        @Suppress("UNUSED_PARAMETER") // Legacy inline-status opt-in no longer changes placement.
        fun measure(
            availableWidth: Int,
            queryTextWidth: Int,
            hintTextWidth: Int,
            editorPaddingWidth: Int,
            cursorWidth: Int,
            closeWidth: Int,
            actionsWidth: Int,
            inputPaddingWidth: Int = 0,
            minimumEditorWidth: Int = 0,
            statusWidth: Int = 0,
            allowInlineStatus: Boolean = false,
        ): ZfmSearchLayout {
            require(availableWidth >= 0 && queryTextWidth >= 0 && hintTextWidth >= 0 &&
                editorPaddingWidth >= 0 && cursorWidth >= 0 && closeWidth >= 0 &&
                actionsWidth >= 0 && inputPaddingWidth >= 0 && minimumEditorWidth >= 0 &&
                statusWidth >= 0) { "Search layout dimensions must be nonnegative" }

            val fixedWidth = inputPaddingWidth.toLong() + closeWidth
            val contentWidth = maxOf(availableWidth.toLong(), fixedWidth + actionsWidth + minimumEditorWidth)
                .coerceAtMost(Int.MAX_VALUE.toLong())
            val editorWidth = (contentWidth - fixedWidth).coerceAtLeast(0)
            return ZfmSearchLayout(
                preferredEditorWidth = editorWidth.toInt(),
                inputWidth = availableWidth,
                stackActions = false,
                inlineStatus = false,
                contentWidth = contentWidth.toInt(),
            )
        }
    }
}

/**
 * Retained query row: Close and one continuous editor surface with internal primary actions
 * (normally Clear only). Put secondary actions in [ZfmSearchChrome.trailingStatusAction].
 * Hidden primary actions keep their logical end padding so the first typed character does not
 * resize the editor or move the text. Layout never changes its parent, text, selection, focus
 * or scroll offset. The caller owns callbacks and query state.
 */
class ZfmSearchInput(
    context: Context,
    theme: ZfmTheme,
    private val editor: NativeTextField,
    private val close: View?,
    actions: List<View>,
) : LinearLayout(context) {
    private var theme = theme
    internal val focusOrder = listOfNotNull(close, editor) + actions
    internal var chromeManagesTraversal = false
    private val originalForwardIds = focusOrder.associateWith { it.nextFocusForwardId }
    private val actionRow = LinearLayout(context).apply {
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        actions.forEach { addView(it, LayoutParams(0, 0)) }
    }
    // The native editor paints the complete compact field. Existing text-button actions
    // retain their own input, semantics and transparent recipe above its reserved end area.
    private val fieldHost = FrameLayout(context).apply {
        addView(editor, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(actionRow, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
            Gravity.END or Gravity.CENTER_VERTICAL))
    }
    private val contentRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        isBaselineAligned = false
        gravity = Gravity.CENTER_VERTICAL
        close?.let { addView(it, LayoutParams(0, 0)) }
        addView(fieldHost, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
    }
    private val inputScroll = HorizontalScrollView(context).apply {
        isFocusable = false
        addView(contentRow, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }
    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        focusOrder.forEach { if (it.id == NO_ID) it.id = generateViewId() }
        addView(inputScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        bindTheme(theme)
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        if (!chromeManagesTraversal && focused in focusOrder &&
            (direction == FOCUS_FORWARD || direction == FOCUS_BACKWARD)) {
            // Overlapping editor/action hulls have ambiguous geometric order in RTL.
            // Express the logical row through framework links, retaining caller IDs and
            // outward fallbacks. Framework search still owns eligibility and reverse traversal.
            val eligible = focusOrder.filter { it.isShown && it.isEnabled && it.isFocusable }
            for ((index, view) in focusOrder.withIndex()) {
                // Ineligible sources must not compete as inverse (backward) predecessors.
                if (view !in eligible) {
                    view.nextFocusForwardId = NO_ID
                    continue
                }
                val next = focusOrder.drop(index + 1).firstOrNull { it in eligible }
                val original = originalForwardIds.getValue(view)
                val internalTarget = focusOrder.firstOrNull { it.id == original }
                val fallback = if (internalTarget == null || internalTarget in eligible) original else NO_ID
                view.nextFocusForwardId = next?.id ?: fallback
            }
        }
        return super.focusSearch(focused, direction)
    }

    fun bindTheme(theme: ZfmTheme) {
        this.theme = theme
        applyGeometry()
        requestLayout()
    }

    private fun dp(value: Float) = (value * resources.displayMetrics.density).roundToInt()

    private fun applyGeometry() {
        val toolbar = theme.appearance.toolbars
        val inset = dp(toolbar.centeredPaddingDp)
        setPaddingRelative(dp(toolbar.centeredTitleStartDp), inset, inset, inset)
        val target = dp(toolbar.action.minimumTargetDp)
        val field = theme.appearance.compactField.style
        editor.bindAppearance(theme.colors.pageControls, field.copy(
            endPaddingDp = (field.endPaddingDp ?: field.horizontalPaddingDp) +
                toolbar.action.minimumTargetDp * actionRow.childCount,
        ))
        close?.layoutParams?.apply { width = target; height = target }
        for (index in 0 until actionRow.childCount) {
            actionRow.getChildAt(index).layoutParams.apply { width = target; height = target }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyGeometry()
        requestLayout()
    }

    private fun actionWidth(): Int = (0 until actionRow.childCount).sumOf { index ->
        actionRow.getChildAt(index).layoutParams.width.toLong()
    }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val bounded = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED
        val actionsWidth = actionWidth()
        val layout = if (bounded) ZfmSearchLayout.measure(
            availableWidth = MeasureSpec.getSize(widthMeasureSpec),
            queryTextWidth = 0, hintTextWidth = 0, editorPaddingWidth = 0, cursorWidth = 0,
            closeWidth = close?.takeUnless { it.visibility == GONE }?.layoutParams?.width ?: 0,
            actionsWidth = actionsWidth, inputPaddingWidth = paddingLeft + paddingRight,
            minimumEditorWidth = dp(theme.appearance.toolbars.action.minimumTargetDp),
        ) else null
        fieldHost.layoutParams.width = layout?.preferredEditorWidth ?: LayoutParams.WRAP_CONTENT
        (fieldHost.layoutParams as LayoutParams).weight = 0f
        actionRow.visibility = if (actionsWidth == 0) GONE else VISIBLE
        actionRow.layoutParams.width = actionsWidth
        contentRow.layoutParams.width = layout?.let {
            (it.contentWidth - paddingLeft - paddingRight).coerceAtLeast(0)
        } ?: LayoutParams.WRAP_CONTENT
        inputScroll.isHorizontalScrollBarEnabled = layout != null && layout.contentWidth > layout.inputWidth
        val fullWidth = layout?.let { MeasureSpec.makeMeasureSpec(it.inputWidth, MeasureSpec.EXACTLY) }
        super.onMeasure(fullWidth ?: widthMeasureSpec, heightMeasureSpec)
    }
}

/** Fixed width for count, Details and More, or zero for the full-width stacked layout. */
internal fun compactSearchStatusWidth(width: Int, height: Int, target: Int, fontScale: Float): Int {
    val statusWidth = 5 * target
    val minimumQueryWidth = 8 * target // Includes Close and the reserved Clear slot.
    return if (width >= minimumQueryWidth + statusWidth && height in target..(5 * target) && fontScale <= 1.15f)
        statusWidth else 0
}

/**
 * Status and an optional secondary action normally sit above the full-width bottom query row.
 * A short, wide search can put those same retained views beside the editor. The caller owns
 * their visibility, enabled state, accessible labels and callbacks.
 */
class ZfmSearchChrome @JvmOverloads constructor(
    context: Context,
    theme: ZfmTheme,
    private val queryHost: ZfmSearchInput,
    private val statusHost: View,
    private val trailingStatusAction: View? = null,
    private val compactRowInShortWindows: Boolean = false,
) : LinearLayout(context) {
    private var theme = theme
    private val surfaceStyle = NativeSurfaceStyle(Color.TRANSPARENT, cornerRadiusDp = 0f)
    private val querySurface = NativeSurface(context, surfaceStyle).apply {
        addView(queryHost, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private val statusRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        // The weighted host can contain a full toolbar, not just a text baseline.
        // Baseline probing measures weighted children with UNSPECIFIED width,
        // which is invalid for the retained Reverb header. Measure it once with
        // its actual share of the viewport instead.
        isBaselineAligned = false
        gravity = Gravity.CENTER_VERTICAL
        addView(statusHost, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        trailingStatusAction?.let { addView(it, LayoutParams(0, 0)) }
    }
    private var compactSearch = false
    private var status = ""
    private var inline = false
    private val traversal = if (compactRowInShortWindows) ZfmHomeTraversal(this) else null
    private var statusLabel: TextView? = null
    private var detailsAction: View? = null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        addView(statusRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(querySurface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        if (traversal != null) queryHost.chromeManagesTraversal = true
        bindTheme(theme)
    }

    fun bindTheme(theme: ZfmTheme) {
        this.theme = theme
        queryHost.bindTheme(theme)
        theme.bindCard(querySurface, surfaceStyle)
        applyGeometry()
        requestLayout()
    }

    private fun applyGeometry() {
        val toolbar = theme.appearance.toolbars
        val density = resources.displayMetrics.density
        val target = (toolbar.action.minimumTargetDp * density).roundToInt()
        trailingStatusAction?.layoutParams?.apply { width = target; height = target }
        // Align Options with Clear without insetting an ordinary navigation/status host.
        val inset = if (compactSearch && trailingStatusAction != null && trailingStatusAction.visibility != GONE)
            (toolbar.centeredPaddingDp * density).roundToInt() else 0
        statusRow.setPaddingRelative(0, 0, inset, 0)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyGeometry()
        requestLayout()
    }

    @JvmOverloads
    fun bind(compactSearch: Boolean, status: String, statusLabel: TextView?, detailsAction: View? = null) {
        this.statusLabel = statusLabel
        this.detailsAction = detailsAction
        refreshTraversal()
        val statusChanged = this.status != status
        if (this.compactSearch == compactSearch && !statusChanged) return
        this.compactSearch = compactSearch
        this.status = status
        applyGeometry()
        if (statusChanged) statusLabel?.requestLayout()
        requestLayout()
    }

    private fun refreshTraversal() {
        val order = traversal ?: return
        if (isAttachedToWindow && queryHost.visibility == VISIBLE) {
            order.bind(queryHost.focusOrder + listOfNotNull(statusLabel, detailsAction, trailingStatusAction))
        } else {
            order.clear()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshTraversal()
    }

    override fun onDetachedFromWindow() {
        traversal?.clear()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        applyGeometry() // Visibility can change while the status string stays the same.
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val contentWidth = width - paddingLeft - paddingRight
        val statusWidth = if (compactRowInShortWindows && compactSearch &&
            MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY &&
            MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val target = (theme.appearance.toolbars.action.minimumTargetDp * resources.displayMetrics.density).roundToInt()
            compactSearchStatusWidth(contentWidth, MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom,
                target, resources.configuration.fontScale)
        } else 0
        inline = statusWidth > 0
        if (!inline) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }

        val heightLimit = getChildMeasureSpec(heightMeasureSpec, paddingTop + paddingBottom, LayoutParams.WRAP_CONTENT)
        querySurface.measure(MeasureSpec.makeMeasureSpec(contentWidth - statusWidth, MeasureSpec.EXACTLY), heightLimit)
        statusRow.measure(MeasureSpec.makeMeasureSpec(statusWidth, MeasureSpec.EXACTLY), heightLimit)
        val rowHeight = maxOf(querySurface.measuredHeight, statusRow.measuredHeight)
        setMeasuredDimension(width, resolveSize(rowHeight + paddingTop + paddingBottom, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (!inline) {
            super.onLayout(changed, l, t, r, b)
            return
        }

        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val queryLeft = paddingLeft + if (rtl) statusRow.measuredWidth else 0
        val statusLeft = paddingLeft + if (rtl) 0 else querySurface.measuredWidth
        val bottom = height - paddingBottom
        // A wrapping status can grow up without moving the retained editor from the usable edge.
        querySurface.layout(queryLeft, bottom - querySurface.measuredHeight,
            queryLeft + querySurface.measuredWidth, bottom)
        val statusTop = paddingTop + (bottom - paddingTop - statusRow.measuredHeight) / 2
        statusRow.layout(statusLeft, statusTop, statusLeft + statusRow.measuredWidth, statusTop + statusRow.measuredHeight)
    }
}
