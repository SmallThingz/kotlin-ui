# Central

The native-ui application source set includes this panel automatically. Mount
`CentralPanel(context, ControlTheme.resolve(context, dark), ::handle).view` in a
bounded window. Retain the panel, bind immutable snapshots on the UI thread,
and close on disposal. Recreate on configuration changes. Stable IDs preserve controls
through status updates and reordering. Use a fresh attempt ID for every pairing.

Supply only verified owned peers, stable unique IDs, safe display names and
localized status text. Pass BetterMail as a SyncApp and append future apps.
Set canChange from host policy. Publish busy with a progress notice during work.
RequestUnlink opens Review.Unlink via the host. Only Revoke requests removal.
StartPairing asks the host for a fresh Review.Pair. Clear it on expiry or
cancellation. Validate ownership, attempt freshness, both confirmations and
permissions in the backend on every action. Never log reviews or supply secrets.
The panel does no discovery, storage, authentication or network work.

Run `./gradlew testDebugUnitTest --tests 'smallthingz.ui.central.CentralPanelTest'`
with the repository toolchain. The fake host uses synthetic data only.
