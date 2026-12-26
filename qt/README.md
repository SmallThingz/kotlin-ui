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
- Call `compact` on individual menus or item views using the application style. It installs a widget-owned proxy for Qt-drawn items. Native platform menus and custom delegates that paint independently may bypass it. Views keep native scrollbars and scroll by pixel.
- Call `scrollContent` for ordinary widgets. The scroll area takes ownership and replaces any existing content.

Run from the repository root.

```sh
cmake -S qt -B build/qt
cmake --build build/qt
(cd build/qt && ctest --output-on-failure)
./build/qt/showcase
```
