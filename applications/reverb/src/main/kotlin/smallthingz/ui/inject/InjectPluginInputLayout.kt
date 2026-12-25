package smallthingz.ui.inject

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import smallthingz.ui.components.NativeDividerLayout
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.text.NativeTypographyRole
import smallthingz.ui.text.view.ParagraphView
import kotlin.math.roundToInt

/** Actual input-panel presentation: shared monitor/hero/section groups and embedded dividers.
 * The host supplies admitted controls, their validation/drafts and operation lifetimes. */
class InjectPluginInputLayout(
    private val context: Context,
    private val ui: InjectAppearance,
    private val embedded: Boolean,
    onVisibility: (Boolean) -> Unit,
    onDetached: () -> Unit,
) {
    private val density = context.resources.displayMetrics.density
    private fun item(bottom: Int = 0) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        bottomMargin = (bottom * density).roundToInt()
    }
    val view: LinearLayout = object : LinearLayout(context) {
        override fun onVisibilityAggregated(isVisible: Boolean) {
            super.onVisibilityAggregated(isVisible)
            onVisibility(isVisible)
        }

        override fun onDetachedFromWindow() {
            onDetached()
            super.onDetachedFromWindow()
        }
    }.apply { orientation = LinearLayout.VERTICAL }
    private val error = ui.paragraph("", NativeTypographyRole.BODY_SMALL, ui.scheme.error).apply {
        visibility = View.GONE
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private var group: ViewGroup? = null
    private var rowCount = 0
    private var standalone: Boolean? = null

    fun appendMonitor(monitor: View) { view.addView(monitor, item(12)) }
    fun appendDevicePolicies(policies: View) { view.addView(policies, item(8)) }
    fun appendHero(hero: View) { view.addView(hero, item(12)) }

    /** A heading starts a new visual group; a following unheaded section continues that group. */
    fun beginSection(heading: String?, standaloneChoice: Boolean): ParagraphView? {
        check(standalone == null || standalone == standaloneChoice)
        standalone = standaloneChoice
        val headingView = heading?.let { label ->
            ui.sectionTitle(label).apply {
                if (embedded) setPaddingRelative((14 * density).roundToInt(), 0,
                    (14 * density).roundToInt(), 0)
            }.also { view.addView(it, item(8)) }
        }
        if (!standaloneChoice && (group == null || heading != null)) {
            group = (if (embedded) NativeDividerLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setDividerColor(ui.scheme.border)
            } else ui.group()).also { view.addView(it, item(if (embedded) 0 else 12)) }
            rowCount = 0
        }
        return headingView
    }

    fun appendInput(input: View) {
        if (checkNotNull(standalone)) {
            view.addView(input, item())
            return
        }
        val target = checkNotNull(group)
        val params = NativeGroupLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            dividerTop = rowCount > 0
        }
        if (target is NativeGroupLayout) target.addRow(input, params) else target.addView(input, params)
        rowCount++
    }

    fun finish() {
        check(error.parent == null)
        if (embedded) error.setPaddingRelative((14 * density).roundToInt(), 0,
            (14 * density).roundToInt(), 0)
        view.addView(error, item(8))
    }

    fun bindError(message: String, visible: Boolean) {
        error.setText(message)
        error.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun hideError() { error.visibility = View.GONE }
}
