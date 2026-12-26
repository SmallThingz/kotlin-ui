#include <smallthingz/mail.hpp>
#include <QApplication>
#include <QImage>
#include <QPixmap>
#include <QLabel>
#include <QLineEdit>
#include <QStandardItemModel>

using namespace smallthingz;
#define CHECK(expr) do { if (!(expr)) qFatal("Failed: " #expr); } while (false)

int main(int argc, char **argv)
{
    QApplication app(argc, argv);
    for (auto kind : {MailRowDelegate::Message, MailRowDelegate::Folder}) {
        QStandardItemModel model(1, 1);
        const auto index = model.index(0, 0);
        model.setData(index, "Example", Qt::DisplayRole);
        model.setData(index, "Sender", SenderRole);
        MailList list(kind);
        list.setModel(&model);
        list.resize(840, 120);
        list.show();
        app.processEvents();
        auto snapshot = [&] { return list.viewport()->grab().toImage(); };
        const auto before = snapshot();
        model.setData(index, true, UnreadRole);
        CHECK(snapshot() != before);
        const auto bold = snapshot();
        if (kind == MailRowDelegate::Folder) model.setData(index, 42, CountRole);
        else model.setData(index, "11:20", DateTextRole);
        CHECK(snapshot() != bold);
        auto palette = list.palette();
        palette.setColor(QPalette::Mid, QColor(35, 140, 97));
        list.setPalette(palette);
        const auto rect = list.visualRect(index);
        const auto image = snapshot();
        const auto scale = image.devicePixelRatio();
        CHECK(image.pixelColor(qRound(rect.center().x() * scale),
                               qRound((rect.bottom() + 1) * scale) - 1)
              == palette.color(QPalette::Mid));
        list.setCurrentIndex(index);
        list.resize(120, 120);
        list.setLayoutDirection(Qt::RightToLeft);
        app.processEvents();
        CHECK(list.visualRect(index).width() <= list.viewport()->width());
        CHECK(list.currentIndex() == index);
        CHECK(!snapshot().isNull());
        {
            QStandardItemModel temporary(1, 1);
            list.setModel(&temporary);
            list.setCurrentIndex(temporary.index(0, 0));
        }
        app.processEvents();
        CHECK(!list.currentIndex().isValid());
        list.setModel(&model);
        CHECK(!snapshot().isNull());
    }
    MailSettingsSection section("Preferences");
    auto edit = new QLineEdit;
    section.addField("&Name", edit);
    section.resize(170, 180);
    section.show();
    app.processEvents();
    CHECK(edit->parentWidget() == &section);
    CHECK(section.rect().contains(edit->geometry()));
    auto form = section.findChild<QFormLayout *>();
    CHECK(form && form->rowWrapPolicy() == QFormLayout::WrapLongRows);
    CHECK(qobject_cast<QLabel *>(form->labelForField(edit))->buddy() == edit);
}
