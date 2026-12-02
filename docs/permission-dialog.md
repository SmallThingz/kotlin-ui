# Permission dialog

NativePermissionDialog is a single-presentation native window. Supply the window's resolved `ControlTheme`,
requesting-app icon/name, concise request, optional retained scope View, localized action
labels and callbacks. The theme's appearance supplies typography and action recipes.
`NativePermissionDialogRecipe` owns sizing. Authorization, caller identity validation,
scope choice, token lifetime and persistent storage belong to the consumer.

The structure follows Shizuku's official permission prompt at
[b844bc4](https://github.com/RikkaApps/Shizuku/tree/b844bc491f1790c72328e1a8e5b2349f8978f0ea):
[confirmation_dialog.xml](https://github.com/RikkaApps/Shizuku/blob/b844bc491f1790c72328e1a8e5b2349f8978f0ea/manager/src/main/res/layout/confirmation_dialog.xml),
[button styles](https://github.com/RikkaApps/Shizuku/blob/b844bc491f1790c72328e1a8e5b2349f8978f0ea/manager/src/main/res/values/styles.xml),
and [permission activity](https://github.com/RikkaApps/Shizuku/blob/b844bc491f1790c72328e1a8e5b2349f8978f0ea/manager/src/main/java/moe/shizuku/manager/authorization/RequestPermissionActivity.kt).
The centered presentation of the requesting app’s icon and label also draws on the [Dhizuku request activity](https://github.com/iamr0s/Dhizuku/blob/bb933067e8b8510d01d4f6bbf4abe55b11139450/app/src/main/java/com/rosan/dhizuku/ui/activity/RequestPermissionActivity.kt).
It uses a centered request and vertically joined, equally toned Allow/Deny actions with
56dp minimum height. A compact icon/name identity row and optional scope body are explicit
consumer requirements. The panel uses the
[shared modal fill](appearance-controls.md#shared-modal-surfaces) and outlines
its rounded perimeter in the palette's border color. Both actions use
`primary` and `onPrimary`. Consumer-owned scope selections should use
`primary` for their selected accent.

Actions enter busy state before invoking the consumer once. Clear busy only for a deliberate
retry or terminal error. setAllowEnabled(false) survives busy transitions. Optional
setProgress and setError accept localized text. The supplied scope body remains caller-owned:
disable its choices while saving. Capture the request token and scope before asynchronous
work; update only the presentation that initiated that work.

Back or a matched, unhandled Escape cancels when idle. Outside taps do not discard the
request. Programmatic dismiss is silent, including Activity recreation. Cancellation is
synchronous and once-only; create a new instance for another presentation. Host FLAG_SECURE
is sampled immediately before the window is shown. If presentation fails, the exception is propagated
and the instance is retired silently. Obscured or partially obscured pointer streams are rejected until a fresh DOWN.

The window appearance selects `appearance.modals.permissionDialog`. Its optional grain seed, native
window theme, dim amount and animations are selected at construction. The color scheme belongs
to this presentation.

Content scrolls independently of actions; exceptionally short windows also scroll the action
area so large labels remain reachable. Native action keyboard/accessibility behavior is retained.

Compile the attached physical-device fixtures with compileDebugAndroidTestKotlin. Run
NativePermissionDialogIntegrationTest only on a coordinated actual Android device.
A compile pass is not rendered, IME, TalkBack, OEM, or physical input qualification.

## Usage

```kotlin
lateinit var prompt: NativePermissionDialog
prompt = NativePermissionDialog(
    activity = this,
    theme = windowTheme,
    icon = requesterIcon,
    appName = requesterLabel,
    summary = requestSummary,
    denyLabel = denyLabel,
    allowLabel = allowLabel,
    scopeBody = selector,
    onDeny = {
        declineRequest()
        prompt.dismiss()
    },
    onAllow = {
        val selected = readScope()
        prompt.setError(null)
        prompt.setBusy(true)
        submitDecision(selected) { errorMessage, canRetry -> // Caller delivers these on the main thread.
            if (errorMessage == null) {
                prompt.dismiss()
            } else {
                prompt.setAllowEnabled(canRetry)
                prompt.setBusy(false)
                prompt.setError(errorMessage)
            }
        }
    },
    onCancel = { abandonRequest() },
)
prompt.show()
```

## App-to-app access

`createNativeAppAccessPermissionDialog` in `smallthingz.ui.components` accepts the same Activity,
`ControlTheme`, localized question (`summary`), decision labels and callbacks, with `requester` and
`recipient` supplied as `NativePermissionAppIdentity(icon, name, packageName)`. Resolve both identities
in the caller; the component neither discovers applications nor determines authorization scope.

The normal content is two icons and wrapping package identifiers separated by a directional arrow,
then the single caller-supplied question. App names are available to accessibility and belong in that
question, without repeated visible labels. The arrow follows the presentation direction; package
identifiers remain LTR. This entry point uses the host's available width minus shared window insets,
without the legacy 360 dp cap. Allow and Deny each occupy a full content-width row in a vertical group.
It returns the same `NativePermissionDialog`, retaining its focus, busy, cancellation, error and
retirement semantics. Existing constructors and their layouts are unchanged. Use `showAtBottom()`
for a bottom presentation, as with the existing API.

## Host regression tests

Run the Robolectric suite from the standalone library root. It models window focus and checks layout, busy state, input and cancellation. Use `NativePermissionDialogIntegrationTest` on a device to check physical focus, IME geometry, OEM window placement and spoken TalkBack behavior.

```sh
./gradlew testDebugUnitTest \
  --tests smallthingz.ui.components.NativePermissionDialogTest
```

Optionally pass `-DnativePermissionDialog.renderDir=/absolute/output/directory` to that invocation.
The native-graphics app-access tests write wide, phone-width and compact large-font RTL PNGs there,
alongside their geometry assertions. They render the real shared view tree with placeholder icons;
these are host fixtures, not physical-device evidence. No image files are committed.

## Request content

`NativeRequestContent` renders the title and body of a host request using native typography. Pass an unparented footer containing the host actions. An optional header can show trusted source identity and dismiss controls. The request body scrolls independently of the footer, and the footer can scroll if a short window cannot fit its actions.

```kotlin
val content = NativeRequestContent(
    context, colors, requestTitle, requestBody,
    footer = approvalActions,
    header = trustedSourceHeader,
    hint = replyHint,
    appearance = appearance,
    dispose = { actionBindings.close() },
)
```

Mount `content.view` within the host's existing window or themed surface. The host owns window insets, action labels and semantics, request lifecycle, and authorization. Title and body are literal text with limits of 120 and 4,000 Unicode scalar values. The header and hint are host-owned content.

Call `close()` on the main thread when the host retires this presentation. It detaches the slots and calls the supplied cleanup once. Cleanup should close the host's button input bindings without producing a user response. The adapter has no request IDs, tokens, transport, or stored values.
