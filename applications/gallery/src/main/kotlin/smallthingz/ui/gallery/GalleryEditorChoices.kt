package smallthingz.ui.gallery

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import smallthingz.ui.components.ChoiceArrangement
import smallthingz.ui.components.NativeChoiceColor
import smallthingz.ui.components.NativeChoiceLabelWidth
import smallthingz.ui.components.NativeChoiceSemantics
import smallthingz.ui.components.NativeChoiceStyle
import smallthingz.ui.components.NativeModalTextSurface
import smallthingz.ui.components.NativeSegmentedChoice
import smallthingz.ui.components.NativeSurface
import smallthingz.ui.components.NativeSurfaceStyle
import smallthingz.ui.components.NativeTextRole
import smallthingz.ui.controls.ControlPalette
import smallthingz.ui.text.NativeTypographyRole

enum class GalleryEditorChoiceKind { MENU, RETOUCH, FINISH, AI }

/** Shared editor chooser presentation; the application owns tool availability and activation. */
class GalleryEditorChoices(
    context: Context,
    palette: ControlPalette,
    kind: GalleryEditorChoiceKind,
) : NativeSegmentedChoice(
    context, palette, editorChoiceStyle(kind),
    gapDp = if (kind == GalleryEditorChoiceKind.MENU) 8f else 4f,
    maxColumns = 3,
    arrangement = when (kind) {
        GalleryEditorChoiceKind.RETOUCH, GalleryEditorChoiceKind.FINISH -> ChoiceArrangement.Wrap
        else -> ChoiceArrangement.EqualWidth
    },
    verticalGapDp = if (kind == GalleryEditorChoiceKind.MENU) 8f else 4f,
    semantics = if (kind == GalleryEditorChoiceKind.MENU) NativeChoiceSemantics.RADIO
        else NativeChoiceSemantics.BUTTON,
    activateOnFocusNavigation = false,
    fillRowHeight = true,
) {
    // The shared grid reduces the three-column maximum using the actual scaled labels.
    // All groups fill their columns equally so short labels cannot leave ragged rows.
    override val fillWrappedCells: Boolean get() = true

    // The shared grid equalizes the cells within each row at their final measured widths.
    internal val firstRowBottom: Int get() = paddingTop + (getChildAt(0)?.measuredHeight ?: 0)
    internal val tallestChoice: Int get() = (0 until childCount).maxOfOrNull { getChildAt(it).measuredHeight } ?: 0
}

/** A heading and its card stay together for opening measurement, and scroll as ordinary views. */
class GalleryEditorChoiceSection(
    context: Context,
    private val heading: View?,
    private val choices: GalleryEditorChoices,
    fillColor: Int,
) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        heading?.let { addView(it, LayoutParams(-1, -2)) }
        addView(NativeSurface(context, NativeSurfaceStyle(fillColor = fillColor, cornerRadiusDp = 16f)).apply {
            addView(choices, FrameLayout.LayoutParams(-1, -2))
        }, LayoutParams(-1, -2))
    }

    internal val headedFirstRowBottom: Int? get() = heading?.let { it.measuredHeight + choices.firstRowBottom }
    internal val tallestChoice: Int get() = choices.tallestChoice
}

/** Measures a clean opening edge without changing scroll ownership, content or focus. */
class GalleryEditorChoicesScrollView(context: Context, palette: ControlPalette) : ScrollView(context), AutoCloseable {
    init { scrollBarStyle = SCROLLBARS_OUTSIDE_OVERLAY }

    private val indicator = GalleryPlatformScrollIndicator(
        scroll = this,
        palette = { palette },
        paintedSurface = { NativeModalTextSurface.sample(this) },
    )

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val recipeGutter = GalleryDesign.appearance.scrollIndicator.contentGutterPx(resources.displayMetrics.density)
        // API 28 retains the platform theme's scrollbar, which can be wider than the recipe.
        val gutter = if (recipeGutter > 0) maxOf(recipeGutter, verticalScrollbarWidth + 1) else 0
        if (paddingRight != gutter) setPadding(0, 0, gutter, 0)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.AT_MOST) return
        val column = getChildAt(0) as? LinearLayout ?: return
        val cap = measuredHeight
        if (column.measuredHeight <= cap) return

        // Match the unweighted vertical column's measured positions without laying it out early.
        var top = column.paddingTop
        var previousSectionBottom = 0
        for (index in 0 until column.childCount) {
            val child = column.getChildAt(index)
            if (child.visibility == GONE) continue
            val margins = child.layoutParams as LinearLayout.LayoutParams
            top += margins.topMargin
            if (top >= cap) return
            val section = child as? GalleryEditorChoiceSection
            val firstRow = section?.headedFirstRowBottom
            if (firstRow != null && top + firstRow > cap) {
                val tallestChoice = (index until column.childCount).maxOf { remaining ->
                    (column.getChildAt(remaining) as? GalleryEditorChoiceSection)?.tallestChoice ?: 0
                }
                // A short viewport must still be able to show a whole choice after scrolling.
                if (previousSectionBottom > 0 && previousSectionBottom >= tallestChoice) {
                    setMeasuredDimension(measuredWidthAndState, previousSectionBottom)
                }
                return
            }
            top += child.measuredHeight
            if (section != null) previousSectionBottom = top
            top += margins.bottomMargin
        }
    }

    override fun close() = indicator.close()
}

private fun editorChoiceStyle(kind: GalleryEditorChoiceKind): NativeChoiceStyle {
    val grouped = kind != GalleryEditorChoiceKind.MENU
    val label = GalleryDesign.textStyle(NativeTypographyRole.LABEL_MEDIUM)
    return NativeChoiceStyle(
        radiusDp = 12f, minHeightDp = if (grouped) 56f else 64f,
        horizontalPaddingDp = 4f, verticalPaddingDp = if (grouped) 6f else 8f,
        outlined = false, iconSizeDp = 22f, iconGapDp = 4f, iconAbove = true,
        minimumLabelWidth = NativeChoiceLabelWidth.WholeLabel,
        textStyle = label.copy(weight = 400), selectedTextStyle = label.copy(weight = 600),
        disabledContent = NativeChoiceColor(NativeTextRole.MUTED, .38f),
        disabledSelectedContent = NativeChoiceColor(NativeTextRole.ACCENT, .38f),
        disabledSelectedFill = NativeChoiceColor(NativeTextRole.ACCENT, .10f),
    )
}
