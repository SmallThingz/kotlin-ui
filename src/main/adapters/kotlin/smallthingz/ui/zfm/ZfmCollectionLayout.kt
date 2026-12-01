package smallthingz.ui.zfm

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import smallthingz.ui.components.NativeSurface
import smallthingz.ui.reverb.ReverbScaffold
import smallthingz.ui.reverb.ReverbTitledTopBarLayout
import kotlin.math.roundToInt

/** Retained common chrome; the owner retains its list, selection and Search body. */
class ZfmCollectionLayout(
    context: Context,
    theme: ZfmTheme,
    title: View,
    back: View,
    primaryActions: View,
    val header: ReverbTitledTopBarLayout = ReverbTitledTopBarLayout(
        context, theme.density.density, theme.colors, back, title, primaryActions),
) : ReverbScaffold(context, FrameLayout(context), theme.colors) {
    private var lastTheme = theme
    private var legacyOptionsHost: FrameLayout? = null
    private var legacyOptionsSurface: NativeSurface? = null

    /** Legacy callers opt into the same stable attached host; ordinary collections need none. */
    val optionsHost: FrameLayout get() = ensureOptionsHost()

    private fun ensureOptionsHost(): FrameLayout {
        legacyOptionsHost?.let { return it }
        val theme = lastTheme
        val host = FrameLayout(context).apply { visibility = View.GONE }
        val surface = NativeSurface(context, theme.cardStyle()).apply {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            theme.bindCard(this)
        }
        host.addView(surface, FrameLayout.LayoutParams(-1, -2))
        bindOptionsInset(surface, theme)
        // Publish before addView can notify a legacy hierarchy listener reentrantly.
        legacyOptionsSurface = surface
        legacyOptionsHost = host
        // Insert the old slot without detaching the retained content/list/editor subtree.
        bodyLayout.addView(host, 0, LinearLayout.LayoutParams(-1, -2))
        return host
    }
    private val contentHost = FrameLayout(context)
    private var bottomUp = false
    private var inputHost: FrameLayout? = null
    // Move retained slots geometrically, without detaching their list or controls.
    private val bodyLayout = object : LinearLayout(context) {
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            val options = legacyOptionsHost ?: return
            if (!bottomUp || options.visibility == View.GONE) return
            contentHost.layout(contentHost.left, 0,
                contentHost.left + contentHost.measuredWidth, contentHost.measuredHeight)
            options.layout(options.left, contentHost.measuredHeight,
                options.left + options.measuredWidth,
                contentHost.measuredHeight + options.measuredHeight)
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
        addView(contentHost, LinearLayout.LayoutParams(-1, 0, 1f))
    }
    init {
        // The native slot honors a GONE header without changing common Scaffold
        // measurement. Ordinary collections retain the same full header by default.
        (toolbar as FrameLayout).apply {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(header, FrameLayout.LayoutParams(-1, -2))
        }
        header.contentClipView.measureCompactActionsNaturally = true
        setBody(bodyLayout)
    }

    /** Opt-in: the retained input dock supplies Search navigation, status and More. */
    fun bindSearchChrome(searching: Boolean) {
        val visibility = if (searching) View.GONE else View.VISIBLE
        if (header.visibility == visibility) return
        header.cancelPendingInputEvents()
        header.visibility = visibility
        requestLayout()
    }
    fun bindTheme(theme: ZfmTheme) {
        lastTheme = theme
        bindScaffoldPalette(theme.colors)
        header.bindTitledToolbar(theme.density.density, theme.colors)
        legacyOptionsSurface?.let { surface ->
            theme.bindCard(surface)
            bindOptionsInset(surface, theme)
        }
    }

    private fun bindOptionsInset(surface: NativeSurface, theme: ZfmTheme) {
        val inset = (theme.appearance.settingsSelectors.retentionSection.sideInsetDp *
            theme.density.density).roundToInt()
        val params = surface.layoutParams as FrameLayout.LayoutParams
        if (params.marginStart == inset && params.marginEnd == inset) return
        params.marginStart = inset
        params.marginEnd = inset
        surface.layoutParams = params
    }
    /** Opt-in: other collection consumers retain their existing top toolbar by default. */
    fun bindDirection(value: Boolean) {
        if (bottomUp == value) return
        header.cancelPendingInputEvents()
        legacyOptionsHost?.cancelPendingInputEvents()
        bottomUp = value
        requestLayout()
    }

    /** The owner's SAME retained query dock stays after chrome at the usable window edge. */
    fun setInputDock(view: View?) {
        val current = inputHost
        if (view == null) {
            if (current == null || current.childCount == 0) return
            current.removeAllViews()
            current.visibility = View.GONE
            return
        }
        val host = current ?: FrameLayout(context).also { inputHost = it; addView(it) }
        host.visibility = View.VISIBLE
        replace(host, view, -2)
    }

    override fun onMeasure(w: Int, h: Int) {
        val dock = inputHost?.takeIf { it.visibility != View.GONE }
        if (dock == null) {
            super.onMeasure(w, h)
            return
        }
        val height = MeasureSpec.getSize(h)
        dock.measure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
        // Reuse the scaffold's toolbar/body/inset measurement, reserving the query dock.
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(
            (height - dock.measuredHeight).coerceAtLeast(0), MeasureSpec.EXACTLY))
        setMeasuredDimension(measuredWidth, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (bottomUp) {
            val top = bodyLayout.top - toolbar.measuredHeight
            bodyLayout.layout(bodyLayout.left, top,
                bodyLayout.left + bodyLayout.measuredWidth, top + bodyLayout.measuredHeight)
            toolbar.layout(toolbar.left, top + bodyLayout.measuredHeight,
                toolbar.right, top + bodyLayout.measuredHeight + toolbar.measuredHeight)
        }
        inputHost?.takeIf { it.visibility != View.GONE }?.let {
            it.layout(0, height - it.measuredHeight, width, height)
        }
    }

    fun setOptionsContent(view: View) {
        ensureOptionsHost()
        replace(checkNotNull(legacyOptionsSurface), view, -2)
    }
    fun setCollectionBody(view: View) = replace(contentHost, view, -1)
    private fun replace(host: FrameLayout, view: View, height: Int) {
        if (host.childCount == 1 && host.getChildAt(0) === view) return
        host.removeAllViews()
        host.addView(view, FrameLayout.LayoutParams(-1, height))
    }
}
