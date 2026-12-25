package smallthingz.ui.gallery

import android.content.Context
import android.graphics.drawable.Drawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RotateDrawable
import smallthingz.ui.components.NativeChoiceColor
import smallthingz.ui.components.NativeActionSheetStyle
import smallthingz.ui.components.NativeTextRole
import smallthingz.ui.components.NativeColorScheme
import smallthingz.ui.components.NativeDarkSurfacePreset
import smallthingz.ui.components.NativeGrainPreset
import smallthingz.ui.components.NativeTextStyle
import smallthingz.ui.components.NativeSurfaceStyle
import smallthingz.ui.components.NativeMaterialButtonStyle
import smallthingz.ui.components.nativeTextStyle
import smallthingz.ui.components.srgbColorWithAlpha
import smallthingz.ui.controls.ControlPalette
import smallthingz.ui.graphics.NoiseDrawable
import smallthingz.ui.reverb.ReverbDesign
import smallthingz.ui.reverb.reverbActionSheetStyle
import smallthingz.ui.text.NativeTypography
import smallthingz.ui.text.font.FontFamily
import smallthingz.ui.unit.Density
import smallthingz.ui.text.NativeTypographyRole

/** Gallery uses the shared appearance; product marks and content remain Gallery-owned. */
object GalleryDesign {
    val appearance = ReverbDesign.appearance

    /** Media-led library pages keep the shared fill and drawable, without backdrop grain. */
    fun libraryBackground(palette: NativeColorScheme): NoiseDrawable =
        NoiseDrawable(palette.background, appearance.backdrops.pageGrainSeed, 0f)

    /** Rebind the same drawable without replacing its bounds, callback or route owner. */
    fun bindLibraryBackground(drawable: NoiseDrawable, palette: NativeColorScheme) {
        drawable.setBackgroundColor(palette.background)
        drawable.setNoiseIntensity(0f)
        drawable.setGrainSeed(appearance.backdrops.pageGrainSeed)
    }

    /** Secondary viewer browsing keeps the existing compact native target in every pose.
     * This metric does not opt the primary action row into icon-only presentation.
     */
    val viewerFilmstripHeightDp = appearance.toolbars.action.minimumTargetDp.coerceAtLeast(48f)

    /** Secondary browsing uses the existing rounded right-chevron asset, not the header Back arrow.
     * Pass a fresh, unowned drawable per button; its tint, state and RTL mirroring stay host-owned.
     * Quietness comes from the shaftless glyph, without fading ink or changing the 48dp target.
     */
    fun viewerSequenceIcon(rightChevron: Drawable, next: Boolean): Drawable =
        if (next) rightChevron else RotateDrawable().apply {
            drawable = rightChevron
            fromDegrees = 180f
            toDegrees = 180f
            level = 10_000
        }

    /** Quieter destination paint, derived from the incoming page palette on every bind.
     * Replace selection alpha (143/255); keep shared ink, focus and all target geometry.
     */
    fun navigationPalette(palette: ControlPalette): ControlPalette =
        palette.copy(selection = srgbColorWithAlpha(palette.selection, .56f))

    /** Media tiles keep a subdued token-derived seam; keyboard focus remains fully opaque.
     * The caller supplies selection fill and omits the resting seam for selected tiles.
     * This recipe is bound with retained cells, never evaluated from their drawing path.
     */
    fun libraryGridTileSurface(fill: Int, restingOutline: Int?, focusOutline: Int): NativeSurfaceStyle =
        NativeSurfaceStyle(fill, cornerRadiusDp = 0f,
            outlineColor = restingOutline?.let { srgbColorWithAlpha(it, (it ushr 24) / 255f * .5f) },
            outlineWidthDp = 1f, focusOutlineColor = focusOutline, focusOutlineWidthDp = 2f)

