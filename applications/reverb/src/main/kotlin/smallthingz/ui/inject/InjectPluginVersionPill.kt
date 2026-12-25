package smallthingz.ui.inject

import android.content.Context
import android.text.method.SingleLineTransformationMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import smallthingz.ui.components.NativeBadge
import smallthingz.ui.components.NativeBadgeStyle
import smallthingz.ui.components.NativeSurfaceStyle
import smallthingz.ui.icons.MaterialRoundedIcon
import smallthingz.ui.text.NativeTypographyRole
import smallthingz.ui.text.style.TextOverflow
import kotlin.math.roundToInt

/** Visual metadata. The enclosing settings row announces the full version and update state. */
class InjectPluginVersionPill(context: Context, ui: InjectAppearance) : LinearLayout(context) {
    private val neutral = NativeBadgeStyle(
        surface = NativeSurfaceStyle(ui.scheme.settingsControls.raised, cornerRadiusDp = 50f, outlineColor = ui.scheme.border),
        contentColor = ui.scheme.settingsControls.content,
        horizontalPaddingDp = 7f,
        minSizeDp = 22f,
        singleLine = true,
    )
    private val highlighted = neutral.copy(
        surface = NativeSurfaceStyle(ui.scheme.primary, cornerRadiusDp = 50f),
        contentColor = ui.scheme.onPrimary,
    )
    private val pill = NativeBadge(context, ui.scheme.settingsControls, neutral)
    private val updateIcon = ui.icon(MaterialRoundedIcon.RestartAlt)
    private val detail = ui.paragraph("", NativeTypographyRole.BODY_MEDIUM, ui.scheme.muted)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isBaselineAligned = false
        detail.setTextLayout(softWrap = false, maxLines = 1, overflow = TextOverflow.Ellipsis)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(pill, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(detail, LayoutParams(0, WRAP_CONTENT, 1f).apply {
            marginStart = (6 * resources.displayMetrics.density).roundToInt()
        })
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val params = pill.layoutParams
        if (detail.visibility != View.GONE && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val limit = width * 2 / 3
            pill.measure(MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST), heightMeasureSpec)
            params.width = pill.measuredWidth
        } else {
            params.width = WRAP_CONTENT
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun bind(version: String, updateAvailable: Boolean, summary: String?, showSummary: Boolean) {
        pill.applyStyle(if (updateAvailable) highlighted else neutral)
        pill.setContent(if (updateAvailable) updateIcon else null, "v$version")
        detail.setText(SingleLineTransformationMethod.getInstance().getTransformation(summary.orEmpty(), detail).toString())
        detail.visibility = when {
            summary.isNullOrBlank() -> View.GONE
            showSummary -> View.VISIBLE
            else -> View.INVISIBLE
        }
    }
}
