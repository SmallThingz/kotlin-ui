# MyTerm Qt frontend

MIT, from ItsMeSamey/MyTerm 937191aad7524207853e4f7981e5e133e4ca741f.
Include qt/widgets.pri and this directory's myterm.pri from the app project.
The app provides myterm.h, myterm_ui.h and the Rust static
library. The renderer fragments compile inside the frontend translation unit
to preserve access to private pane state. Keep the optional Qt Wayland helper
on its existing private ABI gate. Run MyTerm's tests against the paired app.