    /** Browse headings show the date alone; selection reveals the total and caller-owned status.
     * Spoken plural counts and heading/input semantics remain with the route's resource owner.
     */
    fun libraryDateHeading(date: String, itemCount: Int, selectionStatus: String?, mutedInk: Int): CharSequence {
        if (selectionStatus == null) return date
        val count = itemCount.toString()
        val countStart = date.length + 4
        return SpannableString("$date    $count" + if (selectionStatus.isNotEmpty()) "    $selectionStatus" else "").apply {
            setSpan(ForegroundColorSpan(mutedInk), countStart, countStart + count.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    val actionTextStyle = appearance.typography[NativeTypographyRole.LABEL_LARGE]
    val libraryHeadingTextStyle = appearance.typography[NativeTypographyRole.TITLE_MEDIUM]
    val libraryHeadingButtonStyle = NativeMaterialButtonStyle(
        horizontalPaddingDp = appearance.toolbars.centeredPaddingDp.toInt(),
        verticalPaddingDp = 2, minimumWidthDp = 48, minimumHeightDp = 48,
        iconSizeDp = appearance.toolbars.leadingTitleGlyphDp.toInt(),
        iconGapDp = appearance.toolbars.leadingTitleGapDp.toInt(),
    )
    val libraryActionButtonStyle = NativeMaterialButtonStyle(
        horizontalPaddingDp = 0, verticalPaddingDp = 0,
        minimumWidthDp = 48, minimumHeightDp = 48,
        iconSizeDp = 20,
        radiusDp = appearance.toolbars.action.radiusDp, showLabel = false,
    )
    /** A menu cue distinguishes the editor's tool chooser from a direct adjustment action. */
    val editorToolMenuButtonStyle = libraryActionButtonStyle.copy(
        iconSizeDp = libraryActionButtonStyle.iconSizeDp + 18,
    )

    /** Fresh vector drawables keep shared button tint/state and native relative RTL bounds. */
    fun editorToolMenuIcon(context: Context, tools: Drawable, arrow: Drawable): Drawable {
        val density = context.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density + .5f).toInt()
        val size = editorToolMenuButtonStyle.iconSizeDp
        val toolSize = libraryActionButtonStyle.iconSizeDp
        val arrowSize = size - toolSize
        return LayerDrawable(arrayOf(tools, arrow)).apply {
            paddingMode = LayerDrawable.PADDING_MODE_STACK
            setLayerInsetRelative(0, 0, px((size - toolSize) / 2), px(arrowSize), px((size - toolSize) / 2))
            setLayerInsetRelative(1, px(toolSize), px((size - arrowSize) / 2), 0, px((size - arrowSize) / 2))
        }
    }
    /** Secondary library tools retain the existing labelled 48dp targets. */
    val libraryUtilityActionRecipe = appearance.buttons.neutralText.copy(
        surface = NativeMaterialButtonStyle(horizontalPaddingDp = 6, minimumWidthDp = 48,
            minimumHeightDp = 48, iconSizeDp = 20, iconGapDp = 6, showLabel = true),
        labelStyle = appearance.typography[NativeTypographyRole.LABEL_MEDIUM],
    )
    val dialogChoiceTextStyle = appearance.typography[appearance.modals.floating.titleRole]
    val settingsTitleTextStyle = NativeTypography(mapOf(
        NativeTypographyRole.TITLE_MEDIUM to appearance.settingsSelectors.sectionTitle,
    )).nativeTextStyle(NativeTypographyRole.TITLE_MEDIUM)
    val settingsChoiceStyle = appearance.settingsSelectors.segmented.choiceStyle
    // Keep Gallery's existing full-height choice targets while sharing the complete selector.
    val settingsSelectorStyle = appearance.settingsSelectors.let { settings ->
        settings.copy(segmented = settings.segmented.copy(
            choiceStyle = settings.segmented.choiceStyle.copy(
                minHeightDp = maxOf(settings.segmented.choiceStyle.minHeightDp,
                    appearance.toolbars.action.minimumTargetDp),
                focusedSelectedOutline = NativeChoiceColor(NativeTextRole.ON_ACCENT),
            ),
        ))
    }
    val settingsGroup = appearance.groupSurfaces.settingsGroup

    /** Gallery settings sheets share the flat library backdrop and common modal geometry. */
    fun settingsSheetStyle(density: Density, resolver: FontFamily.Resolver, colors: NativeColorScheme): NativeActionSheetStyle =
        quietSheetStyle(density, resolver, colors).let {
            it.copy(recipe = it.recipe.copy(actionsGapDp = 0f))
        }

    /** Quiet editor backdrop with the common recipe's footer and action spacing intact. */
    fun editorSheetStyle(density: Density, resolver: FontFamily.Resolver, colors: NativeColorScheme): NativeActionSheetStyle =
        quietSheetStyle(density, resolver, colors)

    private fun quietSheetStyle(density: Density, resolver: FontFamily.Resolver, colors: NativeColorScheme): NativeActionSheetStyle {
        val surface = when (val current = colors.surfacePreset) {
            is NativeDarkSurfacePreset -> current.copy(backgroundGrain = 0f)
            is NativeGrainPreset -> current.copy(backgroundGrain = 0f)
            null -> NativeGrainPreset(backgroundGrain = 0f, foregroundGrain = 0f)
        }
        val sheetColors = colors.copy(surfacePreset = surface)
        return reverbActionSheetStyle(ReverbDesign.windowTheme(density, resolver, sheetColors))
    }

    fun palette(context: Context, dark: Boolean): NativeColorScheme =
        appearance.resolveColorScheme(context, dark)

    private val textStyles = NativeTypographyRole.entries.map { appearance.typography.nativeTextStyle(it) }

    /** Framework text adapters retain the shared role's SP units, leading and font settings. */
    fun textStyle(role: NativeTypographyRole): NativeTextStyle = textStyles[role.ordinal]
}
