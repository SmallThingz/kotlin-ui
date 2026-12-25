package smallthingz.ui.email

import smallthingz.ui.R

import smallthingz.ui.components.NativeToolbarStyle
import smallthingz.ui.graphics.NoiseDrawable
import android.view.View
import android.content.Context
import smallthingz.ui.components.NativeColorScheme
import smallthingz.ui.components.NativeUiAppearance
import smallthingz.ui.text.font.FontFamily
import smallthingz.ui.text.font.createFontFamilyResolver
import smallthingz.ui.unit.Density

/** Immutable appearance and current metrics for one app-themed window's retained native content. */
class ReverbUiEnvironment internal constructor(
    val appearance: NativeUiAppearance,
    val colors: NativeColorScheme,
    val textDensity: Density,
    val fontResolver: FontFamily.Resolver,
    val darkTheme: Boolean,
)

/**
 * Resolves the Reverb appearance from the actual app-themed Activity or sheet window context.
 * The window's explicit light/dark choice selects the native scheme's mode.
 * System dynamic colors and fallback roles remain owned by the native library.
 *
 * Keep the appearance and controls for their logical owner's lifetime. On palette changes,
 * resolve a new environment and bind its colors to the existing controls without replacing
 * editors, drafts, selection or open sheets. On font/display changes, also use the new
 * [ReverbUiEnvironment.textDensity] and [ReverbUiEnvironment.fontResolver] in supported
 * typography bindings. The window's real font scale is preserved.
 */
fun Context.reverbUiEnvironment(): ReverbUiEnvironment {
    val darkTheme = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
    val colors = NativeUiAppearance.Default.resolveColorScheme(this, darkTheme)
    return ReverbUiEnvironment(
        appearance = NativeUiAppearance.Default,
        colors = colors,
        textDensity = Density(this),
        fontResolver = createFontFamilyResolver(this),
        darkTheme = darkTheme,
    )
}


fun Context.nativeBackIcon() = checkNotNull(getDrawable(R.drawable.ic_arrow_back)).mutate()
fun Context.nativeColorScheme() = NativeUiAppearance.Default.resolveColorScheme(this, resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES)
