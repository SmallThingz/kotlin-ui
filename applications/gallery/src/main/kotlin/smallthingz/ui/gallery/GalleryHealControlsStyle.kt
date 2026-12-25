package smallthingz.ui.gallery

import android.content.Context
import android.graphics.Path
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import smallthingz.ui.components.CachedPathIconDrawable
import smallthingz.ui.components.NativePathIconMask
import smallthingz.ui.components.NativeButtonPalette
import smallthingz.ui.components.NativeChoiceStyle
import smallthingz.ui.components.NativeChoiceColor
import smallthingz.ui.components.NativeDefaultColorScheme
import smallthingz.ui.components.NativeSegmentedChoice
import smallthingz.ui.components.NativeSurface
import smallthingz.ui.components.NativeSurfaceStyle
import smallthingz.ui.components.NativeMaterialButtonStyle
import smallthingz.ui.components.NativeColorScheme
import smallthingz.ui.components.NativeTextRole
import smallthingz.ui.components.NativeUiAppearance
import smallthingz.ui.controls.ControlPalette
import smallthingz.ui.controls.ControlStyle
import smallthingz.ui.text.NativeTypographyRole
import kotlin.math.roundToInt

/** Gallery-owned Heal appearance; selection metrics and action targets stay native. */
object GalleryHealControlsStyle {
    /** Fixed clearance outside scrolling content, including a panel ending at the window edge.
     * The historical category-bar name also covers the single-bar editor without a category dock.
     * Apply after attaching the Heal viewport to its vertical controls parent. Natural
     * parent measurement budgets this margin; never inset/clip the button or auto-scroll.
     * This owns the viewport's bottom margin for that panel's lifetime; repeated binding
     * replaces the resolved gap instead of accumulating it.
     */
    fun separateFromCategoryBar(viewport: View) {
        val params = viewport.layoutParams as ViewGroup.MarginLayoutParams
        val gap = (GalleryDesign.appearance.modals.sheet.actionsGapDp *
            viewport.resources.displayMetrics.density).roundToInt().coerceAtLeast(0)
        if (params.bottomMargin == gap) return
        params.bottomMargin = gap
        viewport.layoutParams = params
    }

    val preparationChoice = NativeChoiceStyle(radiusDp = 12f, minHeightDp = 48f,
        horizontalPaddingDp = 8f, verticalPaddingDp = 8f, outlined = false,
        textStyle = GalleryDesign.textStyle(NativeTypographyRole.LABEL_LARGE),
        selectedTextStyle = GalleryDesign.textStyle(NativeTypographyRole.LABEL_LARGE).copy(weight = 600),
        selectedFill = false, selectedOutlined = true, unselectedOutlined = false,
        normalTextRole = NativeTextRole.MUTED, selectedTextRole = NativeTextRole.CONTENT)

    /** Paired choices use the common selector's filled selection, distinct from disabled ink. */
    val preparationPairChoice = preparationChoice.copy(
        radiusDp = GalleryDesign.settingsSelectorStyle.segmented.choiceStyle.radiusDp,
        selectedFill = true, selectedOutlined = false,
        normalTextRole = NativeTextRole.CONTENT, selectedTextRole = NativeTextRole.ON_ACCENT,
        focusedSelectedOutline = NativeChoiceColor(NativeTextRole.ON_ACCENT),
    )

    fun preparationPairPalette(palette: ControlPalette): ControlPalette = palette.copy(selection = palette.accent)

