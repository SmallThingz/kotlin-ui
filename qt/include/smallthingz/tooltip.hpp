// Derived from MyTerm and MyTed (MIT). See LICENSE-myted.
#pragma once
#include "surface_color.hpp"
#include <QApplication>
#include <QToolTip>

namespace smallthingz {
namespace detail {
struct TooltipSurface {
    virtual QColor tooltipColor(const QPalette &, QPalette::ColorGroup) const = 0;
protected:
    ~TooltipSurface() = default;
};
}

// QToolTip uses its own inactive palette; some native themes leave its
// fallback pale-yellow colors untouched even when the desktop is dark.
inline void refreshTooltipPalette(const QPalette &native){
    const auto *style = dynamic_cast<const detail::TooltipSurface *>(QApplication::style());
    auto next=QToolTip::palette();
    for(auto group:{QPalette::Active,QPalette::Inactive,QPalette::Disabled}){
        auto palette = native;
        palette.setCurrentColorGroup(group);
        const auto color = style ? style->tooltipColor(native, group)
                                 : detail::surfaceColor(palette, Surface::Chrome).toRgb();
        next.setColor(group,QPalette::ToolTipBase,color);
        next.setColor(group,QPalette::ToolTipText,native.color(group,QPalette::WindowText));
    }
    if(next!=QToolTip::palette())QToolTip::setPalette(next);
}
}
