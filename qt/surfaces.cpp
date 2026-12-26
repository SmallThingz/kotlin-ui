#include <smallthingz/widgets.hpp>
#include <QEvent>
#include <QPaintEvent>
#include <QPainter>

namespace smallthingz {
QColor surface(const QPalette &p, Surface role)
{
    const auto base = p.base().color();
    if (role == Surface::Content)
        return base;
    const auto window = p.window().color();
    const auto ink = p.windowText().color();
    auto mix = [](QColor a, QColor b, float t) {
        return QColor::fromRgbF(a.redF() + t * (b.redF() - a.redF()),
                                a.greenF() + t * (b.greenF() - a.greenF()),
                                a.blueF() + t * (b.blueF() - a.blueF()), a.alphaF());
    };
    const auto chrome = mix(window, ink, 0.06f);
    return role == Surface::Chrome ? chrome : mix(base, chrome, 0.5f);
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
