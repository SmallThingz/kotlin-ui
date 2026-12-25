package smallthingz.ui.inject

import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.icons.MaterialRoundedIcon
import smallthingz.ui.text.NativeTypographyRole
import kotlin.math.roundToInt

/** Host-derived metadata. Link and installation admission stay outside the renderer. */
data class InjectPluginDetailRow(
    val label: String,
    val value: String? = null,
    val detail: String? = null,
    val onClick: (() -> Unit)? = null,
)

private fun LinearLayout.detailItem(bottomDp: Int = 0) =
    LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        bottomMargin = (bottomDp * resources.displayMetrics.density).roundToInt()
    }

private fun InjectAppearance.detailRows(rows: List<InjectPluginDetailRow>) = group {
    for (row in rows) {
        addRow(settingsRow().apply {
            bind(row.label, row.detail, value = row.value, onClick = row.onClick)
        }, NativeGroupLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            dividerTop = pointerContent.childCount > 0
        })
    }
}

/** Append a catalog preview into its existing scroll column, returning the exact install action
 * owner for busy-state binding and retirement by the host. No manifest or network access here. */
fun InjectAppearance.appendPluginCatalogPreview(
    parent: LinearLayout,
    @DrawableRes icon: Int,
    title: String,
    description: String?,
    metadata: List<InjectPluginDetailRow>,
    installLabel: String,
    onInstall: () -> Unit,
): InjectActionButton {
    parent.addView(InjectPluginIdentityView(parent.context, theme, icon, title), parent.detailItem(16))
    description?.let {
        parent.addView(paragraph(it, NativeTypographyRole.BODY_MEDIUM), parent.detailItem(16))
    }
    parent.addView(detailRows(metadata), parent.detailItem(16))
    val action = filledButton(installLabel, MaterialRoundedIcon.Add, onInstall)
    try {
        parent.addView(action.view, parent.detailItem())
    } catch (failure: Throwable) {
        action.close()
        throw failure
    }
    return action
}

/** Keep the direct child/scroll topology of the native info viewport. */
fun InjectAppearance.appendPluginInfo(
    parent: LinearLayout,
    error: String?,
    descriptions: List<String>,
    metadata: List<InjectPluginDetailRow>,
) {
    error?.let {
        parent.addView(paragraph(it, NativeTypographyRole.BODY_MEDIUM, scheme.error), parent.detailItem(12))
    }
    for (description in descriptions) {
        parent.addView(paragraph(description, NativeTypographyRole.BODY_MEDIUM), parent.detailItem(16))
    }
    parent.addView(detailRows(metadata), parent.detailItem())
}
