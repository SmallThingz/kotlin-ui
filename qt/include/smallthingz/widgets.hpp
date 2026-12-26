#pragma once

#include <QAbstractItemView>
#include <QBoxLayout>
#include <QMenu>
#include <QScrollArea>
#include <QToolButton>
#include <QStyle>

namespace smallthingz {
enum class Surface { Content, Side, Chrome };
QColor surface(const QPalette &, Surface);
int spacing(const QWidget &);
QIcon systemIcon(const QWidget &, const QString &, QStyle::StandardPixmap);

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
