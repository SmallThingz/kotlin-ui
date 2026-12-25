# myvow Android UI

The library compiles the shared Vow controls in `src/main/kotlin`.
The myvow application adds `host/src/main/java`, `host/src/main/res` and
`host/src/test/java` to its own Android source sets. This keeps activity
and screen access to internal service types scoped to myvow.

Edit the adaptive icon in `host/src/main/res/drawable/ic_launcher_foreground.xml`.
The profile and waves use Material system colors on Android 12 and later,
with white defaults. Android 13 launchers can tint the monochrome layer.
