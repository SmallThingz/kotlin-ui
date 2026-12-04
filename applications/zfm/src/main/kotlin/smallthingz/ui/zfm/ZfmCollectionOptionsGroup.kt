package smallthingz.ui.zfm

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.FrameLayout
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.components.NativeMaterialButtonView
import smallthingz.ui.components.NativeSettingsRowStyle
import smallthingz.ui.components.configureNativeFocusParking
import smallthingz.ui.text.NativeTypographyRole
import kotlin.math.roundToInt

/** Presentation only: the collection owner admits commands and restores focus. */
class ZfmCollectionOptionsGroup(
    context: Context,
    theme: ZfmTheme,
    rows: List<NativeMaterialButtonView>,
    beforeFocusSearch: () -> Unit = {},
) : FrameLayout(context) {
    private var retainedRows = rows.toList()
    private var prepareFocus: (() -> Unit)? = beforeFocusSearch
    private val surface = theme.groupSurfaces.settingsChoices.create(context)
    private var released = false

    init {
        require(retainedRows.toSet().size == retainedRows.size) { "Options rows must be distinct" }
        require(retainedRows.all { it.parent == null }) { "Options rows must be unparented" }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        // In touch mode, retain entry focus here until the first keyboard command.
        // Child controls keep their native focus paint and accessibility nodes.
        configureNativeFocusParking()
        // Keep parking when Android leaves touch mode; AFTER restores window-default
        // focus before the command group can follow its first eligible forward link.
        descendantFocusability = FOCUS_BEFORE_DESCENDANTS
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        retainedRows.forEachIndexed { index, row ->
            surface.addRow(row, NativeGroupLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT,
            ).apply { dividerTop = index > 0 })
        }
        // Publish the first palette synchronously, without an unpainted group frame.
        theme.groupSurfaces.settingsChoices.bindImmediately(surface, theme.colors)
        retainedRows.forEach { theme.bindButton(it) }
    }

    override fun focusSearch(direction: Int): View? {
        // Refresh eligibility after the first layout, including parked entry focus.
        prepareFocus?.invoke()
        return skipBackwardParking(this, direction, super.focusSearch(direction))
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        prepareFocus?.invoke()
        return skipBackwardParking(focused, direction, super.focusSearch(focused, direction))
    }

    private fun skipBackwardParking(focused: View?, direction: Int, target: View?): View? {
        if (!released && direction == FOCUS_BACKWARD && target === this &&
            focused?.id == nextFocusForwardId && retainedRows.any { it === focused }) {
            // Android inverts the entry link. Continue the dialog's ordinary search
            // from the group without making the unpainted group take focus.
            return super.focusSearch(this, direction).takeUnless { it === this }
        }
        return target
    }

    fun bindTheme(theme: ZfmTheme) {
        if (released) return
        theme.groupSurfaces.settingsChoices.bind(surface, theme.colors)
        retainedRows.forEach { theme.bindButton(it) }
    }

    /** Detach, never close, caller-owned actions before retiring their old sheet. */
    fun releaseRows(): List<NativeMaterialButtonView> {
        if (released) return emptyList()
        released = true
        prepareFocus = null
        val rows = retainedRows
        retainedRows = emptyList()
        rows.forEach(surface::removeRow)
        return rows
    }

    companion object {
        /** One caller-provided glyph; shared settings metrics and button input/focus paint. */
        fun action(
            context: Context,
            theme: ZfmTheme,
            label: String,
            glyph: Drawable,
            onClick: () -> Unit,
        ): NativeMaterialButtonView {
            val row = NativeSettingsRowStyle()
            val base = theme.buttons.neutralText
            val recipe = base.copy(
                surface = base.surface.copy(
                    horizontalPaddingDp = row.horizontalPaddingDp.roundToInt(),
                    verticalPaddingDp = row.verticalPaddingDp.roundToInt(),
                    minimumHeightDp = maxOf(row.minHeightDp.roundToInt(), base.minimumTouchTargetDp),
                    iconSizeDp = row.iconSizeDp.roundToInt(),
                    iconGapDp = row.gapDp.roundToInt(),
                    alignContentStart = true,
                ),
                labelStyle = theme.typography[NativeTypographyRole.BODY_LARGE],
            )
            return theme.button(context, label, recipe = recipe, foreground = theme.ink,
                onClick = onClick).apply { setLeadingIcon(glyph) }
        }
    }
}
