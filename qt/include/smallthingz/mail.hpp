#pragma once
#include <smallthingz/widgets.hpp>
#include <QFormLayout>
#include <QListView>
#include <QStyledItemDelegate>

namespace smallthingz {
// DisplayRole is the subject or folder/account name. Counts are optional integers.
enum MailRole {
    SenderRole = Qt::UserRole + 1, DateTextRole, UnreadRole, CountRole, AccountRole
};

class MailRowDelegate : public QStyledItemDelegate {
public:
    enum Kind { Message, Folder };
    explicit MailRowDelegate(Kind kind, QObject *parent = nullptr);
    QSize sizeHint(const QStyleOptionViewItem &, const QModelIndex &) const override;
    void paint(QPainter *, const QStyleOptionViewItem &, const QModelIndex &) const override;
private:
    Kind kind_;
};

class MailList : public QListView {
public:
    explicit MailList(MailRowDelegate::Kind kind, QWidget *parent = nullptr);
};

class MailSettingsSection : public Panel {
public:
    explicit MailSettingsSection(const QString &heading, QWidget *parent = nullptr);
    void addField(const QString &caption, QWidget *editor);
private:
    QFormLayout *form_;
};
}
