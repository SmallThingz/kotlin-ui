package smallthingz.ui.inject

import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import smallthingz.ui.components.NativeForeground
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.components.NativeThemedToolbarAction
import smallthingz.ui.components.NativeToolbarActionTone
import smallthingz.ui.components.NativeToolbarBackground
import smallthingz.ui.icons.MaterialRoundedIcon
import smallthingz.ui.injector.InjectSelectionTopBarLayout
import smallthingz.ui.text.style.TextOverflow
import smallthingz.ui.text.view.ParagraphView
import kotlin.math.roundToInt

/** The same shared-surface action composition as Reverb's library selection toolbar. */
// Content labels and operation callbacks remain host supplied.
fun injectCatalogToolbar(
    context: Context,
    ui: InjectAppearance,
    root: View,
    titleLabel: String,
    backLabel: String,
    installLabel: String,
    manageLabel: String,
    onBack: () -> Unit,
    onInstallZip: () -> Unit,
    onManageCatalogs: () -> Unit,
): View {
    val density = context.resources.displayMetrics.density
    val style = ui.defaults.toolbars
    val tone = NativeToolbarActionTone.NEUTRAL
    val target = (style.action.minimumTargetDp * density).roundToInt()
    fun action(label: String, icon: MaterialRoundedIcon, onClick: () -> Unit, sharedSurface: Boolean = true) =
        NativeThemedToolbarAction(context, density, ui.scheme, { root }, label,
            selectionWrapper = true, sharedSurface = sharedSurface, rolePresent = true,
            style = style).apply {
            val actionTone = if (sharedSurface) tone else NativeToolbarActionTone.MUTED
            val tint = style.actionTint(ui.scheme, actionTone)
            setGlyph(ui.icon(icon, tint), tint)
            bindToolbarAction(density, ui.scheme, true, actionTone, onClick)
        }
    val endActions = listOf(
        action(installLabel, MaterialRoundedIcon.Add, onInstallZip),
        action(manageLabel, MaterialRoundedIcon.FormatListBulleted, onManageCatalogs),
    )
    val actions = NativeGroupLayout(context, style.action.radiusDp, LinearLayout.HORIZONTAL).apply {
        NativeForeground.bindGroup(this, ui.scheme.settingsControls)
        setPaletteImmediately(style.actionFill(ui.scheme), style.actionOutline(ui.scheme, tone))
        endActions.forEachIndexed { index, action ->
            addRow(action, NativeGroupLayout.LayoutParams(target, target).apply { dividerStart = index > 0 })
        }
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
    }
    val back = action(backLabel, MaterialRoundedIcon.ArrowBack, onBack, sharedSurface = false)
    val title = ui.paragraph(titleLabel, style.selectionTitleRole, style.contentColor(ui.scheme)).apply {
        isAccessibilityHeading = true
    }
    val toolbar = InjectCatalogTopBar(context, back, title, actions, endActions).also {
        NativeToolbarBackground(it, style, ui.scheme)
    }
    val inlineTitle = toolbar.titleView
    inlineTitle.setTextLayout(softWrap = false, maxLines = 1, overflow = TextOverflow.Ellipsis)
    val compactTitle = ui.paragraph(inlineTitle.getText(), style.selectionTitleRole, style.contentColor(ui.scheme)).apply {
        isAccessibilityHeading = true
        setTextLayout(softWrap = false, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val inset = (style.selectionEdgeInsetDp * density).roundToInt()
    return object : LinearLayout(context) {
        init {
            orientation = VERTICAL
            addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(compactTitle, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = inset
                marginEnd = inset
            })
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            // Compute the exact child width spec used by LinearLayout, then
            // the shared slot budget. A pre-measure can return a cached toolbar
            // size with narrow descendant widths until layout (wide → narrow → wide).
            val params = toolbar.layoutParams as LayoutParams
            val toolbarWidthSpec = getChildMeasureSpec(widthMeasureSpec,
                paddingLeft + paddingRight + params.leftMargin + params.rightMargin, params.width)
            val titleWidth = toolbar.titleAllocationForWidth(MeasureSpec.getSize(toolbarWidthSpec))
            val compact = titleWidth < inlineTitle.maxIntrinsicTextWidth()
            inlineTitle.visibility = if (compact) View.INVISIBLE else View.VISIBLE
            compactTitle.visibility = if (compact) View.VISIBLE else View.GONE
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
}

/** The title handle is retained only inside the shared responsive layout. */
private class InjectCatalogTopBar(
    context: Context,
    back: View,
    val titleView: ParagraphView,
    actions: View,
    endActions: List<View>,
) : InjectSelectionTopBarLayout(context, back, titleView, actions, endActions) {
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
}
