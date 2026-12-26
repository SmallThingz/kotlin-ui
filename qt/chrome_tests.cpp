#include <smallthingz/sharp_style.hpp>
#include <smallthingz/system_palette.hpp>
#include <smallthingz/chrome.hpp>
#include <smallthingz/overview.hpp>
#include <smallthingz/chrome_metrics.hpp>

#define CHECK(expr) do { if (!(expr)) qFatal("Failed: " #expr); } while (false)

int main(int argc, char **argv)
{
    QApplication app(argc, argv);
    using namespace smallthingz;
    static_assert(chromeNormal == ChromeMetrics::from(16, 22, 16, 16));
    static_assert(chromeNormal != chromeLarge);
    auto *style = new SharpMenuStyle(QStyleFactory::create("Fusion"));
    app.setStyle(style);
    auto palette = app.palette();
    palette.setColor(QPalette::Window, Qt::black);
    palette.setColor(QPalette::Base, Qt::black);
    palette.setColor(QPalette::Text, Qt::white);
    app.setPalette(palette);
    refreshTooltipPalette(palette);
    const auto chrome = ChromePalette::color(palette, ChromePalette::Region::Chrome);
    CHECK(chrome != Qt::black);
    CHECK(QToolTip::palette().color(QPalette::ToolTipBase) == chrome);

    WindowMenuBar bar;
    auto *menu = bar.addMenu("File");
    compact(*menu);
    CHECK(menu->style() == style);
    menu->addAction("Open");
    menu->resize(menu->sizeHint());
    CHECK(menu->grab().toImage().pixelColor(2, 2).rgba() == chrome.rgba());

    QAbstractScrollArea list;
    auto *vertical = list.verticalScrollBar();
    auto *horizontal = list.horizontalScrollBar();
    vertical->setRange(0, 100);
    vertical->setValue(35);
    vertical->setTracking(false);
    useSlimBars(list, "closedBuffersScrollBar");
    for (auto *axis : {vertical, horizontal}) {
        CHECK(axis->objectName() == "closedBuffersScrollBar");
        CHECK(style->pixelMetric(QStyle::PM_ScrollBarExtent, nullptr, axis) == 6);
    }
    useSlimBars(list, "historyVerticalScrollBar", "historyHorizontalScrollBar");
    CHECK(list.verticalScrollBar() == vertical && list.horizontalScrollBar() == horizontal);
    CHECK(vertical->objectName() == "historyVerticalScrollBar");
    CHECK(horizontal->objectName() == "historyHorizontalScrollBar");
    CHECK(vertical->value() == 35 && !vertical->hasTracking());
    CHECK(!list.viewport()->property("smallthingzSlim").isValid());

    QScrollBar scroll(Qt::Vertical);
    CHECK(style->pixelMetric(QStyle::PM_ScrollBarExtent, nullptr, &scroll) ==
          style->baseStyle()->pixelMetric(QStyle::PM_ScrollBarExtent, nullptr, &scroll));
    useSlimBar(&scroll);
    CHECK(style->pixelMetric(QStyle::PM_ScrollBarExtent, nullptr, &scroll) == 6);
    QStyleOptionSlider opt;
    opt.rect = QRect(0, 0, 6, 200);
    opt.orientation = Qt::Vertical;
    opt.maximum = 100;
    opt.pageStep = 10;
    opt.sliderPosition = 50;
    auto rect = style->subControlRect(QStyle::CC_ScrollBar, &opt, QStyle::SC_ScrollBarSlider, &scroll);
    CHECK(rect.height() >= 24 && opt.rect.contains(rect));
    CHECK(style->hitTestComplexControl(QStyle::CC_ScrollBar, &opt, rect.center(), &scroll)
          == QStyle::SC_ScrollBarSlider);
}
