#include <smallthingz/mail.hpp>
#include "mail_widths.hpp"
#include <QApplication>
#include <QLabel>
#include <QPainter>

namespace smallthingz {
MailList::MailList(MailRowDelegate::Kind kind, QWidget *parent) : QListView(parent)
{
    compact(*this);
    setItemDelegate(new MailRowDelegate(kind, this));
    setEditTriggers(NoEditTriggers);
    setResizeMode(Adjust);
    setHorizontalScrollBarPolicy(Qt::ScrollBarAlwaysOff);
    if (kind == MailRowDelegate::Message)
        setSelectionMode(ExtendedSelection);
}

MailRowDelegate::MailRowDelegate(Kind kind, QObject *parent)
    : QStyledItemDelegate(parent), kind_(kind) {}

QSize MailRowDelegate::sizeHint(const QStyleOptionViewItem &option,
                                const QModelIndex &index) const
{
    auto item = option;
    initStyleOption(&item, index);
    item.font.setBold(true);
    const int h = QFontMetrics(item.font).height();
    return {1, h + h / 2 + 1};
}

void MailRowDelegate::paint(QPainter *p, const QStyleOptionViewItem &option,
                            const QModelIndex &index) const
{
    auto item = option;
    initStyleOption(&item, index);
    const bool message = kind_ == Message;
    const bool account = !message && index.data(AccountRole).toBool();
    const bool selected = item.state & QStyle::State_Selected;
    const auto group = !(item.state & QStyle::State_Enabled) ? QPalette::Disabled
        : (item.state & QStyle::State_Active) ? QPalette::Active : QPalette::Inactive;
    item.palette.setCurrentColorGroup(group);
    const QString label = item.text;
    item.text.clear();
    item.features &= ~(QStyleOptionViewItem::HasDecoration | QStyleOptionViewItem::HasCheckIndicator);
    auto style = item.widget ? item.widget->style() : QApplication::style();
    p->save();
    p->setClipRect(item.rect, Qt::IntersectClip);
    style->drawControl(QStyle::CE_ItemViewItem, &item, p, item.widget);
    if (account || index.data(UnreadRole).toBool()) item.font.setBold(true);
    p->setFont(item.font);
    p->setPen(item.palette.color(selected ? QPalette::HighlightedText : QPalette::Text));
    const QFontMetrics fm(item.font);
    const int gap = qMax(1, fm.height() / 3);
    QString tail;
    if (message) {
        tail = index.data(DateTextRole).toString();
    } else {
        bool ok;
        const auto count = index.data(CountRole).toLongLong(&ok);
        if (ok && count >= 0) tail = item.locale.toString(count);
    }
    const int preferred = tail.isEmpty() ? 0 : fm.horizontalAdvance(tail) + 2 * gap;
    const auto widths = detail::mailWidths(item.rect.width(), fm.height(), preferred, message);
    int x = item.rect.x();
    auto field = [&](int width, const QString &text, bool right = false) {
        QRect cell(x, item.rect.y(), width, item.rect.height() - 1);
        x += width;
        cell.adjust(gap, 0, -gap, 0);
        if (cell.width() <= 0) return;
        const auto align = QStyle::visualAlignment(item.direction,
            right ? Qt::AlignRight : Qt::AlignLeft);
        p->drawText(QStyle::visualRect(item.direction, item.rect, cell),
                    int(align | Qt::AlignVCenter) | Qt::TextSingleLine,
                    fm.elidedText(text, Qt::ElideRight, cell.width()));
    };
    if (widths.sender) field(widths.sender, index.data(SenderRole).toString());
    field(widths.subject, label);
    field(widths.trailing, tail, true);
    p->fillRect(item.rect.left(), item.rect.bottom(), item.rect.width(), 1,
                item.palette.color(QPalette::Mid));
    p->restore();
}

MailSettingsSection::MailSettingsSection(const QString &heading, QWidget *parent)
    : Panel(Surface::Content, parent), form_(new QFormLayout)
{
    auto title = new QLabel(this);
    title->setTextFormat(Qt::PlainText);
    title->setText(heading);
    title->setWordWrap(true);
    auto bold = title->font();
    bold.setBold(true);
    title->setFont(bold);
    box()->addWidget(title);
    form_->setRowWrapPolicy(QFormLayout::WrapLongRows);
    form_->setFieldGrowthPolicy(QFormLayout::ExpandingFieldsGrow);
    box()->addLayout(form_);
}

void MailSettingsSection::addField(const QString &caption, QWidget *editor)
{
    if (!editor) return;
    auto label = new QLabel(this);
    label->setTextFormat(Qt::PlainText);
    label->setText(caption);
    label->setWordWrap(true);
    label->setBuddy(editor);
    form_->addRow(label, editor);
}
}