    /** Group retained native choices without replacing their focus, input guards or listeners. */
    fun preparationGroup(context: Context, palette: ControlPalette, choices: NativeSegmentedChoice): NativeSurface {
        require(choices.parent == null) { "Preparation choices already have a parent" }
        val recipe = GalleryDesign.settingsSelectorStyle.segmented
        val inset = (recipe.insetDp * context.resources.displayMetrics.density).roundToInt()
        val grain = palette.surfacePreset?.foregroundGrain ?: 0f
        return NativeSurface(context, NativeSurfaceStyle(
            fillColor = palette.surface, cornerRadiusDp = recipe.surfaceRadiusDp,
            outlineColor = palette.outline,
            outlineWidthDp = palette.surfacePreset?.borderWidthDp ?: NativeDefaultColorScheme.THIN_OUTLINE_WIDTH_DP,
            noise = grain > 0f,
        )).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setNoiseIntensity(grain)
            setPaddingRelative(inset, inset, inset, inset)
            addView(choices, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    /** Retain the native checked toggle and 48dp target with a centered common eye glyph. */
    val maskIconChoice = preparationChoice.copy(horizontalPaddingDp = 12f,
        verticalPaddingDp = 8f, iconSizeDp = 24f, iconGapDp = 0f, iconAbove = true)

    val comparisonChoice = preparationChoice.copy(outlined = true, unselectedOutlined = true, selectedFill = true,
        normalTextRole = NativeTextRole.CONTENT, selectedTextRole = null)

    /** Icon-only selection commands keep a complete accessible name and 48dp target. */
    val selectionIconAction = NativeMaterialButtonStyle(horizontalPaddingDp = 0,
        verticalPaddingDp = 0, minimumWidthDp = 48, minimumHeightDp = 48,
        iconSizeDp = 24, showLabel = false)

    // Gallery's position target uses the common cached 24px path renderer, not an app-local view.
    // Symmetric in RTL; each button owns its drawable while the immutable mask is shared.
    private val spotPositionMask by lazy {
        NativePathIconMask(Path().apply {
            addCircle(12f, 12f, 6f, Path.Direction.CW)
            addCircle(12f, 12f, 1f, Path.Direction.CW)
            moveTo(12f, 2f); lineTo(12f, 7f)
            moveTo(12f, 17f); lineTo(12f, 22f)
            moveTo(2f, 12f); lineTo(7f, 12f)
            moveTo(17f, 12f); lineTo(22f, 12f)
        }, strokeWidth = 2f)
    }

    fun spotPositionIcon(density: Float, tint: Int) =
        CachedPathIconDrawable({ spotPositionMask }, density, tint)

    // A stroke with a minus distinguishes selection removal from document-history Undo.
    private val undoSelectionMask by lazy {
        NativePathIconMask(Path().apply {
            moveTo(4f, 18f)
            cubicTo(4f, 10f, 11f, 8f, 11f, 14f)
            cubicTo(11f, 20f, 17f, 21f, 20f, 14f)
            moveTo(15f, 5f); lineTo(21f, 5f)
        }, strokeWidth = 2f)
    }

    fun undoSelectionIcon(density: Float, tint: Int) =
        CachedPathIconDrawable({ undoSelectionMask }, density, tint)

    /** Selection commands share the native text-button disabled state without replacing the view. */
    fun paintSelectionAction(button: Button, palette: ControlPalette) {
        val colors = NativeButtonPalette(accent = palette.accent, onAccent = palette.onAccent,
            content = palette.content, muted = palette.muted, quietSurface = palette.raised,
            tonalSurface = palette.selection, onTonal = palette.content, errorSurface = palette.raised,
            onError = palette.content, surfacePreset = palette.surfacePreset)
        ControlStyle(button.context, palette).applyButton(button, GalleryDesign.appearance.buttons.text, colors)
    }

    /** Keep the existing Button, target, text layout and input-owner callbacks. */
    fun emphasizePreview(button: Button, palette: ControlPalette) {
        val colors = NativeButtonPalette(accent = palette.accent, onAccent = palette.onAccent,
            content = palette.content, muted = palette.muted, quietSurface = palette.raised,
            tonalSurface = palette.selection, onTonal = palette.content, errorSurface = palette.raised,
            onError = palette.content, surfacePreset = palette.surfacePreset)
        ControlStyle(button.context, palette).applyButton(button, GalleryDesign.appearance.buttons.filled, colors)
    }

    /** Use the window's appearance and all of its semantic button colors when available. */
    fun emphasizePreview(
        button: Button,
        colors: NativeColorScheme,
        appearance: NativeUiAppearance = GalleryDesign.appearance,
    ) {
        ControlStyle(button.context, colors.pageControls).applyButton(button, appearance.buttons.filled, colors.buttonPalette)
    }
}

/** Reserves equal halves for complete labels, grouping short actions at logical end.
 * The original half-row measurement remains the height and wrapped-label fallback.
 * Invisible Apply still participates; the caller retains buttons, focus and input guards.
 */
class GalleryHealDecisionRow(context: Context, private val cancelAction: Button,
    private val applyAction: Button) : LinearLayout(context) {
    private val halfGap = (4f * resources.displayMetrics.density).roundToInt()
    private val minimumTarget = (48f * resources.displayMetrics.density).roundToInt()
    private val applySlot = FrameLayout(context)
    private var compact = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        for (button in listOf(cancelAction, applyAction)) {
            button.minWidth = maxOf(button.minWidth, minimumTarget)
            button.minimumWidth = maxOf(button.minimumWidth, minimumTarget)
            button.minHeight = maxOf(button.minHeight, minimumTarget)
            button.minimumHeight = maxOf(button.minimumHeight, minimumTarget)
            button.setSingleLine(false)
            button.maxLines = Int.MAX_VALUE
            button.ellipsize = null
        }
        addView(cancelAction, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = halfGap
        })
        applySlot.apply {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(applyAction, FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
        }
        addView(applySlot, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = halfGap
        })
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        compact = false
        // Measure the original equal halves first. Their height remains authoritative,
        // including wrapped labels, so grouping never changes the photo allocation.
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (cancelAction.visibility == GONE || applyAction.visibility == GONE ||
            MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) return
        val reservedWidth = cancelAction.measuredWidth
        val reservedHeight = cancelAction.measuredHeight
        if (cancelAction.layout?.lineCount != 1 || applyAction.layout?.lineCount != 1) return
        cancelAction.measure(MeasureSpec.makeMeasureSpec(reservedWidth, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(reservedHeight, MeasureSpec.EXACTLY))
        compact = cancelAction.layout?.lineCount == 1 &&
            cancelAction.measuredWidth >= minimumTarget && cancelAction.measuredHeight >= minimumTarget &&
            applyAction.measuredWidth >= minimumTarget && applyAction.measuredHeight >= minimumTarget &&
            cancelAction.measuredWidth <= reservedWidth &&
            applyAction.measuredWidth <= applySlot.measuredWidth
        if (!compact) cancelAction.measure(
            MeasureSpec.makeMeasureSpec(reservedWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(reservedHeight, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (!compact) {
            super.onLayout(changed, left, top, right, bottom)
            return
        }
        // Keep Apply's full reserved slot at the same edge. Cancel is a direct child,
        // so its compact target is never translated outside a clipping half-slot.
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val slotLeft = if (rtl) paddingLeft else width - paddingRight - applySlot.measuredWidth
        val slotTop = paddingTop + (height - paddingTop - paddingBottom - applySlot.measuredHeight) / 2
        applySlot.layout(slotLeft, slotTop, slotLeft + applySlot.measuredWidth,
            slotTop + applySlot.measuredHeight)
        val cancelLeft = if (rtl) slotLeft + applyAction.right + 2 * halfGap
            else slotLeft + applyAction.left - 2 * halfGap - cancelAction.measuredWidth
        val cancelTop = paddingTop + (height - paddingTop - paddingBottom - cancelAction.measuredHeight) / 2
        cancelAction.layout(cancelLeft, cancelTop, cancelLeft + cancelAction.measuredWidth,
            cancelTop + cancelAction.measuredHeight)
    }

    /** Apply is aligned END inside its padding-free slot. Include the actual gap to Cancel. */
    internal fun measuredComparisonBoundary(): Int? {
        if (!compact || cancelAction.visibility != VISIBLE || applyAction.visibility != VISIBLE) return null
        val occupied = applyAction.measuredWidth + 2 * halfGap + cancelAction.measuredWidth
        return if (layoutDirection == LAYOUT_DIRECTION_RTL) paddingLeft + occupied
            else measuredWidth - paddingRight - occupied
    }

    /** Logical start of the actual compact targets, never their larger reserved slots. */
    internal fun comparisonBoundary(): Int? {
        if (!compact || cancelAction.visibility != VISIBLE || applyAction.visibility != VISIBLE) return null
        return if (layoutDirection == LAYOUT_DIRECTION_RTL) cancelAction.right else cancelAction.left
    }
}

/** Comparison precedes the decision row; both retained rows keep their exact width/height rules. */
class GalleryHealDecisionGroup(context: Context, private val comparisonRow: View,
    private val decisionRow: View) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        // No extra padding, margins or minimum: natural measurement of the old rows stays
        // unchanged in Selecting, Working and Preview, including wrapped/large-text labels.
        addView(comparisonRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(decisionRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    /** In a bottom dock the canvas reservation is external to the decision rows. */
    var wrapToContent: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }
    /** Reserve the narrower ready slot while a comparison can move beside the decisions.
     * A permanently stacked comparison uses the complete width of its own row. */
    var reserveInlineComparisonWidth: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    private var fittedComparison: android.graphics.Rect? = null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        fittedComparison = null
        val adaptive = comparisonRow as? GalleryHealComparisonRow
        adaptive?.decisionSlotWidth = comparisonRow.measuredWidth
        val fitDock = wrapToContent && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY
        if (!fitDock && (adaptive == null || !reserveInlineComparisonWidth)) return
        val decisions = decisionRow as? GalleryHealDecisionRow ?: return
        val boundary = decisions.measuredComparisonBoundary() ?: return
        val rowTop = paddingTop
        val desiredHeight = rowTop + decisions.measuredHeight + paddingBottom
        val bounds = comparisonBounds(measuredWidth, desiredHeight, paddingLeft + boundary,
            rowTop, decisions.measuredHeight) ?: return
        // Pending and ready share this decision budget even before the panel bottom-anchors
        // the row. Enabling Apply or placing the row at pre-draw must not swap a focused control.
        adaptive?.decisionSlotWidth = bounds.width()
        if (!fitDock) return
        fittedComparison = bounds
        setMeasuredDimension(measuredWidthAndState,
            resolveSizeAndState(desiredHeight, heightMeasureSpec, measuredState shl MEASURED_HEIGHT_STATE_SHIFT))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val bounds = fittedComparison
        if (bounds != null) {
            decisionRow.offsetTopAndBottom(paddingTop - decisionRow.top)
            comparisonRow.layout(bounds.left, bounds.top, bounds.right, bounds.bottom)
        } else {
            // Only extendDecisionTo gives this group extra laid-out height.
            val extra = (height - measuredHeight).coerceAtLeast(0)
            if (extra > 0) decisionRow.offsetTopAndBottom(extra)
        }
        (comparisonRow as? GalleryHealComparisonRow)?.finishPlacement()
    }

    private fun reservedRowGap(reservedBottom: Int): Int {
        val spare = reservedBottom - bottom
        if (spare <= 0 || childCount != 2 || getChildAt(0) !== comparisonRow || getChildAt(1) !== decisionRow ||
            comparisonRow.visibility != VISIBLE || decisionRow.visibility != VISIBLE) return 0
        val gap = (GalleryDesign.appearance.modals.sheet.actionsGapDp *
            resources.displayMetrics.density).roundToInt().coerceAtLeast(0)
        val extra = (gap - (decisionRow.top - comparisonRow.bottom)).coerceAtLeast(0)
        return if (extra <= spare) extra else 0
    }

    /** Planned top includes only a complete action gap that fits existing reserved slack. */
    internal fun reservedTop(reservedBottom: Int, minimumTop: Int = top): Int {
        val anchored = top + (reservedBottom - bottom).coerceAtLeast(0)
        val expanded = anchored - reservedRowGap(reservedBottom)
        return if (expanded >= minimumTop) expanded else anchored
    }

    /** Keep the decision's old bottom anchor, spending spare space above it on row clearance.
     * Actual group bounds include both rows; measured panel/photo allocation stays unchanged.
     */
    internal fun extendDecisionTo(reservedBottom: Int, minimumTop: Int = top) {
        val spare = reservedBottom - bottom
        if (spare > 0) {
            layout(left, reservedTop(reservedBottom, minimumTop), right, reservedBottom)
            placeComparisonBesideDecisions()
        }
    }

    /** Ready-only placement inside the unchanged, measured two-row envelope.
     * Keep the retained row/choice and its input/accessibility owners. Natural parent layout
     * restores the original frames before every new placement; no reparenting or translation.
     */
    private fun placeComparisonBesideDecisions() {
        val decisions = decisionRow as? GalleryHealDecisionRow ?: return
        val boundary = decisions.comparisonBoundary() ?: return
        val bounds = comparisonBounds(width, height, decisions.left + boundary, decisions.top, decisions.height) ?: return
        comparisonRow.layout(bounds.left, bounds.top, bounds.right, bounds.bottom)
        (comparisonRow as? GalleryHealComparisonRow)?.finishPlacement()
    }

    private fun comparisonBounds(groupWidth: Int, groupHeight: Int, boundary: Int,
        decisionTop: Int, decisionHeight: Int): android.graphics.Rect? {
        val adaptive = comparisonRow as? GalleryHealComparisonRow
        val comparison = adaptive?.compactRow ?: (comparisonRow as? GalleryActionRow) ?: return null
        val decisions = decisionRow
        if (comparisonRow.visibility != VISIBLE || decisions.visibility != VISIBLE ||
            comparison.childCount != 1 || comparison.layoutDirection != decisions.layoutDirection ||
            decisions.layoutDirection != layoutDirection) return null
        val choice = comparison.getChildAt(0) as? TextView ?: return null
        val label = choice.layout ?: return null
        val target = (48f * resources.displayMetrics.density).roundToInt()
        if (choice.visibility != VISIBLE || choice.measuredWidth < target || choice.measuredHeight < target ||
            label.lineCount != 1 || label.getEllipsisCount(0) != 0 ||
            label.getLineEnd(0) != label.text.length ||
            label.getLineWidth(0) > choice.measuredWidth - choice.compoundPaddingLeft - choice.compoundPaddingRight) return null
        val childParams = choice.layoutParams as? ViewGroup.MarginLayoutParams ?: return null
        childParams.resolveLayoutDirection(comparison.layoutDirection)
        val compactWidth = comparison.paddingLeft + childParams.leftMargin + choice.measuredWidth +
            childParams.rightMargin + comparison.paddingRight
        val rowHeight = comparisonRow.measuredHeight
        if (compactWidth < comparison.minimumWidth || compactWidth > comparison.measuredWidth ||
            rowHeight > decisionHeight) return null
        val gap = (comparison.gapDp * resources.displayMetrics.density).roundToInt().coerceAtLeast(0)
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val params = comparisonRow.layoutParams as ViewGroup.MarginLayoutParams
        params.resolveLayoutDirection(layoutDirection)
        val available = (if (rtl) groupWidth - paddingRight - params.rightMargin - boundary
            else boundary - paddingLeft - params.leftMargin) - gap
        val legacyWidth = compactWidth + (adaptive?.let { it.paddingLeft + it.paddingRight } ?: 0)
        if (legacyWidth > available) return null
        val rowWidth = adaptive?.pairWidth?.takeIf { it in 1..available } ?: legacyWidth
        val rowLeft = if (rtl) boundary + gap else boundary - gap - rowWidth
        val rowTop = decisionTop + (decisionHeight - rowHeight) / 2
        if (rowLeft < paddingLeft + params.leftMargin ||
            rowLeft + rowWidth > groupWidth - paddingRight - params.rightMargin ||
            rowTop < paddingTop + params.topMargin ||
            rowTop + rowHeight > groupHeight - paddingBottom - params.bottomMargin) return null
        return android.graphics.Rect(rowLeft, rowTop, rowLeft + rowWidth, rowTop + rowHeight)
    }
}
