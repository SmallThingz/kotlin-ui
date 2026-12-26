#include <smallthingz/widgets.hpp>
#include <QApplication>
#include <QPointer>

#define CHECK(condition) do { if (!(condition)) qFatal("Failed: %s", #condition); } while (false)

int main(int argc, char **argv)
{
    QApplication app(argc, argv);
    QMenu persistent;
    int calls = 0;
    QPointer<QAction> local;
    {
        QWidget host;
        const auto add = smallthingz::actionsFor(host);
        const auto edit = smallthingz::actionsFor(host, Qt::WidgetShortcut);
        const auto panes = smallthingz::actionsFor(host, Qt::WidgetWithChildrenShortcut);
        const QKeySequence key(QStringLiteral("Ctrl+Shift+T"));
        local = panes(nullptr, QStringLiteral("New tab"), key, [&] { ++calls; });
        CHECK(local->parent() == &host);
        CHECK(local->shortcutContext() == Qt::WidgetWithChildrenShortcut);
        CHECK(local->shortcut() == key);
        local->setAutoRepeat(false);
        CHECK(!local->autoRepeat());
        local->trigger();
        CHECK(calls == 1);

        QPointer<QAction> temporary;
        {
            QMenu menu;
            const auto palette = menu.palette();
            temporary = edit(&menu, QStringLiteral("&Undo"), QKeySequence::Undo,
                             [&](bool checked) { if (checked) ++calls; });
            CHECK(temporary->parent() == &menu);
            CHECK(temporary->shortcutContext() == Qt::WidgetShortcut);
            CHECK(temporary->text() == QStringLiteral("&Undo"));
            CHECK(menu.palette() == palette);
            CHECK(menu.actions().size() == 1 && menu.actions().first() == temporary.data());
            CHECK(host.actions().count(temporary.data()) == 1);
            temporary->setCheckable(true);
            host.actions().last()->trigger();
            CHECK(calls == 2 && menu.actions().first()->isChecked());
        }
        CHECK(!temporary && host.actions().size() == 1);
        auto *entry = add(&persistent, QStringLiteral("Info"), {}, [&] { ++calls; });
        CHECK(entry->shortcutContext() == Qt::WindowShortcut && entry->shortcut().isEmpty());
        entry->trigger();
        CHECK(calls == 3);
    }
    CHECK(!local);
    persistent.actions().first()->trigger();
    CHECK(calls == 3);
    QMenu popup;
    smallthingz::actionsFor(popup)(&popup, QStringLiteral("Open"), {}, [] {});
    CHECK(popup.actions().size() == 1);
}
