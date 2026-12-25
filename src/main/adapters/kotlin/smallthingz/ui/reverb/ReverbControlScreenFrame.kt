package smallthingz.ui.reverb

import android.content.Context
import smallthingz.ui.dsl.child
import android.graphics.Color
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.graphics.Insets
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import smallthingz.ui.components.NativeMaterialButtonView
import smallthingz.ui.reverb.onboarding.OnboardingFooterPresentation
import smallthingz.ui.reverb.onboarding.ReverbOnboardingScreenHost
import kotlin.math.roundToInt

/**
 * Retained Control page slots. The host owns routes, input admission and system-inset policy;
 * this frame owns their placement. Settings align to canonical section edges; the primary action
 * floats over the Home viewport. No editor, transcript or permission content is recreated here.
 *
 * Window-scoped: density/font/theme changes recreate the host, while viewport changes remeasure.
 */
class ReverbControlScreenFrame(
    context: Context,
    theme: ReverbTheme,
    productHeader: View,
    settingsHeader: View,
    private val controls: ScrollView,
    transcript: View,
    onboarding: View,
    private val primaryAction: NativeMaterialButtonView,
) : LinearLayout(context), ReverbTextSurfaceScope {
    private val appearance = theme.appearance
    private val sections = appearance.settingsSelectors.retentionSection
    private val density = theme.density.density
    private fun dp(value: Int) = (value * density).roundToInt()
    private fun column() = LinearLayout(context).apply { orientation = VERTICAL }
    private fun row() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    val controlsContent: LinearLayout = column().apply {
        setPaddingRelative(dp(sections.sideInsetDp), dp(sections.stackedGapDp),
            dp(sections.sideInsetDp), dp(sections.trailingInsetDp))
    }
    val browserHost = FrameLayout(context)
    val content = FrameLayout(context)
    val primaryActionDock = ReverbBottomActionDock(context, theme, primaryAction)
    private val transcriptSlot = FrameLayout(context).apply {
        setPaddingRelative(controlsContent.paddingStart, controlsContent.paddingTop,
            controlsContent.paddingEnd, controlsContent.paddingBottom)
        addView(transcript, FrameLayout.LayoutParams(-1, -1))
    }
    private var footerList: ReverbCommandTranscriptList? = null
    private val transition = ReverbScreenTransition(content)
    private var pendingOnboarding: View? = onboarding
    private var onboardingHost: ReverbOnboardingScreenHost? = null
    private var onboardingPresentation: OnboardingFooterPresentation? = null
    private var safeInsets = Insets.NONE
    /** Remaining browser bottom inset; this frame owns left/top/right once. */
    val browserSafeInsets: Insets get() = Insets.of(0, 0, 0, safeInsets.bottom)
    val isTransitionRunning: Boolean get() = transition.isRunning || onboardingHost?.isTransitionRunning == true
    private val backdrop = appearance.backdrops.attachPage(this, theme.palette) { ReverbTextSurface.invalidate(this) }
    private val statusBarProtection = ReverbDesign.statusBarProtection(context)

    init {
        orientation = VERTICAL
        foreground = statusBarProtection
        if (Build.VERSION.SDK_INT >= 29) isForceDarkAllowed = false
        addView(productHeader, row())
        addView(settingsHeader, row())
        controls.addView(controlsContent)
        content.addView(browserHost, FrameLayout.LayoutParams(-1, -1))
        content.addView(controls, FrameLayout.LayoutParams(-1, -1))
        content.addView(transcriptSlot, FrameLayout.LayoutParams(-1, -1))
        content.addView(onboarding, FrameLayout.LayoutParams(-1, -1))
        val viewport = object : FrameLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                // Resolve the actual wrapped button height before measuring either scrolling page.
                val clearance = if (primaryActionDock.visibility == VISIBLE) {
                    measureChildWithMargins(primaryActionDock, widthMeasureSpec, 0, heightMeasureSpec, 0)
                    primaryActionDock.measuredHeight + safeInsets.bottom
                } else 0
                bindScrollClearance(clearance)
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }
        viewport.addView(content, FrameLayout.LayoutParams(-1, -1))
        viewport.addView(primaryActionDock, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        addView(viewport, LayoutParams(-1, 0, 1f))
    }

    /** Opt in to the complete shared footer. Rebinding replaces presentation, not page state. */
    fun configureOnboardingFooter(theme: ReverbTheme, onBack: () -> Unit, onContinue: () -> Unit) {
        val previous = onboardingHost
        if (previous?.reconfigureFooter(theme, onBack, onContinue) == true) return
        val page = previous?.pageArea ?: FrameLayout(context).apply {
            val initial = checkNotNull(pendingOnboarding)
            (initial.parent as ViewGroup).removeView(initial)
            addView(initial, FrameLayout.LayoutParams(-1, -1))
            pendingOnboarding = null
        }
        val index = previous?.let(content::indexOfChild) ?: content.childCount
        if (previous != null) {
            previous.close()
            previous.removeView(page)
            content.removeView(previous)
        }
        val next = ReverbOnboardingScreenHost(context, theme, page, 2, onBack, onContinue)
        onboardingHost = next
        content.addView(next, index, FrameLayout.LayoutParams(-1, -1))
        bindOnboardingFooter(onboardingPresentation)
    }

    /** Null restores ordinary Settings/Home placement without recreating their scroll owner. */
    fun bindOnboardingFooter(value: OnboardingFooterPresentation?) {
        val host = onboardingHost ?: return
        onboardingPresentation = value
        if (value == null && host.visibility == VISIBLE) host.cancelPendingInputEvents()
        val destination: ViewGroup = if (value != null) host.pageArea else content
        if (controls.parent !== destination) {
            (controls.parent as ViewGroup).removeView(controls)
            destination.addView(controls, if (value != null) 0 else 1,
                FrameLayout.LayoutParams(-1, -1))
            if (value == null) {
                controlsContent.setPaddingRelative(dp(sections.sideInsetDp), dp(sections.stackedGapDp),
                    dp(sections.sideInsetDp), dp(sections.trailingInsetDp))
            } else controlsContent.setPaddingRelative(0, 0, 0, 0)
        }
        if (value != null) {
            host.bind(value)
        } else {
            host.cancelTransition()
        }
        host.visibility = if (value != null) VISIBLE else GONE
    }

    fun closeOnboardingFooter() { onboardingHost?.close() }

    private fun bindScrollClearance(clearance: Int) {
        val trailing = dp(sections.trailingInsetDp)
        if (controls.parent === content) controlsContent.setBottomPadding(trailing + clearance)

        // Appearance rebinding can replace the transcript inside the retained slot.
        val frame = transcriptSlot.getChildAt(0) as? ReverbCommandTranscriptFrame
        val list = frame?.takeIf { clearance > 0 && it.visibility == VISIBLE }?.transcriptList
        if (list !== footerList) {
            footerList?.setHomeFooterHeight(0)
            footerList = list
        }
        list?.setHomeFooterHeight(trailing + clearance)
        transcriptSlot.setBottomPadding(if (list == null) trailing else 0)
    }

    private fun View.setBottomPadding(bottom: Int) {
        if (paddingBottom != bottom) setPaddingRelative(paddingStart, paddingTop, paddingEnd, bottom)
    }

    fun applySafeInsets(insets: Insets) {
        safeInsets = insets
        bindSafeInsets()
    }

    private fun bindSafeInsets() {
        val dockVisible = primaryActionDock.visibility == VISIBLE
        val bottom = if (dockVisible || browserHost.visibility == VISIBLE) 0 else safeInsets.bottom
        if (paddingLeft != safeInsets.left || paddingTop != safeInsets.top ||
            paddingRight != safeInsets.right || paddingBottom != bottom) {
            setPadding(safeInsets.left, safeInsets.top, safeInsets.right, bottom)
        }
        val placement = primaryActionDock.layoutParams as FrameLayout.LayoutParams
        if (placement.bottomMargin != safeInsets.bottom) {
            placement.bottomMargin = safeInsets.bottom
            primaryActionDock.layoutParams = placement
        }
    }

    /** Call once after the host has bound route visibility. Equal/initial keys do not animate. */
    fun transitionTo(routeKey: Any) {
        bindSafeInsets()
        transition.transitionTo(routeKey)
    }

    fun cancelTransition() {
        transition.cancel()
        onboardingHost?.cancelTransition()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) cancelTransition()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) cancelTransition()
    }

    /** Reverb keeps status icons fixed over its protection; navigation follows the selected theme. */
    @Suppress("DEPRECATION")
    fun bindWindow(window: Window, dark: Boolean) {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        statusBarProtection.applyWindowAppearance(window)
        WindowCompat.getInsetsController(window, this).isAppearanceLightNavigationBars = !dark
    }

    fun updateSystemBarInsets(insets: WindowInsetsCompat) = statusBarProtection.updateInsets(insets)

    fun showPrimaryAction(show: Boolean) {
        val visible = if (show) VISIBLE else GONE
        primaryAction.visibility = visible
        primaryActionDock.visibility = visible
        bindSafeInsets()
    }

    fun bindTheme(theme: ReverbTheme) {
        appearance.backdrops.bindPage(backdrop, theme.palette)
    }
}

open class ReverbColumn(context: Context) : LinearLayout(context) {
    init { orientation = VERTICAL }
}

open class ReverbContentHost(context: Context) : FrameLayout(context) {
    fun addHeader(header: View) = addView(header, LayoutParams(-1, -2))
}

class ReverbFormScroll(context: Context) : ScrollView(context) {
    val body = ReverbColumn(context)
    fun labeled(label: android.widget.TextView, field: View): View = ReverbColumn(context).apply {
        field.id = View.generateViewId()
        label.labelFor = field.id
        addView(label)
        addView(field)
    }
    fun withReadout(label: View, field: View): View = ReverbColumn(context).apply {
        addView(label)
        addView(field)
    }
    init { addView(body) }
    init {
        filterTouchesWhenObscured = true
        isSaveFromParentEnabled = false
        isVerticalScrollBarEnabled = false
    }
}

class ReverbConnectionBody(context: Context, private val inputAllowed: () -> Boolean, vararg forms: View) :
    ReverbColumn(context), smallthingz.ui.components.NativeInputGate, ReverbTextSurfaceScope {
    override val acceptsNativeInput get() = inputAllowed()
    init { forms.forEach { child(it) } }
}
