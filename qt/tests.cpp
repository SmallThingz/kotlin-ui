#include <smallthingz/chrome.hpp>
#include <smallthingz/overview.hpp>
#include <smallthingz/widgets.hpp>
#include <QProxyStyle>
#include <QApplication>
#include <QListWidget>
#include <QPainter>
#include <QStyleOption>

#define CHECK(condition) do { if (!(condition)) qFatal("Failed: " #condition); } while (false)

int main(int argc, char **argv)
{
    QApplication app(argc, argv);
    app.setStyle("Fusion");
    using namespace smallthingz;
    QWidget owner;
    ChromeMenu popup(&owner);
    popup.addAction("Open");
    owner.show();
    popup.show();
    app.processEvents();
    auto oldRules = popup.styleSheet();
    auto theme = app.palette();
    theme.setColor(QPalette::Window, QColor(20, 40, 60));
    theme.setColor(QPalette::WindowText, QColor(220, 240, 160));
    app.setPalette(theme);
    refreshTooltipPalette(theme);
    for (int i=0; i<4; ++i) app.processEvents();
    CHECK(!popup.chromeRefreshPending() && popup.styleSheet() != oldRules);
    CHECK(popup.grab().toImage().pixelColor(2,2).rgb() == QColor(32,52,66).rgb());
    CHECK(QToolTip::palette().color(QPalette::Inactive, QPalette::ToolTipBase).rgb()
          == QColor(32,52,66).rgb());
    popup.hide();
    app.setPalette(app.style()->standardPalette());

    OverviewViewport view{{106,80}, 20, 60};
    QList<QRect> cards{{0,0,100,60}, {0,60,100,60}, {0,120,100,60}};
    CHECK(view.visibleRange(cards) == std::make_pair(1,2));
    CHECK(view.indexAt(cards,{0,20}) == 1 && view.indexAt(cards,{100,20}) == -1);
    CHECK(view.indexAt(cards,{0,19}) == -1);
    CHECK(view.closeRect(view.map(cards[1])) == QRect(81,20,19,19));
    CHECK(view.closeRect({0,0,12,12}).isEmpty());
    QScrollBar bar;
    auto slim = new OverviewScrollStyle;
    slim->setParent(&bar);
    bar.setStyle(slim);
    bar.setRange(0,120);
    bar.resize(view.scrollWidth(),60);
    auto pixels = bar.grab().toImage();
    bar.setValue(120);
    CHECK(view.scrollWidth() == 6 && !pixels.isNull() && pixels != bar.grab().toImage());

    Panel panel(Surface::Chrome);
    auto palette = panel.palette();
    auto before = panel.grab().toImage().pixel(1, 1);
    palette.setColor(QPalette::Window, QColor(20, 40, 60));
    palette.setColor(QPalette::WindowText, QColor(220, 240, 160));
    panel.setPalette(palette);
    auto after = panel.grab().toImage().pixel(1, 1);
    CHECK(before != after && after == QColor(32, 52, 66).rgb());
    CHECK(surface(palette, Surface::Content) == palette.base().color());
    CHECK(surface(palette, Surface::Side) != surface(palette, Surface::Chrome));

    IconButton button("Open", "missing-test-icon", QStyle::SP_DirOpenIcon, &panel);
    CHECK(!button.icon().isNull() && button.accessibleName() == "Open");
    int gap = panel.box()->spacing();
    int side = button.iconSize().width();
    auto font = panel.font();
    font.setPixelSize(panel.fontMetrics().height() * 3);
    panel.setFont(font);
    CHECK(panel.box()->spacing() > gap && button.iconSize().width() > side);

    QScrollArea area;
    auto content = new Panel(Surface::Content);
    scrollContent(area, content);
    CHECK(area.widget() == content && area.widgetResizable());
    QListWidget list;
    QMenu menu;
    QProxyStyle custom;
    QListWidget customList;
    QMenu customMenu;
    customList.setStyle(&custom);
    customMenu.setStyle(&custom);
    const auto frame = customList.frameShape();
    compact(customList);
    compact(customMenu);
    CHECK(customList.style() == &custom && customMenu.style() == &custom);
    CHECK(customList.frameShape() == frame);
    compact(list);
    const auto firstStyle = list.style();
    compact(list);
    CHECK(list.style() == firstStyle);
    compact(menu);
    CHECK(list.verticalScrollMode() == QAbstractItemView::ScrollPerPixel);
    CHECK(list.style() != app.style() && menu.style() != app.style());

    auto checkFill = [&](QWidget &widget, QStyle::ControlElement element, QStyleOption &opt) {
        QImage image(100, 24, QImage::Format_RGB32);
        image.fill(palette.window().color());
        QPainter painter(&image);
        opt.rect = image.rect();
        opt.palette = palette;
        opt.state = QStyle::State_Enabled | QStyle::State_Selected;
        widget.style()->drawControl(element, &opt, &painter, &widget);
        painter.end();
        for (int y = 0; y < image.height(); ++y)
            for (int x = 0; x < image.width(); ++x)
                CHECK(image.pixel(x, y) == palette.highlight().color().rgb());
    };
    QStyleOptionMenuItem action;
    action.menuItemType = QStyleOptionMenuItem::Normal;
    checkFill(menu, QStyle::CE_MenuItem, action);
    QStyleOptionViewItem row;
    checkFill(list, QStyle::CE_ItemViewItem, row);
}
