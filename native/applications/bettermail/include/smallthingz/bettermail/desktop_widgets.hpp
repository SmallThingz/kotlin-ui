#pragma once
#include <QtWidgets>
#include <QBuffer>
#include <QFile>
#include <QImageReader>
#include <QTextBoundaryFinder>
#include <iterator>
#include "list_presentation.hpp"

namespace smallthingz::bettermail {
// Keep selection, hover and focus painting in the active desktop style.
template <class Settings>
class MessageRow final : public QStyledItemDelegate {
    const Settings &settings;
public:
    MessageRow(QObject *parent, const Settings &prefs) : QStyledItemDelegate(parent), settings(prefs) {}
    QSize sizeHint(const QStyleOptionViewItem &o, const QModelIndex &) const override {
        const int h = o.fontMetrics.lineSpacing();
        return {0, (2 + settings.previewLines()) * (h + 1) + 2 * qMax(2, h / 5)};
    }
    void paint(QPainter *p, const QStyleOptionViewItem &option, const QModelIndex &index) const override {
        auto o = option;
        initStyleOption(&o, index);
        const auto sender = index.data(MailListPresentation::SenderRole).toString();
        const auto subject = index.data(MailListPresentation::SubjectRole).toString();
        const auto stamp = index.data(MailListPresentation::StampRole).toString();
        const auto preview = index.data(MailListPresentation::PreviewRole).toString();
        o.text.clear();
        o.widget->style()->drawControl(QStyle::CE_ItemViewItem, &o, p, o.widget);
        p->save();
        p->setClipRect(o.rect);
        const int h = option.fontMetrics.lineSpacing();
        const int inset = qMax(3, h / 3), vertical = qMax(2, h / 5);
        auto area = o.rect.adjusted(inset, vertical, -inset, -vertical);
        const bool selected = o.state & QStyle::State_Selected;
        const auto ink = o.palette.color(selected ? QPalette::HighlightedText : QPalette::Text);
        const auto muted = o.palette.color(selected ? QPalette::HighlightedText : QPalette::PlaceholderText);
        auto visual = [&](QRect r) { return QStyle::visualRect(o.direction, o.rect, r); };
        p->setFont(o.font);
        if (preview.isEmpty()) area.translate(0, settings.previewLines() * (h + 1) / 2);
        if (settings.avatars() && area.width() >= 15*h) {
            const QRect avatar = visual({area.left(), area.top(), 2*h, 2*h});
            p->setRenderHint(QPainter::Antialiasing);
            p->setPen(Qt::NoPen);
            p->setBrush(o.palette.brush(selected ? QPalette::Base : QPalette::Highlight));
            p->drawEllipse(avatar);
            p->setPen(o.palette.color(selected ? QPalette::Text : QPalette::HighlightedText));
            p->drawText(avatar, Qt::AlignCenter, sender.left(1).toUpper());
            area.adjust(3*h, 0, 0, 0);
        }
        auto line = [&](QRect box, QString text, QColor color) {
            p->setPen(color);
            p->drawText(visual(box), Qt::AlignVCenter | Qt::AlignLeading,
                        p->fontMetrics().elidedText(text, Qt::ElideRight, box.width()));
        };
        auto row = [&](int n) { return QRect(area.left(), area.top()+n*(h+1), area.width(), h+1); };
        const int dateShare = settings.dateMode() == MailListPresentation::DateMode::Contextual ? 3 : 2;
        const int space = stamp.isEmpty() ? 0 : qMax(0, qMin(area.width()/dateShare, option.fontMetrics.horizontalAdvance(stamp)+2));
        line(row(0).adjusted(0, 0, -(space ? space + h/2 : 0), 0), settings.senderFirst() ? sender : subject, ink);
        p->setFont(option.font);
        if (space) line(row(0).adjusted(area.width()-space, 0, 0, 0), stamp, muted);
        line(row(1), settings.senderFirst() ? subject : sender, ink);
        if (settings.previewLines() && !preview.isEmpty() && area.width() > 0) {
            QTextLayout text(preview, option.font);
            QTextOption wrap;
            wrap.setWrapMode(QTextOption::WrapAtWordBoundaryOrAnywhere);
            text.setTextOption(wrap);
            text.beginLayout();
            for (int i = 0; i < settings.previewLines(); ++i) {
                auto segment = text.createLine();
                if (!segment.isValid()) break;
                segment.setLineWidth(area.width());
                const auto length = i + 1 == settings.previewLines() ? -1 : segment.textLength();
                line(row(2 + i), preview.mid(segment.textStart(), length).trimmed(), muted);
            }
            text.endLayout();
        }
        p->restore();
    }
};

class MailSplitter final : public QSplitter {
    class Handle final : public QSplitterHandle {
    public:
        explicit Handle(QSplitter *owner) : QSplitterHandle(Qt::Horizontal, owner) {
            setFocusPolicy(Qt::StrongFocus);
            setAccessibleName(tr("Resize pane"));
            setToolTip(tr("Resize with Left or Right"));
        }
        void keyPressEvent(QKeyEvent *event) override {
            if (event->key() != Qt::Key_Left && event->key() != Qt::Key_Right)
                return QSplitterHandle::keyPressEvent(event);
            int step = fontMetrics().height();
            moveSplitter(x() + (event->key() == Qt::Key_Right ? step : -step));
        }
    };
    QSplitterHandle *createHandle() override { return new Handle(this); }
};

// Render the same envelope as the launcher, including on desktops without KDE SVG recoloring.
class MailLogo final : public QLabel {
public:
    MailLogo() { updateIcon(); }
protected:
    void changeEvent(QEvent *event) override {
        QLabel::changeEvent(event);
        if (event->type() == QEvent::PaletteChange || event->type() == QEvent::FontChange)
            updateIcon();
    }
private:
    void updateIcon() {
        QFile source(":/launcher.svg");
        auto svg = source.open(QIODevice::ReadOnly) ? source.readAll() : QByteArray{};
        svg.replace("class=\"ColorScheme-Background\" fill=\"currentColor\"", "fill=\"" + palette().window().color().name().toLatin1() + "\"")
           .replace("class=\"ColorScheme-Highlight\" fill=\"currentColor\"", "fill=\"" + palette().highlight().color().name().toLatin1() + "\"")
           .replace("class=\"ColorScheme-Text\" fill=\"currentColor\"", "fill=\"" + palette().windowText().color().name().toLatin1() + "\"");
        QBuffer buffer(&svg);
        buffer.open(QIODevice::ReadOnly);
        QImageReader reader(&buffer, "svg");
        reader.setScaledSize(QSize(512, 512));
        auto image = reader.read();
        QIcon icon;
        if (image.isNull()) icon = QIcon::fromTheme("mail-client");
        else for (int size : {16, 24, 32, 48, 64, 128, 256, 512})
            icon.addPixmap(QPixmap::fromImage(image.scaled(size, size, Qt::KeepAspectRatio, Qt::SmoothTransformation)));
        QApplication::setWindowIcon(icon);
        const int side = 4 * fontMetrics().height();
        setPixmap(icon.pixmap(QSize(side, side), devicePixelRatioF()));
    }
};

inline QIcon accountAvatar(const QString &email) {
    // Match NativeMailDrawer's Kotlin String.hashCode over normalized UTF-16.
    static constexpr struct { QRgb fill, ink; } tones[] = {
        {0xffD4E6FF, 0xff204E82},
        {0xffD0EFEA, 0xff145A53},
        {0xffFBE2CB, 0xff7C421C},
        {0xffE6DEFA, 0xff513B82},
        {0xffF9DCE5, 0xff80314F},
        {0xffD9EDD1, 0xff335F2A},
        {0xffF7E9BE, 0xff675011},
        {0xffD3EDF9, 0xff1B546D},
        {0xffF3DEF7, 0xff6B3872},
        {0xffFADDD6, 0xff843E30},
        {0xffE4E6FB, 0xff3D4682},
        {0xffDCE9DF, 0xff345942},
    };
    const auto key = email.trimmed().toLower();
    quint32 hash = 0;
    for (QChar c : key) hash = 31u * hash + c.unicode();
    const auto tone = tones[(hash & 0x7fffffffu) % std::size(tones)];
    QTextBoundaryFinder letters(QTextBoundaryFinder::Grapheme, key);
    letters.toNextBoundary();
    const auto initials = key.left(letters.toNextBoundary()).toUpper();
    QPixmap pixmap(96, 96);
    pixmap.fill(Qt::transparent);
    QPainter painter(&pixmap);
    painter.setRenderHint(QPainter::Antialiasing);
    painter.setPen(QPen(QColor::fromRgba((tone.ink & 0xffffffu) | 0x28000000u), 3));
    painter.setBrush(QColor::fromRgb(tone.fill));
    painter.drawEllipse(QRectF(1.5, 1.5, 93, 93));
    auto font = QApplication::font();
    font.setPixelSize(38);
    font.setWeight(QFont::Medium);
    painter.setFont(font);
    painter.setPen(QColor::fromRgb(tone.ink));
    painter.drawText(pixmap.rect(), Qt::AlignCenter, initials);
    painter.end();
    return QIcon(pixmap);
}

}
