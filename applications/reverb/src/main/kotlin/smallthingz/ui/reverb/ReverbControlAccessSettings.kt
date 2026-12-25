package smallthingz.ui.reverb

import android.content.Context
import android.view.View
import androidx.annotation.DrawableRes

/** Localized host route identity/resources only. The library owns access screen topology. */
data class ReverbControlAccessPage<K : Any>(
    val key: K,
    val title: String,
    val backLabel: String,
    @DrawableRes val icon: Int,
    val actionId: String,
    val showInOverview: Boolean = true,
)

/** The actual retained settings header/link and grouped browser/app/sync presentation.
 * Controller chooses which page is visible and owns every access/write/navigation callback. */
class ReverbControlAccessSettings<K : Any>(
    private val context: Context,
    theme: ReverbTheme,
    private val sections: ReverbControlScreenSections,
    themeSelector: View,
    pages: List<ReverbControlAccessPage<K>>,
    @DrawableRes backIcon: Int,
    onBack: () -> Unit,
    onOpen: (K) -> Unit,
) {
    private val widgets = ReverbApplicationWidgets(context, theme)
    private val pageTitles = pages.associate { it.key to it.title }
    val headers: Map<K, View>
    val links: Map<K, ReverbBrowserPanelSettingRow>
    val overview = ReverbColumn(context)

    init {
        require(pageTitles.size == pages.size)
        val headerViews = linkedMapOf<K, View>()
        val linkRows = linkedMapOf<K, ReverbBrowserPanelSettingRow>()
        for (page in pages) {
            val title = theme.paragraph(context, page.title, theme.appearance.toolbars.centeredTitleRole).apply {
                isAccessibilityHeading = true
            }
            val back = widgets.toolbarIcon(requireNotNull(context.getDrawable(backIcon)), page.backLabel, onBack)
            headerViews[page.key] = ReverbTitledTopBarLayout(context, theme.density.density, theme.palette,
                back, title, View(context).apply { visibility = View.INVISIBLE })
            if (page.showInOverview) {
                linkRows[page.key] = ReverbBrowserPanelSettingRow(context, theme,
                    ReverbBrowserPanelSetting(page.title, icon = context.getDrawable(page.icon),
                        actionId = page.actionId)) { onOpen(page.key) }
            }
        }
        headers = headerViews.toMap()
        links = linkRows.toMap()
        overview.addView(themeSelector)
        overview.addView(sections.targets(links.values.map { it.view }))
    }

    private fun page(key: K, rows: List<View>) = sections.targets(rows).apply {
        accessibilityPaneTitle = pageTitles.getValue(key)
    }

    /** Explicit field slots determine stable order; host retains row handles and all bindings. */
    fun browser(key: K, search: View, blockAds: View, popups: View, cookies: View, javascript: View,
        filterInterval: View, defaultApp: View, credentials: View, scripts: View, shortcut: View): View =
        page(key, listOf(search, blockAds, popups, cookies, javascript, filterInterval,
            defaultApp, credentials, scripts, shortcut))

    fun apps(key: K, localApps: View, permissions: View): View = page(key, listOf(localApps, permissions))

    /** Sync's independent retained content is supplied lazily by the host. */
    fun sync(key: K) = ReverbColumn(context).apply { accessibilityPaneTitle = pageTitles.getValue(key) }
}
