#pragma once

#include <QAbstractItemView>
#include <QAction>
#include <QBoxLayout>
#include <QKeySequence>
#include <utility>
#include <QMenu>
#include <QScrollArea>
#include <QToolButton>
#include <QStyle>

namespace smallthingz {
enum class Surface { Content, Side, Chrome };
QColor surface(const QPalette &, Surface);
int spacing(const QWidget &);
QIcon systemIcon(const QWidget &, const QString &, QStyle::StandardPixmap);

// Use during setup while host is alive. A menu owns its entries, otherwise
// host owns them. The host is also the callback context and shortcut target.
inline auto actionsFor(QWidget &host, Qt::ShortcutContext scope = Qt::WindowShortcut)
{
    return [&host, scope](QMenu *menu, const QString &text,
                          const QKeySequence &key, auto callback) -> QAction * {
        auto *action = menu ? menu->addAction(text) : new QAction(text, &host);
        action->setShortcutContext(scope);
        action->setShortcut(key);
        QObject::connect(action, &QAction::triggered, &host, std::move(callback));
        if (menu != &host)
            host.addAction(action);
        return action;
    };
}

class Panel : public QWidget {
public:
    explicit Panel(Surface role, QWidget *parent = nullptr,
                   QBoxLayout::Direction direction = QBoxLayout::TopToBottom);
    QBoxLayout *box() const { return layout_; }
protected:
    void paintEvent(QPaintEvent *) override;
    void changeEvent(QEvent *) override;
private:
    void adjustSpacing();
    Surface role_;
    QBoxLayout *layout_;
};

class IconButton : public QToolButton {
public:
    IconButton(const QString &label, const QString &themeName,
               QStyle::StandardPixmap fallback, QWidget *parent = nullptr);
protected:
    void changeEvent(QEvent *) override;
private:
    void refresh();
    QString name_;
    QStyle::StandardPixmap fallback_;
};

void compact(QAbstractItemView &);
void compact(QMenu &);
void scrollContent(QScrollArea &, QWidget *content);
}
