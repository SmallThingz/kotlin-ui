#include <smallthingz/icon_theme.hpp>
#include <QCoreApplication>
#include <QFile>
#include <QTemporaryDir>

#define CHECK(expr) do { if (!(expr)) qFatal("Failed: " #expr); } while (false)

int main(int argc, char **argv)
{
    using namespace smallthingz;
    QTemporaryDir fixture;
    CHECK(fixture.isValid());
    const auto user = fixture.filePath("user");
    const auto system = fixture.filePath("system");
    CHECK(qputenv("XDG_CONFIG_HOME", QFile::encodeName(user)));
    CHECK(qputenv("XDG_CONFIG_DIRS", QFile::encodeName(system)));
    QCoreApplication app(argc, argv);

    const QStringList roots{fixture.filePath("first"), fixture.filePath("second")};
    const auto install = [](const QString &dir) {
        CHECK(QDir().mkpath(dir));
        QFile index(dir + "/index.theme");
        CHECK(index.open(QIODevice::WriteOnly));
    };
    install(roots.last() + "/custom");
    install(roots.first() + "/bad\\name");
    install(roots.first() + "/breeze-dark");
    install(roots.first());
    install(fixture.path());
    CHECK(QDir().mkpath(roots.first() + "/broken/index.theme"));
    CHECK(installedIconTheme("custom", roots) == "custom");
    for (const auto &name : QStringList{"", ".", "..", "../second/custom", "..\\second\\custom",
                                         "bad\\name", "broken", "missing", "breeze"})
        CHECK(installedIconTheme(name, roots).isEmpty());

    QPalette live;
    live.setColor(QPalette::Window, Qt::white);
    live.setColor(QPalette::WindowText, Qt::black);
    CHECK(matchingIconTheme(installedIconTheme("breeze", roots), roots, live).isEmpty());
    CHECK(matchingIconTheme("breeze-dark", roots, live) == "breeze-dark");
    install(roots.last() + "/breeze");
    CHECK(matchingIconTheme("breeze-dark", roots, live) == "breeze");
    live.setColor(QPalette::Window, Qt::black);
    CHECK(matchingIconTheme("breeze-dark", roots, live) == "breeze");
    live.setColor(QPalette::WindowText, Qt::white);
    CHECK(matchingIconTheme("breeze", roots, live) == "breeze-dark");
    CHECK(matchingIconTheme("breeze-dark", roots, live) == "breeze-dark");
    CHECK(matchingIconTheme("custom", roots, live) == "custom");
    CHECK(QFile::remove(roots.first() + "/breeze-dark/index.theme"));
    CHECK(matchingIconTheme("breeze", roots, live) == "breeze");

#ifdef Q_OS_LINUX
    const auto configure = [](const QString &dir, const QString &name) {
        CHECK(QDir().mkpath(dir));
        QSettings settings(dir + "/kdeglobals", QSettings::IniFormat);
        settings.setValue("Icons/Theme", name);
        settings.sync();
        CHECK(settings.status() == QSettings::NoError);
    };
    configure(system, "custom");
    configure(user, "  ");
    CHECK(configuredIconTheme(roots) == "custom");
    configure(user, "missing");
    CHECK(configuredIconTheme(roots).isEmpty());
    configure(user, " breeze ");
    CHECK(configuredIconTheme(roots) == "breeze");
#endif
}
