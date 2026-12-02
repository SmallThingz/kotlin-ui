package smallthingz.ui.zfm

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.ScrollView
import smallthingz.ui.reverb.ReverbScaffold
import kotlin.math.roundToInt

/** A browser body and retained chrome inside the host's inset-adjusted window. */
class ZfmBrowserLayout(
    context: Context,
    theme: ZfmTheme,
    chrome: View,
    preview: View,
    files: View,
    secondaryControls: View,
) : ReverbScaffold(context, chrome, theme.colors) {
    private val targetDp = theme.appearance.toolbars.action.minimumTargetDp
    private val body = object : FrameLayout(context) {
        private val controls = ScrollView(context).apply {
            isFocusable = false
            addView(secondaryControls, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        init {
            addView(preview)
            addView(files)
            addView(controls)
        }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val height = MeasureSpec.getSize(heightSpec)
            val target = (targetDp * resources.displayMetrics.density).roundToInt()
            // Give controls room for a full touch target when possible. Keep the rest of
            // their natural content reachable through the scroll viewport.
            val controlsLimit = minOf(height, maxOf(target, height / 2))
            controls.measure(widthSpec, MeasureSpec.makeMeasureSpec(controlsLimit, MeasureSpec.AT_MOST))
            val remaining = height - controls.measuredHeight
            val previewHeight = if (preview.visibility == GONE) 0 else
                minOf((this@ZfmBrowserLayout.measuredHeight * .36f).toInt(), remaining / 2)
            if (preview.visibility != GONE) preview.measure(widthSpec, exact(previewHeight))
            files.measure(widthSpec, exact(remaining - previewHeight))
            setMeasuredDimension(MeasureSpec.getSize(widthSpec), height)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val previewHeight = if (preview.visibility == GONE) 0 else preview.measuredHeight
            if (preview.visibility != GONE) preview.layout(0, 0, width, previewHeight)
            files.layout(0, previewHeight, width, height - controls.measuredHeight)
            controls.layout(0, files.bottom, width, height)
        }
    }

    init {
        clipChildren = true
        setBody(body)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        // ReverbScaffold measures chrome first and gives the body the exact remainder.
        body.layout(0, 0, width, body.measuredHeight)
        toolbar.layout(0, body.bottom, width, height)
    }

    private fun exact(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
}
