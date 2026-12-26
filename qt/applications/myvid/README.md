# MyVid Qt presentation module

MIT UI-only headers extracted from MyVid without changing frost alpha/geometry,
tooltip owner callback, icon glyphs, fixed-width timeline clock/track geometry
or shaped subtitle outline. See LICENSE.txt.

* frost_chrome.hpp: app-specific translucent chrome/rows/hints. The callback
  receives only widget geometry; renderer/blur ownership stays in MyVid.
* transport_controls.hpp: pure transport buttons, clock and track geometry.
* timeline_paint.hpp: pure painter with typed duration/displayed position and
  read-only retained range data, no copies of range storage. The actual Timeline
  QSlider model adapter, seek logic and timer/C ABI remain in the app.
* application_styles.hpp: exact app/frost popup Qt stylesheet strings. Popup
  parent/ownership/position/visibility/filter wiring and GL blur stay with owner.
* subtitle_label.hpp: Qt text shaping/outline widget, no credential/search or
  media data source.

Use the interface target SmallThingz::MyVidChrome (Qt Widgets) or the module's
include directory from qmake. The shared Qt tree exposes the target automatically.
Link it explicitly to use the headers. Standalone Qt builds with BUILD_TESTING
run the module tests offscreen at scale factors 1 and 2, with exact stylesheet
hashes and 288 explicit timeline image parity cases (old reference vs shared
paint, HiDPI, RTL, tiny tracks, hover/drag/preview and retained/stale ranges). No
renderer, player controller, native memory, Rust, network or secrets belong here.
