#include <smallthingz/mail.hpp>
#include <QApplication>
#include <QCheckBox>
#include <QSplitter>
#include <QStandardItemModel>

using namespace smallthingz;

int main(int argc, char **argv)
{
    QApplication app(argc, argv);
    QStandardItemModel folders, messages;
    auto account = new QStandardItem("Example");
    account->setData(true, AccountRole);
    folders.appendRow(account);
    auto inbox = new QStandardItem("Inbox");
    inbox->setData(1, CountRole);
    folders.appendRow(inbox);
    auto row = new QStandardItem("Design notes");
    row->setData("Studio", SenderRole);
    row->setData("10:30", DateTextRole);
    row->setData(true, UnreadRole);
    messages.appendRow(row);
    QSplitter split;
    auto sidebar = new MailList(MailRowDelegate::Folder, &split);
    sidebar->setModel(&folders);
    auto list = new MailList(MailRowDelegate::Message, &split);
    list->setModel(&messages);
    auto settings = new MailSettingsSection("Reading", &split);
    auto unread = new QCheckBox;
    unread->setChecked(true);
    settings->addField("Mark &unread", unread);
    QObject::connect(unread, &QCheckBox::toggled, &messages, [=](bool on) {
        row->setData(on, UnreadRole);
        inbox->setData(int(on), CountRole);
    });
    split.resize(1024, 280);
    split.setSizes({180, 600, 244});
    split.show();
    return app.exec();
}
