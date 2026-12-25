package smallthingz.ui.zfm

import android.content.Context
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ScrollView
import smallthingz.ui.components.NativeBoundedDialogContentLayout
import smallthingz.ui.controls.ControlStyle
import kotlin.math.roundToInt

/** Bounded status body and actions. The app owns the dialog, data, callbacks and disposal. */
class ZfmFileStatusSheetContent(
    context: Context,
    theme: ZfmTheme,
    body: View,
    actions: View,
) : FrameLayout(context) {
    val bodyScroll: ScrollView

    init {
        val recipe = theme.appearance.modals.sheet
        fun dp(value: Float) = (value * theme.density.density).roundToInt()
        val sharedInsetDp = recipe.bodyGapDp.roundToInt()
        val focusClearanceDp = recipe.actionsGapDp.roundToInt().coerceAtLeast(0)
        // The viewport is inside the sheet's padding. Its focus corner must fit
        // within content clearance instead of reusing the outer sheet radius.
        val focusRadiusDp = (recipe.radiusDp - recipe.horizontalPaddingDp).roundToInt()
            .coerceIn(0, focusClearanceDp)
        val footer = FrameLayout(context).apply {
            setPaddingRelative(0, dp(recipe.bodyGapDp), 0, 0)
            addView(actions, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END))
        }
        val bounded = NativeBoundedDialogContentLayout(context, body, footer, contentInsetDp = sharedInsetDp,
            availableHeight = {
                Rect().also(::getWindowVisibleDisplayFrame).height()
                    .takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
            })
        // The shared layout creates and owns this viewport around the supplied body.
        bodyScroll = body.parent as ScrollView
        bodyScroll.apply {
            defaultFocusHighlightEnabled = false
            background = ControlStyle(context, theme.palette).background(radius = focusRadiusDp)
            // Keep the shared minimum body allocation available for content,
            // including when an oversized footer needs its own scroll viewport.
            val focusClearance = dp(focusClearanceDp.toFloat())
            setPaddingRelative(focusClearance, 0, focusClearance, 0)
            clipToPadding = true
        }
        (footer.parent as ScrollView).apply {
            defaultFocusHighlightEnabled = false
            background = ControlStyle(context, theme.palette).background(radius = focusRadiusDp)
        }
        addView(bounded, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
}
