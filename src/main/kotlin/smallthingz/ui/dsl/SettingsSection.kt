package smallthingz.ui.dsl

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.View
import smallthingz.ui.components.NativeColorScheme
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.components.NativeGroupSurfaceRecipe
import smallthingz.ui.components.NativeGroupSurfaceRecipes
import smallthingz.ui.components.NativeSettingsRow
import smallthingz.ui.components.NativeSettingsRowStyle

/**
 * Build a retained section on the UI thread. Attach [view] once. The host owns the lifetime
 * of custom controls and can keep the returned rows for later bind/applyPalette calls.
 * Dividers follow insertion order. After manual reorder/removal the host owns divider flags.
 */
@NativeViewDsl
class SettingsSection(
    context: Context,
    private val colors: NativeColorScheme,
    recipe: NativeGroupSurfaceRecipe = NativeGroupSurfaceRecipes.Default.settingsGroup,
    private val style: NativeSettingsRowStyle = NativeSettingsRowStyle(),
    private val filterObscuredTouches: Boolean = true,
) {
    val view = recipe.create(context).also { recipe.bind(it, colors) }

    /** Add an existing control without changing its input or accessibility policy. */
    fun <V : View> append(control: V, dividerTop: Boolean = view.pointerContent.childCount > 0): V {
        val params = NativeGroupLayout.LayoutParams(-1, -2)
        params.dividerTop = dividerTop
        view.addRow(control, params)
        return control
    }

    /**
     * With no action, labels remain individually accessible. An action exposes a single
     * focusable title/detail/value target. Keep the action and set enabled=false for a
     * temporarily unavailable command. Selection reflects accepted host state only.
     */
    fun row(
        title: CharSequence,
        detail: CharSequence? = null,
        value: CharSequence? = null,
        icon: Drawable? = null,
        enabled: Boolean = true,
        selected: Boolean = false,
        onClick: (() -> Unit)? = null,
    ): NativeSettingsRow = append(NativeSettingsRow(view.context, colors.settingsControls, style).apply {
        filterTouchesWhenObscured = filterObscuredTouches
        bind(title, detail, icon, value, onClick)
        isEnabled = enabled
        isSelected = selected
    })
}
