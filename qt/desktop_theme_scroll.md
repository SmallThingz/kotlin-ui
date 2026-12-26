# Header-only desktop theme and thin scroll style

These Qt Widgets components were moved from MyVid (MIT; see
`licenses/MyVid-MIT.txt`). They are opt-in, not global defaults for every
application. Existing `Surface` roles and `compact()` remain unchanged.

* `smallthingz::DesktopTheme` follows the native Qt palette and icon theme.
  Explicit KDE icon preference and standalone MyWM palette fallback retain
  the original event-driven behavior. `DesktopThemeOptions` lets a caller
  opt into additional named local popup stylesheet refresh on an actual
  palette/font change; it does not impose MyVid-specific widget names.
  Construct after QApplication; call `trackStyles()` once after initial
  application stylesheet setup.
* `smallthingz::ThinScrollStyle` uses native scrollbar input and hit
  semantics with six-logical-pixel glossy palette-derived paint. Install
  explicitly using `installThinScrollStyle(app)` or opt into the proxy;
  ordinary native views need not use it. Do not stack it blindly with a
  per-widget unrelated proxy.
* MyVid's existing frosted overlays remain app-specific: its active media
  pixels, alpha values, GL paths and native renderer are not changed by this
  shared theme/scroll extraction.

The theme_scroll target is a separate offscreen CTest target. It exercises exact
thumb geometry/live palette and production ThemeChange dispatch when one
handler synchronously destroys itself and a later recipient. It requires no
video or devices.
