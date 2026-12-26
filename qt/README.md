# SmallThingz Widgets

With Qt 6 Widgets and C++17, add the checked-out [ui](https://github.com/SmallThingz/ui) source to a CMake application.

```cmake
add_subdirectory(vendor/ui/qt)
target_link_libraries(my_app PRIVATE SmallThingz::Widgets)
```

Include `<smallthingz/widgets.hpp>` and use the `smallthingz` namespace.
See [showcase.cpp](showcase.cpp) for a menu and scrolling list.

- Use `Panel` for content, side panels or chrome. It paints from its current palette. Its box layout uses a quarter of the font height for gaps and margins.
- Use `IconButton` with a translated label, theme icon name and standard fallback.
- Call `compact` on individual menus or item views using the application style. It leaves explicitly styled widgets, stylesheet wrappers and application proxy styles alone. Otherwise it installs a widget-owned proxy for Qt-drawn items. Native platform menus and custom delegates that paint independently may bypass it. Views keep native scrollbars and scroll by pixel.
- Call `scrollContent` for ordinary widgets. The scroll area takes ownership and replaces any existing content.

Run from the repository root.

```sh
cmake -S qt -B build/qt
cmake --build build/qt
(cd build/qt && ctest --output-on-failure)
./build/qt/showcase
```

For qmake, include `qt/widgets.pri` from the source checkout.
Use `<smallthingz/chrome.hpp>` for a palette-aware `ChromeMenu` with
a fixed icon gutter. Call `refreshTooltipPalette` only from the application
when it wants to adjust global tooltips. Use `<smallthingz/overview.hpp>`
for `OverviewScrollStyle` and `OverviewViewport`. Supply sorted content
rectangles and the current scroll offset. The application owns the card
model, preview rendering and actions.

## Optional desktop chrome

Include `<smallthingz/sharp_style.hpp>` and install a
`smallthingz::SharpMenuStyle` on QApplication with a fresh base style from
QStyleFactory. The proxy owns its base. Menus use sharp rendering globally.
Call `smallthingz::useSlimBar(bar)` and `smallthingz::useFlatTabs(tabs)` before
layout to opt individual controls in. Native widgets keep input handling.
For both scrollbars of a view, call `smallthingz::useSlimBars(view, "resultsBar")`.
Pass separate vertical and horizontal names when needed. This configures the
current bars in place. Repeat after replacing either bar.
`WindowMenuBar` supports dragging and maximizing from unused space.

`ChromePalette` preserves native Window when it differs from Base and adds
contrast when the two coincide. Call `refreshTooltipPalette` on palette changes.
The separate `system_palette.hpp` offers an opt-in MyWM KDE fallback.
For KDE icon preferences, include `<smallthingz/icon_theme.hpp>`. Use
`configuredIconTheme(roots)` or, when watching configuration files yourself,
`installedIconTheme(trimmedName, roots)`. An empty result requests native
fallback. Only when `SystemPalette::apply()` succeeds, pass the result to
`matchingIconTheme(name, roots, app.palette())` to follow Breeze contrast.
These functions leave QIcon search paths and individual icon lookup to the caller.

These headers need Qt Widgets and C++17 only. See include/smallthingz/LICENSE-myted.

The two menu approaches can be included together. Call `refreshTooltipPalette`
after setting the application style and whenever the palette changes. It uses
the sharp chrome color under `SharpMenuStyle` and the panel chrome otherwise.
The shared scrollbar draws over Window in the overview and Base in the sharp style.

Include `<smallthingz/chrome_metrics.hpp>` for `smallthingz::ChromeMetrics::from`.
Pass logical small and toolbar icon sizes followed by sidebar and toolbar font
heights. Keep the source tree layout when vendoring. The MyFM implementation
and its MIT notice live under `native/applications/myfm`.

See [desktop bindings](../docs/desktop.md) for the generated Close path.
Keep the MIT notices in the MyTerm chrome and overview headers and distribute
`include/smallthingz/LICENSE-myted` with the MyTed and shared tooltip and
scrollbar headers. The source repository also includes the Apache license.

## Menu and keyboard actions

Create a local factory per shortcut scope during widget setup. Each call returns
the same QAction that the host and optional menu use, so later changes to
enabled state, alternative shortcuts or checked state apply to both.

```cpp
const auto action = smallthingz::actionsFor(*this);
const auto edit = smallthingz::actionsFor(*this, Qt::WidgetShortcut);
action(file, tr("&Save"), QKeySequence::Save, [this] { save(); });
action(nullptr, tr("Rename"), QKeySequence(QStringLiteral("F2")),
       [this] { beginRename(); })->setAutoRepeat(false);
edit(editMenu, tr("&Undo"), QKeySequence::Undo, [this] { undo(); });
```

The default is WindowShortcut. Use WidgetShortcut when child fields handle
their own editing keys, or WidgetWithChildrenShortcut for a pane and its
descendants. Use an empty sequence for a command without a shortcut.
Qt keeps the label, mnemonic, menu rendering and shortcut handling.

The factory borrows the host. The menu owns entries created with it, so
closing and deleting a temporary menu also removes its entries from the host.
For an action that must survive a popup, create it with nullptr and pass the
returned pointer to each popup's addAction. Destroying the host disconnects
its callbacks. Keep any other captured objects alive for the connection.
