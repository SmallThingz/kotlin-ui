#include <smallthingz/widgets.hpp>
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
    compact(list);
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
