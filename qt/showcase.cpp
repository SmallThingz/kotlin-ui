#include <smallthingz/widgets.hpp>
#include <QApplication>
#include <QListWidget>

int main(int argc, char **argv)
{
    QApplication app(argc, argv);
    using namespace smallthingz;
    Panel window(Surface::Chrome);
    auto button = new IconButton("Actions", "open-menu", QStyle::SP_TitleBarMenuButton);
    auto menu = new QMenu(button);
    compact(*menu);
    menu->addAction("Close", &window, &QWidget::close);
    button->setMenu(menu);
    button->setPopupMode(QToolButton::InstantPopup);
    window.box()->addWidget(button);
    auto list = new QListWidget;
    compact(*list);
    for (int i = 1; i <= 50; ++i)
        list->addItem(QString("Item %1").arg(i));
    list->setCurrentRow(0);
    window.box()->addWidget(list);
    window.show();
    if (app.arguments().contains("--smoke")) {
        app.processEvents();
        return window.grab().isNull() || list->currentRow() != 0;
    }
    return app.exec();
}
