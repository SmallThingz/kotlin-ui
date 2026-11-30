package smallthingz.ui.zfm

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import smallthingz.ui.components.NativeDividerLayout
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.text.view.ParagraphView
import kotlin.math.roundToInt

/** Encloses one named destination scope and its optional, single maintenance action. */
class ZfmHomeSection(
    context: Context,
    theme: ZfmTheme,
    title: String,
    val body: View,
    val action: View? = null,
) : LinearLayout(context) {
    private val headingGap = (theme.appearance.settingsSelectors.retentionSection.stackedGapDp *
        theme.density.density).roundToInt()
    private val headingInset = (theme.appearance.settingsSelectors.retentionSection.sideInsetDp *
        theme.density.density).roundToInt()
    val heading = ParagraphView(context, theme.appearance.settingsSelectors.sectionTitle,
        theme.density, theme.fontResolver, theme.ink).apply {
        setText(title)
        isAccessibilityHeading = true
        setPaddingRelative(headingInset, headingGap, headingInset, headingGap)
    }
    private val enclosure = theme.groupSurfaces.settingsChoices.let { recipe ->
        recipe.create(context).apply { recipe.bindImmediately(this, theme.colors) }
    }
    private var bottomFirst = false

    init {
        orientation = VERTICAL
        addView(enclosure, LayoutParams(-1, -2))
        enclosure.addRow(heading)
        enclosure.addRow(body)
        action?.let { enclosure.addRow(it) }
    }

    /** Encounter the scope at the starting edge; maintenance stays beyond its destinations. */
    fun bindDirection(bottomUp: Boolean) {
        if (bottomFirst == bottomUp) return
        bottomFirst = bottomUp
        val ordered = if (bottomUp) listOfNotNull(action, body, heading)
            else listOfNotNull(heading, body, action)
        ordered.forEach(enclosure::removeRow)
        ordered.forEach { enclosure.addRow(it) }
    }

    companion object {
        /** Unframed destination rows: the enclosing section owns their fill and outline. */
        fun rows(context: Context, theme: ZfmTheme, rows: List<View>): NativeDividerLayout =
            NativeDividerLayout(context).apply {
                orientation = VERTICAL
                setDividerColor(theme.groupSurfaces.settingsChoices.borderColor(theme.colors))
                rows.forEachIndexed { index, row ->
                    addView(row, NativeGroupLayout.LayoutParams(-1, -2).apply {
                        dividerTop = index > 0
                    })
                }
            }

        /** Neutral section maintenance keeps the common minimum touch target and wrapping label. */
        fun action(context: Context, theme: ZfmTheme, label: String, onClick: () -> Unit) =
            theme.buttons.neutralText.let { recipe ->
                theme.button(context, label, recipe = recipe.copy(surface = recipe.surface.copy(
                    minimumHeightDp = maxOf(recipe.surface.minimumHeightDp, recipe.minimumTouchTargetDp),
                    alignContentStart = true)), foreground = theme.ink, onClick = onClick)
            }
    }
}
