# Sources and licenses

The library originated in the `native-ui` directory of [Reverb](https://github.com/SmallThingz/reverb/tree/16f220f9cd24f925513f915350abc56ec8c4a93c/native-ui). First-party library code uses the [Apache License 2.0](../LICENSE.txt).

- AndroidX Compose UI, UI Text, Foundation and Animation 1.11.2 supplied text, gesture, motion and window behavior and localized platform resources. The adaptations retain Android Open Source Project notices. The Hindi empty-state translation was corrected to `खाली`, and delayed tween velocity uses the delay-adjusted timeline.
- AndroidX Material3 1.4.0 supplied floating-sheet styles, the API 30 cutout value, localized sheet strings and field outline behavior. Sheet resource identifiers were renamed. These AndroidX adaptations use Apache-2.0.
- Rounded icon paths come from AndroidX Material Icons Core and Extended 1.7.8 under Apache-2.0. The Browser glyph uses Google's Apache-2.0 [filled Language path](https://github.com/google/material-design-icons/blob/10ecc14790612ca8fd164e3f4ffe9c16fc50d5b7/src/action/language/materialicons/24px.svg).
- Reverb's OneShot and ExportRange artwork retains its [GPL-3.0 license](../applications/reverb/docs/provenance/GPL-3.0.txt). The GitHub mark and Reverb brand artwork retain their respective identities.

The shared [NativeSourceRecyclerView](../src/main/kotlin/smallthingz/ui/scroll/NativeSourceRecyclerView.kt) retains an Apache-2.0 notice for its AndroidX portions and a [GPL-3.0 notice](../applications/reverb/docs/provenance/GPL-3.0.txt) for its Reverb integration.
