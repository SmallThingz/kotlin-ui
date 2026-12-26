#include <smallthingz/widgets.hpp>
#include "smallthingz/surface_color.hpp"
#include <QEvent>
#include <QPaintEvent>
#include <QPainter>

namespace smallthingz {
QColor surface(const QPalette &p, Surface role)
{
    return detail::surfaceColor(p, role);
}

int spacing(const QWidget &widget)
{
    return qMax(1, qRound(widget.fontMetrics().height() / 4.0));
}

Panel::Panel(Surface role, QWidget *parent, QBoxLayout::Direction direction)
    : QWidget(parent), role_(role), layout_(new QBoxLayout(direction, this))
{
    if (role == Surface::Content)
        setForegroundRole(QPalette::Text);
    adjustSpacing();
}

void Panel::adjustSpacing()
{
    const int gap = spacing(*this);
    layout_->setSpacing(gap);
    layout_->setContentsMargins(gap, gap, gap, gap);
}

void Panel::changeEvent(QEvent *event)
{
    QWidget::changeEvent(event);
    if (event->type() == QEvent::FontChange || event->type() == QEvent::StyleChange)
        adjustSpacing();
}

void Panel::paintEvent(QPaintEvent *event)
{
    QPainter painter(this);
    painter.fillRect(event->rect(), surface(palette(), role_));
}
}
