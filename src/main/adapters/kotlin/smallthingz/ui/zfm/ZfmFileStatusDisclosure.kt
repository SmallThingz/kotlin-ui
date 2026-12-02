package smallthingz.ui.zfm

import android.content.Context

/** A standalone diagnostic action with its full shared keyboard/accessibility target. */
object ZfmFileStatusDisclosure {
    fun create(context: Context, theme: ZfmTheme, onClick: () -> Unit) =
        theme.buttons.text.let { recipe ->
            theme.button(context, "Details", recipe = recipe.copy(surface = recipe.surface.copy(
                minimumWidthDp = maxOf(recipe.surface.minimumWidthDp, recipe.minimumTouchTargetDp),
                minimumHeightDp = maxOf(recipe.surface.minimumHeightDp, recipe.minimumTouchTargetDp),
            )), onClick = onClick)
        }
}
