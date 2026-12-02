// Generated from native-ui/applications/reverb/src/main/brand/reverb.svg; run scripts/generate_brand_assets.py. Do not edit.
package smallthingz.ui.reverb

import android.content.Context
import android.graphics.Path
import smallthingz.ui.R
import smallthingz.ui.components.NativeLayeredMarkArt
import smallthingz.ui.components.NativeLayeredMarkPalette
import smallthingz.ui.components.NativeLayeredMarkStroke
import smallthingz.ui.components.NativeLayeredMarkView
import smallthingz.ui.components.nativeLayeredMarkBounds

/** Canonical Reverb artwork in the retained native renderer; palette ownership stays in this library. */
class ReverbBrandMarkView(context: Context, description: CharSequence? = null) :
    NativeLayeredMarkView(context, description, reverbBrandArt, ::readReverbBrandPalette) {
    init { bindDefaultReverbBrandSurface() }
}

private const val BRAND_SIZE_DP = 108f

private val reverbBrandArt = NativeLayeredMarkArt(
    sizeDp = BRAND_SIZE_DP,
    viewport = 512f,
    strokeWidth = 26f,
    originX = 28.5f,
    paths = listOf(
        Path().apply {
            moveTo(127.686f, 358f)
            lineTo(156.357f, 154f)
            lineTo(222.357f, 154f)
            cubicTo(272.357f, 154f, 301.859f, 186f, 295.676f, 230f)
            cubicTo(289.492f, 274f, 250.995f, 306f, 200.995f, 306f)
            lineTo(134.995f, 306f)
        },
        Path().apply {
            moveTo(196.995f, 306f)
            lineTo(281.686f, 358f)
        },
    ),
    layers = listOf(
        NativeLayeredMarkStroke(56f, 0.16f, accent = true),
        NativeLayeredMarkStroke(28f, 0.34f, accent = true),
        NativeLayeredMarkStroke(0f, 1f, accent = false),
    ),
)

fun readReverbBrandPalette(context: Context): NativeLayeredMarkPalette = NativeLayeredMarkPalette(
    context.resources.getColor(R.color.reverb_brand_background, context.theme),
    context.resources.getColor(R.color.reverb_brand_accent, context.theme),
    context.resources.getColor(R.color.reverb_brand_main, context.theme),
)

fun reverbBrandFillBounds(density: Float, width: Int, height: Int) = nativeLayeredMarkBounds(BRAND_SIZE_DP, density, width, height)
