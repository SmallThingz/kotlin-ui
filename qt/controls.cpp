#include <smallthingz/widgets.hpp>
#include <QApplication>
#include <QEvent>
#include <QPainter>
#include <QProxyStyle>
#include <QStyleOption>

namespace smallthingz {
QIcon systemIcon(const QWidget &widget, const QString &name, QStyle::StandardPixmap fallback)
{
    auto icon = QIcon::fromTheme(name);
    return icon.isNull() ? widget.style()->standardIcon(fallback, nullptr, &widget) : icon;
}

IconButton::IconButton(const QString &label, const QString &themeName,
                       QStyle::StandardPixmap fallback, QWidget *parent)
    : QToolButton(parent), name_(themeName), fallback_(fallback)
{
    setText(label);
    setAccessibleName(label);
    setToolTip(label);
    setAutoRaise(true);
    refresh();
}

void IconButton::refresh()
{
    setIcon(systemIcon(*this, name_, fallback_));
    const int side = qMax(fontMetrics().height(),
                          style()->pixelMetric(QStyle::PM_SmallIconSize, nullptr, this));
    setIconSize(QSize(side, side));
}

void IconButton::changeEvent(QEvent *event)
{
    QToolButton::changeEvent(event);
    switch (event->type()) {
    case QEvent::FontChange:
    case QEvent::PaletteChange:
    case QEvent::StyleChange:
    case QEvent::ThemeChange:
        refresh();
        break;
    default:
        break;
    }
}

namespace {
class CompactStyle final : public QProxyStyle {
public:
    int pixelMetric(PixelMetric metric, const QStyleOption *option, const QWidget *widget) const override
    {
        const int native = QProxyStyle::pixelMetric(metric, option, widget);
        if (widget && (metric == PM_MenuVMargin || metric == PM_MenuHMargin))
            return qMin(native, spacing(*widget) / 2);
        return native;
    }

    void drawControl(ControlElement element, const QStyleOption *option, QPainter *painter,
                     const QWidget *widget) const override
    {
        if (element == CE_MenuItem) {
            if (auto menu = qstyleoption_cast<const QStyleOptionMenuItem *>(option)) {
                if (menu->state & State_Selected && menu->state & State_Enabled) {
                    QStyleOptionMenuItem item(*menu);
                    fill(item, painter);
                    item.palette.setBrush(QPalette::Button, item.palette.highlight());
                    item.palette.setBrush(QPalette::Window, item.palette.highlight());
                    item.palette.setBrush(QPalette::ButtonText, item.palette.highlightedText());
                    item.palette.setBrush(QPalette::WindowText, item.palette.highlightedText());
                    QProxyStyle::drawControl(element, &item, painter, widget);
                    return;
                }
            }
        } else if (element == CE_ItemViewItem) {
            if (auto view = qstyleoption_cast<const QStyleOptionViewItem *>(option)) {
                if (view->state & (State_Selected | State_MouseOver)) {
                    QStyleOptionViewItem item(*view);
                    item.features &= ~QStyleOptionViewItem::Alternate;
                    item.backgroundBrush = Qt::NoBrush;
                    fill(item, painter);
                    QProxyStyle::drawControl(element, &item, painter, widget);
                    return;
                }
            }
        }
        QProxyStyle::drawControl(element, option, painter, widget);
    }

private:
    static void fill(QStyleOption &item, QPainter *painter)
    {
        auto color = item.palette.highlight().color();
        if (item.state & State_Selected)
            item.palette.setBrush(QPalette::Text, item.palette.highlightedText());
        else
            color.setAlphaF(color.alphaF() * 0.15f);
        painter->fillRect(item.rect, color);
        // Keep keyboard focus, checkmarks, shortcuts and text drawing native.
        item.state &= ~(State_Selected | State_MouseOver);
    }
};

bool apply(QWidget &widget)
{
    if (dynamic_cast<CompactStyle *>(widget.style()))
        return true;
    // QProxyStyle owns its base. Never take ownership of a borrowed style.
    if (widget.testAttribute(Qt::WA_SetStyle) || widget.style() != QApplication::style()
        || dynamic_cast<QProxyStyle *>(widget.style()))
        return false;
    auto style = new CompactStyle;
    style->setParent(&widget);
    widget.setStyle(style);
    return true;
}
}

void compact(QAbstractItemView &view)
{
    if (!apply(view)) return;
    view.setFrameShape(QFrame::NoFrame);
    view.setMouseTracking(true);
    view.setHorizontalScrollMode(QAbstractItemView::ScrollPerPixel);
    view.setVerticalScrollMode(QAbstractItemView::ScrollPerPixel);
}

void compact(QMenu &menu)
{
    apply(menu);
}

void scrollContent(QScrollArea &area, QWidget *content)
{
    area.setFrameShape(QFrame::NoFrame);
    area.setWidgetResizable(true);
    area.setWidget(content);
}
}
