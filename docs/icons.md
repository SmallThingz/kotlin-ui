# Shared icons

Use `smallthingz.ui.icons.MaterialRoundedIcon` for common actions across library
applications. This is the existing, pinned **AndroidX Material Rounded 1.7.8**
subset, with upstream names (`ContentCopy`, `FormatListBulleted`, `GraphicEq`,
`Devices`, etc.). It is not a new drawing style or the complete extended pack.

```kotlin
val icon = MaterialRoundedIconDrawable(
    MaterialRoundedIcon.ContentCopy,
    context.resources.displayMetrics.density,
    contentColor,
)
// Retain the drawable; update its tint and bounds when the host binds/layouts.
icon.setTint(nextContentColor)
```

Library components own icon choice and presentation. Apps supply semantic actions,
labels and state. The host owns accessibility descriptions, padding, touch targets
and drawable layout direction. Only `ArrowBack`, `FormatListBulleted` and `Undo`
automatically mirror in RTL. All common glyphs use a 24 × 24 viewport.

`MaterialRoundedIcon.mask` shares lazy immutable geometry. `MaterialRoundedIconDrawable`
uses the existing `CachedPathIconDrawable` ALPHA_8 cache and SrcIn tint contract;
retain one drawable per host rather than sharing a mutable drawable across Views.
No Compose/icon-extended runtime dependency or runtime SVG parser is needed.
`NativeThemeIconDrawable` and the shared dropdown use this same set. Email uses
shared controls; it does not own a competing glyph set.

`ReverbIcon` and `ReverbIconDrawable` remain compatibility/semantic adapters in
`smallthingz.ui.reverb`. Standard entries delegate to the same common masks. The
Library/Incidents morph receives private copies of the common paths. Existing app
typealiases remain valid. Prefer upstream names in new common components rather
than introducing Reverb names as the standard API.

The credential Reveal action uses `MaterialRoundedIcon.Visibility` /
`VisibilityOff`. Its revealed Boolean
chooses the glyph; the localized Show/Hide label remains an accessibility
description. Both use AndroidX Material Rounded 1.7.8.

## Provenance and exceptions

- Material Rounded paths retain the Android Open Source Project notice in
  `MaterialRoundedPaths.kt`. Use the same upstream pack for additional glyphs.
- Reverb's OneShot and ExportRange glyphs retain GPL-3.0. Browser uses Google's
  filled Language glyph. The Android regression compares its direct path with
  the original parser input. See [sources and licenses](provenance.md).
- GitHub is the retained GitHub mark from the Reverb baseline, not a Material
  glyph or a new artwork/license claim. Reverb's canonical mark is
  `applications/reverb/src/main/brand/reverb.svg`. Brand and service marks retain their identity.
- `NativeTileIcon` owns the existing custom amount/unit tile composition. The app's
  `QuickSaveTileIcon` supplies domain state and delegates rendering to it.
- Reverb owns its platform drawables for GitHub, Quick Settings tiles and
  notifications under the app's original resource IDs.

Use the common Material glyphs for shared UI. Keep application-specific platform
artwork in its consuming app. The library and app icon ownership tests verify
their respective drawing inputs.
