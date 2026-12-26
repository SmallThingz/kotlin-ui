# Control

The shared Android library includes applications/control through its existing
source sets. Use the same library dependency as for SettingsSection.

Create ControlChrome and ControlDownloads on the UI thread with the current
window context and resolved color scheme. Give chrome an inset-safe viewport.
The host owns the content view and download list. Close both controls on view
destruction. For rotation or theme changes, save downloads.anchor() first,
recreate with the new configuration, pass the anchor as restored, then bind
the latest host state. Keep command IDs stable and unique. Use a new notice
ID for each undo opportunity and validate it before acting. Supply localized,
nonempty labels, including the address action and undo label.

For a fixed menu, pass the menu action separately from the scrollable
navigation commands. Both use the same ControlHost.action callback.

```kotlin
chrome.bind(
    edge = AddressEdge.Bottom,
    addressLabel = addressLabel,
    commands = navigationActions,
    notice = currentNotice,
    overflow = menuAction,
)
```

The menu ID must be distinct from the navigation IDs. Use a short localized
label. The four-argument bind remains available for a strip without a fixed
menu. The entire address row starts editing. Long labels truncate visually
while retaining the complete accessibility text.

Keep the selected edge, pending notice and expiry deadline in the host across
rotation. Rebind them after recreation without restarting the deadline.
Horizontal swipes in either direction dismiss the notice. Tapping its row
requests Undo. Clear the matching notice on dismissal or successful Undo.
The chrome hides a dismissed notice immediately, even when a refresh repeats
the same ID before the host acknowledges dismissal.
