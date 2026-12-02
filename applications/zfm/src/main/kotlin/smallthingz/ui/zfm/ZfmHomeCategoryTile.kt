package smallthingz.ui.zfm

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.Gravity
import smallthingz.ui.components.NativeChip
import smallthingz.ui.components.NativeChoiceSemantics
import smallthingz.ui.components.applicationGrid

/** A category action: one shared native Button, one glyph and a naturally measured label. */
object ZfmHomeCategoryTile {
    fun create(
        context: Context,
        theme: ZfmTheme,
        label: String,
        icon: Drawable?,
        onClick: () -> Unit,
    ): NativeChip {
        val recipe = theme.appearance.applicationGrid
        return NativeChip(context, theme.palette, recipe.choiceStyle.copy(
            minHeightDp = theme.buttons.text.minimumTouchTargetDp.toFloat(),
            iconAbove = true,
            iconSizeDp = recipe.iconSizeDp,
            iconGapDp = recipe.iconLabelGapDp,
            selectedFill = false,
        ), NativeChoiceSemantics.BUTTON).apply {
            setSingleLine(false)
            minLines = 1
            maxLines = recipe.labelMaxLines
            ellipsize = null
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            bindButton(label, selected = false)
            setIcons(icon)
            setOnClickListener { onClick() }
        }
    }
}
