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
