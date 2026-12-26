#include <smallthingz/bettermail/desktop_layout.hpp>
#include <smallthingz/bettermail/desktop_widgets.hpp>
#include <cstdlib>

namespace {
void require(bool condition) { if (!condition) std::abort(); }
struct Settings {
    int lines = 2;
    bool sender = true;
    bool portraits = true;
    int previewLines() const { return lines; }
    bool senderFirst() const { return sender; }
    bool avatars() const { return portraits; }
    MailListPresentation::DateMode dateMode() const { return MailListPresentation::DateMode::Contextual; }
};
}

int main(int argc, char **argv) {
    QApplication app(argc, argv);
    Settings settings;
    QListWidget rows;
    auto *row = new QListWidgetItem(&rows);
    using namespace MailListPresentation;
    row->setData(Qt::UserRole + 5, "stable-fixture-key");
    row->setData(NameRole, "Fixture Sender");
    row->setData(AddressRole, "fixture@example.invalid");
    row->setData(RawSubjectRole, "Fixture subject");
    row->setData(PreviewRole, "Fixture preview content that wraps within the message row.");
    row->setData(ReadRole, false);
    row->setData(StarRole, true);
    const QDate today(2026, 12, 26);
    const QDateTime stamp(today, QTime(12, 34));
    row->setData(TimestampRole, stamp.toMSecsSinceEpoch());
    refresh(*row, true, DateMode::Contextual, true, QLocale::c(), today);
    require(row->data(Qt::UserRole + 5).toString() == "stable-fixture-key");
    require(row->data(SenderRole).toString() == "Fixture Sender");
    require(row->data(SubjectRole).toString().endsWith("Fixture subject"));
    require(row->data(Qt::AccessibleTextRole).toString().contains("Unread"));
    require(row->data(Qt::AccessibleTextRole).toString().contains("Starred"));
    require(row->text().contains("fixture@example.invalid"));
    refresh(*row, false, DateMode::Full, false, QLocale::c(), today);
    require(row->data(Qt::UserRole + 5).toString() == "stable-fixture-key");
    require(row->data(SenderRole).toString() == "fixture@example.invalid");
    require(row->text().startsWith("Fixture subject"));
    require(row->text().contains("Fixture Sender"));

    smallthingz::bettermail::MessageRow<Settings> delegate(&rows, settings);
    QStyleOptionViewItem option;
    option.initFrom(&rows);
    option.widget = &rows;
    option.rect = QRect(0, 0, 380, 120);
    const auto index = rows.model()->index(0, 0);
    const int regular = delegate.sizeHint(option, index).height();
    settings.lines = 0;
    require(delegate.sizeHint(option, index).height() < regular);
    settings.lines = 2;
    QPixmap canvas(option.rect.size());
    canvas.fill(Qt::transparent);
    QPainter paint(&canvas);
    delegate.paint(&paint, option, index);
    option.state |= QStyle::State_Selected;
    delegate.paint(&paint, option, index);
    paint.end();
    require(!canvas.isNull());

    smallthingz::bettermail::MailSplitter split;
    auto *feed = new QWidget;
    auto *rail = new QWidget;
    auto *reader = new QWidget;
    auto *child = new QLineEdit(feed);
    auto *readerChild = new QLineEdit(reader);
    split.addWidget(rail);
    split.addWidget(feed);
    split.addWidget(reader);
    require(split.handle(1)->focusPolicy() == Qt::StrongFocus);
    require(!split.handle(1)->accessibleName().isEmpty());
    require(!MailDesktopLayout::compactReading(true, child, feed, rail, reader, true));
    require(MailDesktopLayout::compactReading(false, readerChild, feed, rail, reader, true));
    require(!MailDesktopLayout::compactReading(true, readerChild, feed, rail, reader, false));
    require(!smallthingz::bettermail::accountAvatar("fixture@example.invalid").isNull());
    return 0;
}
