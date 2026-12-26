# Desktop bindings

NativeScreenSpacing and MaterialRoundedPaths remain authoritative. Export
during development or packaging. Neither desktop target needs a Kotlin runtime.
Use the 24-unit Close path with a winding fill and the current foreground or
destructive action color. Cache geometry only. In Qt, pass the current widget
palette brush to QPainter::fillPath in paintEvent. Qt handles device scaling.
Use smallthingz::closePath() in Qt. The SmallThingz alias supports existing WM callers.
Distribute LICENSE.txt with the bindings.

From this repository with mywm alongside it, check both consumers with

```sh
tmp=$(mktemp -d)
python3 scripts/export_desktop.py qt > "$tmp/shared.hpp"
c++ -std=c++17 -I"$tmp" tests/desktop_close.cpp $(pkg-config --cflags --libs Qt6Gui) -o "$tmp/check"
"$tmp/check"
python3 scripts/export_desktop.py rust | cmp - ../mywm/src/ui/shared.rs
```

The exporter supports only the current single winding contour and literal
spacing values. Review the exporter when the Kotlin representation changes.
