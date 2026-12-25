package smallthingz.ui.gallery

import android.content.Context
import android.text.Layout
import android.view.ViewGroup
import android.widget.TextView
import smallthingz.ui.components.NativeChip
import smallthingz.ui.components.NativeInputGate
import smallthingz.ui.components.NativeSegmentedChoice
import smallthingz.ui.components.componentTypography
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Two retained presentations of one comparison. The compact action owns the natural row height. */
class GalleryHealComparisonRow(
    context: Context,
    private val choices: NativeSegmentedChoice,
    private val compact: NativeChip,
) : ViewGroup(context) {
    private var choicesVisible = false
    val showingChoices: Boolean get() = choicesVisible
    var onModeChanged: (() -> Unit)? = null

    private inner class Slot(context: Context, private val paired: Boolean) :
        GalleryActionRow(context, gapDp = 8f, verticalGapDp = 4f, alignEnd = true), NativeInputGate {
        override val acceptsNativeInput: Boolean get() = paired == showingChoices && isShown
    }

    internal val compactRow: GalleryActionRow = Slot(context, false).apply { addView(compact) }
    private val pairRow = Slot(context, true).apply {
        visibility = INVISIBLE
        addView(choices, MarginLayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    // When neither option is checked yet, measure its eventual selected typography without
    // checking a live radio or firing an owner callback.
    private val selectedProbe by lazy(LazyThreadSafetyMode.NONE) { TextView(context) }
    internal var decisionSlotWidth = Int.MAX_VALUE
    internal var pairWidth = 0
        private set

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        compactRow.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        pairRow.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(compactRow)
        addView(pairRow)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val sides = paddingLeft + paddingRight
        val innerWidth = getChildMeasureSpec(widthMeasureSpec, sides, LayoutParams.MATCH_PARENT)
        compactRow.measure(innerWidth, MeasureSpec.UNSPECIFIED)
        setMeasuredDimension(resolveSizeAndState(compactRow.measuredWidth + sides, widthMeasureSpec, 0),
            resolveSizeAndState(compactRow.measuredHeight + paddingTop + paddingBottom, heightMeasureSpec, 0))
        pairWidth = measuredPairWidth((measuredWidth - sides).coerceAtLeast(0),
            minOf(compactRow.measuredHeight, measuredHeight - paddingTop - paddingBottom))
        if (pairWidth > 0) pairWidth += sides
    }

    private fun measuredPairWidth(available: Int, slotHeight: Int): Int {
        if (choices.visibility != VISIBLE || choices.childCount != 2) return 0
        val first = choices.getChildAt(0) as? NativeChip ?: return 0
        val second = choices.getChildAt(1) as? NativeChip ?: return 0
        val target = (48f * resources.displayMetrics.density).roundToInt()
        val overhead = choices.paddingLeft + choices.paddingRight +
            (choices.gapDp * resources.displayMetrics.density).roundToInt()
        if (slotHeight < target || available - overhead < 2 * target) return 0

        val normal = if (first.isChecked) second.paint else first.paint
        val selected = when {
            first.isChecked -> first.paint
            second.isChecked -> second.paint
            choices.choiceStyle.selectedTextStyle == choices.choiceStyle.textStyle -> normal
            else -> choices.choiceStyle.selectedTextStyle?.let {
                selectedProbe.componentTypography(it)
                selectedProbe.paint
            } ?: normal
        }
        fun requiredWidth(chip: NativeChip): Int {
            val label = chip.transformationMethod?.getTransformation(chip.text, chip) ?: chip.text
            val width = maxOf(Layout.getDesiredWidth(label, normal), Layout.getDesiredWidth(label, selected))
            return maxOf(target, chip.minimumWidth, ceil(width).toInt() +
                chip.compoundPaddingLeft + chip.compoundPaddingRight)
        }
        val firstWidth = requiredWidth(first)
        val secondWidth = requiredWidth(second)
        // The selector assigns the odd pixel to the first logical cell, including in RTL.
        val cells = maxOf(firstWidth * 2L - 1, secondWidth * 2L)
        if (cells > available - overhead) return 0
        val width = cells.toInt() + overhead
        pairRow.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
        fun fits(chip: NativeChip, required: Int): Boolean {
            val label = chip.layout ?: return false
            return chip.visibility == VISIBLE && chip.text.isNotEmpty() && chip.measuredWidth >= required &&
                chip.measuredHeight >= target && label.lineCount == 1 && label.getEllipsisCount(0) == 0 &&
                label.getLineEnd(0) == label.text.length &&
                label.getLineWidth(0) <= chip.measuredWidth - chip.compoundPaddingLeft - chip.compoundPaddingRight &&
                label.height <= chip.measuredHeight - chip.compoundPaddingTop - chip.compoundPaddingBottom
        }
        // A NativeSegmentedChoice configured to wrap may have placed the cells in two rows.
        val singleRowHeight = choices.paddingTop + choices.paddingBottom +
            maxOf(first.measuredHeight, second.measuredHeight)
        return if (choices.measuredHeight == singleRowHeight && pairRow.measuredHeight <= slotHeight &&
            fits(first, firstWidth) && fits(second, secondWidth)) width else 0
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val innerHeight = height - paddingTop - paddingBottom
        val y = paddingTop + (innerHeight - compactRow.measuredHeight) / 2
        compactRow.layout(paddingLeft, y, width - paddingRight, y + compactRow.measuredHeight)
        if (pairWidth > 0) {
            val w = pairRow.measuredWidth
            val x = if (layoutDirection == LAYOUT_DIRECTION_RTL) paddingLeft else width - paddingRight - w
            val pairY = paddingTop + (innerHeight - pairRow.measuredHeight) / 2
            pairRow.layout(x, pairY, x + w, pairY + pairRow.measuredHeight)
        }
        if (parent !is GalleryHealDecisionGroup) finishPlacement()
    }

    internal fun finishPlacement() {
        if (visibility != VISIBLE) return
        val paired = pairWidth in 1..minOf(width, decisionSlotWidth) &&
            pairRow.measuredHeight <= height - paddingTop - paddingBottom
        if (paired == showingChoices) return
        val outgoing = if (paired) compactRow else pairRow
        val incoming = if (paired) pairRow else compactRow
        val moveFocus = outgoing.hasFocus() && isShown && hasWindowFocus()
        choicesVisible = paired
        outgoing.cancelPendingInputEvents()
        if (paired) compact.isPressed = false else {
            for (i in 0 until choices.childCount) choices.getChildAt(i).isPressed = false
        }
        incoming.visibility = VISIBLE
        if (moveFocus && outgoing.hasFocus()) {
            val target = if (paired) {
                choices.selectedId?.let(choices::choiceView) ?: choices.getChildAt(0)
            } else compact
            if (target?.isEnabled == true) target.requestFocus()
        }
        outgoing.visibility = INVISIBLE
        onModeChanged?.invoke()
    }
}
