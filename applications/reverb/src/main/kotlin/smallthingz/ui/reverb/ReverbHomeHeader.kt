package smallthingz.ui.reverb

import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import androidx.core.view.descendants
import androidx.core.view.doOnAttach
import androidx.core.view.doOnDetach
import androidx.core.view.doOnPreDraw
import smallthingz.ui.components.NativeMergedActionLayout

open class ReverbHomeHeader(
    context: Context,
    private val theme: ReverbTheme,
    launcher: Int, appsIcon: Int, integrationsIcon: Int,
    aboutLabel: String, appsLabel: String, browserLabel: String, integrationsLabel: String, settingsLabel: String,
    private val aboutDialog: (View, ReverbProductIdentity, () -> Unit) -> ReverbAboutDialog,
    onAbout: () -> Unit,
    onApps: () -> Unit,
    onBrowser: () -> Unit,
    private val onIntegrations: (accessibilityFocused: Boolean) -> Unit,
    onSettings: () -> Unit,
) : FrameLayout(context) {
    private val widgets = ReverbApplicationWidgets(context, theme)
    private val bar = ReverbTopBar(context, theme)
    private val identity = ReverbProductIdentity.Launcher(launcher, circularOutline = true)
    private val badge = ReverbTopBarCenterContent.Product(identity, aboutLabel, onAbout)
    private val apps = widgets.icon(context.getDrawable(appsIcon), appsLabel, onApps)
    private val browser = widgets.icon(
        ReverbIconDrawable(ReverbIcon.Browser, theme.density.density, theme.palette.muted),
        browserLabel, onBrowser)
    private val navigation = NativeMergedActionLayout(context, listOf(browser, apps), theme.palette)
    private val integrations = widgets.icon(context.getDrawable(integrationsIcon), integrationsLabel, ::openIntegrations)
    private val settings = widgets.icon(ReverbIconDrawable(ReverbIcon.Settings, theme.density.density, theme.palette.muted),
        settingsLabel, onSettings)
    private val actions = NativeMergedActionLayout(context, listOf(integrations, settings), theme.palette)
    private var about: ReverbAboutDialog? = null
    private var returnAboutFocus: (() -> Unit)? = null

    init {
        tag = "control-product-header"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        bar.bind(theme, center = badge)
        addView(theme.compactProductHeader(bar, navigation, actions))
    }

    fun showApps(enabled: Boolean) {
        apps.visibility = if (enabled) VISIBLE else GONE
    }

    fun showBrowser(available: Boolean) {
        browser.visibility = if (available) VISIBLE else GONE
    }

    fun openAbout(): Boolean {
        if (about != null) return true
        val anchor = bar.descendants.filterIsInstance<ReverbToolbarContentActionView>().singleOrNull() ?: return false
        if (!anchor.isShown || !anchor.hasWindowFocus()) return false
        returnAboutFocus = null
        val accessibilityFocused = anchor.isAccessibilityFocused
        var candidate: ReverbAboutDialog? = null
        val dialog = aboutDialog(anchor, identity) {
            val opened = candidate
            if (opened != null && about === opened) {
                about = null
                returnAboutFocus = {
                    if (anchor.isAttachedToWindow && anchor.isShown && anchor.isEnabled) {
                        if (accessibilityFocused) anchor.performAccessibilityAction(
                            AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
                        else anchor.requestFocus()
                    }
                }
                opened.dismiss()
                restoreAboutFocus()
            }
        }
        candidate = dialog
        about = dialog
        return try {
            dialog.window?.decorView?.apply {
                filterTouchesWhenObscured = true
                doOnAttach { decor -> decor.doOnDetach { if (about === dialog) about = null } }
            }
            dialog.show()
            true
        } catch (_: android.view.WindowManager.BadTokenException) {
            closeAbout()
            false
        }
    }

    fun closeAbout() {
        returnAboutFocus = null
        val dialog = about
        about = null
        dialog?.dismiss()
    }

    private fun restoreAboutFocus() {
        if (!hasWindowFocus()) return
        val restore = returnAboutFocus
        returnAboutFocus = null
        restore?.invoke()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) restoreAboutFocus()
    }

    override fun onDetachedFromWindow() {
        closeAbout()
        super.onDetachedFromWindow()
    }

    fun requestSettingsFocus() = settings.requestFocus()
    private fun openIntegrations() {
        onIntegrations(integrations.isAccessibilityFocused)
    }

    fun restoreIntegrationsFocus(accessibilityFocused: Boolean) {
        if (accessibilityFocused) {
            integrations.doOnPreDraw { target ->
                if (target.isShown && target.isEnabled && target.hasWindowFocus()) {
                    target.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
                }
            }
        } else if (!isInTouchMode) {
            integrations.requestFocus()
        }
    }
}

fun ReverbTheme.sectionHeader(context: Context, label: String, back: View): View {
    val title = paragraph(context, label, appearance.toolbars.centeredTitleRole).apply { isAccessibilityHeading = true }
    return ReverbTitledTopBarLayout(context, density.density, palette, back, title,
        View(context).apply { visibility = View.INVISIBLE })
}
