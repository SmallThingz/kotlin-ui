// Derived from MyFM, MyTed and MyTerm (MIT). See LICENSE-myted.
#pragma once
#include <QDir>
#include <QFileInfo>
#include <QPalette>
#include <QSettings>
#include <QStandardPaths>
#include <QStringList>

namespace smallthingz {
// Empty means that the application should defer to its native platform theme.
inline QString installedIconTheme(const QString &name, const QStringList &roots)
{
    if (name.isEmpty() || name == "." || name == ".." || name.contains('/') || name.contains('\\'))
        return {};
    for (const auto &root : roots)
        if (QFileInfo(QDir(root).filePath(name + "/index.theme")).isFile())
            return name;
    return {};
}

inline QString configuredIconTheme(const QStringList &roots)
{
    const auto locations = QStandardPaths::standardLocations(QStandardPaths::GenericConfigLocation);
    for (const auto &location : locations) {
        QSettings settings(QDir(location).filePath("kdeglobals"), QSettings::IniFormat);
        const auto name = settings.value("Icons/Theme").toString().trimmed();
        // An invalid explicit preference still shadows lower-priority files.
        if (!name.isEmpty())
            return installedIconTheme(name, roots);
    }
    return {};
}

// Use after applying a fallback palette. The configured name has already
// been validated, so probe only a different, contrasting variant.
inline QString matchingIconTheme(const QString &installed, const QStringList &roots,
                                 const QPalette &palette)
{
    if (installed != "breeze" && installed != "breeze-dark")
        return installed;
    const bool dark = palette.color(QPalette::Window).lightness()
                    < palette.color(QPalette::WindowText).lightness();
    const auto variant = dark ? QStringLiteral("breeze-dark") : QStringLiteral("breeze");
    if (variant == installed || installedIconTheme(variant, roots).isEmpty())
        return installed;
    return variant;
}
} // namespace smallthingz
