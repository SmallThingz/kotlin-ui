#pragma once
#include <QtWidgets>

namespace MailListPresentation {
enum class DateMode { Contextual, Full, Iso };
constexpr int SenderRole = Qt::UserRole + 1;
constexpr int SubjectRole = Qt::UserRole + 2;
constexpr int StampRole = Qt::UserRole + 3;
constexpr int PreviewRole = Qt::UserRole + 4;
// UserRole+5 is the stable selection key in MailSelection.
constexpr int NameRole = Qt::UserRole + 6;
constexpr int AddressRole = Qt::UserRole + 7;
constexpr int TimestampRole = Qt::UserRole + 8;
constexpr int ReadRole = Qt::UserRole + 9;
constexpr int StarRole = Qt::UserRole + 10;
constexpr int RawSubjectRole = Qt::UserRole + 11;

inline QString correspondent(const QString &name, const QString &address, bool names) {
    const auto preferred = names ? name : address;
    const auto alternate = names ? address : name;
    return !preferred.isEmpty() ? preferred : !alternate.isEmpty() ? alternate : QObject::tr("Unknown sender");
}

inline QString dateTime(const QDateTime &stamp, DateMode mode, const QLocale &locale, const QDate &today) {
    if (!stamp.isValid()) return {};
    const auto day = stamp.date();
    if (mode == DateMode::Iso) return stamp.toString("yyyy-MM-dd HH:mm");
    const auto shortDate = [&] {
        auto pattern = locale.dateFormat(QLocale::ShortFormat);
        const auto year = pattern.indexOf("yy");
        if (year >= 0 && !pattern.contains("yyyy")) pattern.replace(year, 2, "yyyy");
        return locale.toString(day, pattern);
    };
    const auto shortTime = [&] { return locale.toString(stamp.time(), QLocale::ShortFormat); };
    if (mode == DateMode::Full) return shortDate() + " " + shortTime();
    // Same rules as the original RelativeDateTimeFormatter: today's time,
    // abbreviated weekday for the last six days, month/day this calendar
    // year, and localized numeric date otherwise.
    const auto age = day.daysTo(today);
    if (age == 0) return shortTime();
    if (age > 0 && age < 7) return locale.dayName(day.dayOfWeek(), QLocale::ShortFormat);
    if (day.year() == today.year()) {
        const auto pattern = locale.dateFormat(QLocale::ShortFormat);
        const int month = pattern.indexOf('M'), date = pattern.indexOf('d');
        return locale.toString(day, month >= 0 && date >= 0 && month < date ? "MMM d" : "d MMM");
    }
    return shortDate();
}

// Formatting occurs once per installed row or actual presentation preference
// change, not on every paint. Raw sender address/name remain searchable even
// when the other form is displayed.
inline void refresh(QListWidgetItem &item, bool names, DateMode mode, bool senderFirst,
    const QLocale &locale, const QDate &today) {
    const auto name = item.data(NameRole).toString();
    const auto address = item.data(AddressRole).toString();
    const auto sender = correspondent(name, address, names);
    const auto subject = item.data(RawSubjectRole).toString();
    const bool starred = item.data(StarRole).toBool(), read = item.data(ReadRole).toBool();
    const auto timestamp = item.data(TimestampRole);
    const auto stamp = timestamp.isValid()
        ? dateTime(QDateTime::fromMSecsSinceEpoch(timestamp.toLongLong()), mode, locale, today) : QString();
    const auto preview = item.data(PreviewRole).toString();
    item.setData(SenderRole, sender);
    item.setData(SubjectRole, starred ? QStringLiteral("★  ") + subject : subject);
    item.setData(StampRole, stamp);
    const auto heading = senderFirst ? sender + "\n" + subject : subject + "\n" + sender;
    const auto display = heading + "\n" + stamp + "\n" + preview;
    QString searchable = display;
    if (!name.isEmpty() && name != sender) searchable += "\n" + name;
    if (!address.isEmpty() && address != sender) searchable += "\n" + address;
    item.setText(searchable);
    QString announcement = read ? QString() : QObject::tr("Unread, ");
    if (starred) announcement += QObject::tr("Starred, ");
    item.setData(Qt::AccessibleTextRole, announcement + display);
}
}
