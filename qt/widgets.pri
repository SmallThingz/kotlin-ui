QT += widgets
CONFIG += c++17
INCLUDEPATH += "$$PWD/include"
SOURCES += "$$PWD/surfaces.cpp" "$$PWD/controls.cpp"
HEADERS += "$$PWD/include/smallthingz/widgets.hpp" \
           "$$PWD/include/smallthingz/chrome.hpp" \
           "$$PWD/include/smallthingz/overview.hpp"
HEADERS += "$$PWD/include/smallthingz/sharp_style.hpp" \
           "$$PWD/include/smallthingz/surface_palette.hpp" \
           "$$PWD/include/smallthingz/icon_theme.hpp" \
           "$$PWD/include/smallthingz/system_palette.hpp" \
           "$$PWD/include/smallthingz/surface_color.hpp" \
           "$$PWD/include/smallthingz/tooltip.hpp" \
           "$$PWD/include/smallthingz/chrome_metrics.hpp"
HEADERS += "$$PWD/include/smallthingz/scroll_style.hpp"
SOURCES += "$$PWD/mail.cpp"
HEADERS += "$$PWD/include/smallthingz/mail.hpp" "$$PWD/mail_widths.hpp"
