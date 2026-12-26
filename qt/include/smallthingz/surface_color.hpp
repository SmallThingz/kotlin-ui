#pragma once
#include "widgets.hpp"

namespace smallthingz::detail {
inline QColor surfaceColor(const QPalette &p, Surface role)
{
    const auto base = p.base().color();
    if (role == Surface::Content)
        return base;
    const auto window = p.window().color();
    const auto ink = p.windowText().color();
    auto mix = [](QColor a, QColor b, float t) {
        return QColor::fromRgbF(a.redF() + t * (b.redF() - a.redF()),
                                a.greenF() + t * (b.greenF() - a.greenF()),
                                a.blueF() + t * (b.blueF() - a.blueF()), a.alphaF());
    };
    const auto chrome = mix(window, ink, 0.06f);
    return role == Surface::Chrome ? chrome : mix(base, chrome, 0.5f);
}
}
