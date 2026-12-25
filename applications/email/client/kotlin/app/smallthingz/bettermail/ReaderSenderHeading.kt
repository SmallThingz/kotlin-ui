package app.smallthingz.bettermail

import android.content.res.Configuration
import android.text.TextUtils
import android.view.Gravity
import android.view.View.OnClickListener
import android.widget.LinearLayout
import smallthingz.ui.components.NativeBadge
import smallthingz.ui.components.NativeBadgeStyle
import smallthingz.ui.components.NativeSurfaceStyle
import smallthingz.ui.components.NativeText
import smallthingz.ui.components.NativeTextStyle
import smallthingz.ui.components.NativeUiAppearance
import smallthingz.ui.controls.ControlStyle
import smallthingz.ui.text.NativeTypographyRole
import kotlin.math.roundToInt

/** Sender presentation for the selected full-screen reader's existing navigation toolbar. */
internal class ReaderSenderHeading(private val ui: MainActivity, onDetails: OnClickListener) : LinearLayout(ui) {
    private val colors = ui.palette
    private val avatar = NativeBadge(ui, colors.pageControls, NativeBadgeStyle(
        surface = NativeSurfaceStyle(colors.primaryContainer, cornerRadiusDp = 16f),
        contentColor = colors.onPrimaryContainer, textStyle = NativeTextStyle(15f, weight = 600), singleLine = true,
    ))
    val sender = NativeText(context, colors.pageControls).apply {
        textAlignment = TEXT_ALIGNMENT_VIEW_START
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val email = NativeText(context, colors.pageControls, NativeTextStyle(12f, 16f)).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.MIDDLE
        setTextColor(colors.onSurfaceVariant)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(48)
        setPaddingRelative(dp(2), 0, dp(4), 0)
        addView(avatar, LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(6) })
        addView(ui.column().apply {
            addView(sender, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            addView(email, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        setOnClickListener(onDetails)
        isFocusable = true
        isAccessibilityHeading = true
        bindAppearance()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val avatarParams = avatar.layoutParams as LayoutParams
        val widthWithAvatar = paddingStart + avatarParams.width + avatarParams.marginEnd +
            dp(48) + paddingEnd
        val hasRoom = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED ||
            MeasureSpec.getSize(widthMeasureSpec) >= widthWithAvatar
        avatar.visibility = if (hasRoom) VISIBLE else GONE
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun bindSender(value: CharSequence, subtitle: CharSequence = "") {
        sender.text = value
        email.text = subtitle
        email.visibility = if (subtitle.isBlank()) GONE else VISIBLE
        tooltipText = subtitle.ifBlank { value }
        val initial = value.toString().trim().ifBlank { "?" }
        avatar.setContent(null, initial.substring(0, initial.offsetByCodePoints(0, 1)).uppercase())
        contentDescription = if (subtitle.isEmpty()) value else "$value, $subtitle"
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bindAppearance()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        bindAppearance()
    }

    private fun bindAppearance() {
        val style = NativeUiAppearance.Default.typography[NativeTypographyRole.TITLE_MEDIUM]
        sender.applyStyle(NativeTextStyle(
            sizeSp = style.fontSize.value,
            lineHeightSp = style.lineHeight.value,
            weight = style.fontWeight?.weight ?: 500,
        ))
        foreground = ControlStyle(context, colors.pageControls).background()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
}
