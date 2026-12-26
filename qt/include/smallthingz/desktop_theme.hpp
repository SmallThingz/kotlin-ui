// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
// Source provenance: MyVid (MIT); see qt/licenses/MyVid-MIT.txt.
#pragma once
#include <QtWidgets>
#include <memory>
#include <utility>
#include <algorithm>

namespace smallthingz {
namespace detail {
// ThemeChange is synchronous: arbitrary widget handlers can destroy this
// button or another button from the snapshot. Fence all recipients before
// the first send and recheck after each handler before touching it again.
inline void refreshIconThemeButtons(){
 QList<QPointer<QAbstractButton>> buttons;
 for(auto* widget:QApplication::allWidgets())
  if(auto* button=qobject_cast<QAbstractButton*>(widget))buttons.append(QPointer<QAbstractButton>(button));
 for(const auto& button:buttons){
  if(!button)continue;
  QEvent changed(QEvent::ThemeChange);QCoreApplication::sendEvent(button.data(),&changed);
  if(button)button->update();
 }
}
} // namespace detail
struct DesktopThemeOptions {
 QStringList refreshedPopupNames;
 QStringList standaloneDesktopNames{QStringLiteral("mywm")};
};

// Qt's configured platform theme owns the live application palette.
// An installed, explicitly configured KDE icon theme takes precedence over
// GTK's Wayland fallback icon name. Only a standalone session may read KDE
// palette roles; never install an application-specific light/dark palette.
class DesktopTheme final : public QObject {
 std::unique_ptr<QFileSystemWatcher> watcher;
 std::unique_ptr<QTimer> debounce;
 QStringList configDirs;
 DesktopThemeOptions options;
 QString path;
 QPalette native,stylePalette;
 QFont styleFont;
 bool applied=false,styleQueued=false,styleRefreshing=false,paletteFallback=false,iconOverride=false;
 void scheduleStyles(){
  if(styleRefreshing||styleQueued||(qApp->palette()==stylePalette&&qApp->font()==styleFont))return;
  styleQueued=true;
  QTimer::singleShot(0,this,[this]{
   styleQueued=false;if(qApp->palette()==stylePalette&&qApp->font()==styleFont)return;
   stylePalette=qApp->palette();styleFont=qApp->font();styleRefreshing=true;
   // Qt's QSS caches inherited roles/font. A live platform transition
   // can otherwise leave old text/hover colors in an already-open panel.
   // Re-polish only on actual app palette/font changes, not per frame.
   QList<QPair<QPointer<QWidget>,QString>> popups;
   for(auto* widget:QApplication::allWidgets())if(options.refreshedPopupNames.contains(widget->objectName())&&!widget->styleSheet().isEmpty())popups.append({widget,widget->styleSheet()});
   const auto global=qApp->styleSheet();qApp->setStyleSheet({});
   for(auto& entry:popups)if(entry.first)entry.first->setStyleSheet({});
   qApp->setStyleSheet(global);
   for(auto& entry:popups)if(entry.first)entry.first->setStyleSheet(entry.second);
   stylePalette=qApp->palette();styleFont=qApp->font();styleRefreshing=false;
  });
 }
 void paths(){
  for(const auto& dir:configDirs){
   const auto file=QDir(dir).filePath("kdeglobals");
   if(QFileInfo(dir).isDir()&&!watcher->directories().contains(dir))watcher->addPath(dir);
   if(QFileInfo(file).isFile()&&!watcher->files().contains(file))watcher->addPath(file);
  }
 }
 QString configuredIcons()const{
  auto roots=QIcon::themeSearchPaths();
  for(const auto& root:QStandardPaths::locateAll(QStandardPaths::GenericDataLocation,"icons",QStandardPaths::LocateDirectory))
   if(!roots.contains(root))roots.append(root);
  for(const auto& dir:configDirs){
   const auto file=QDir(dir).filePath("kdeglobals");
   if(!QFileInfo(file).isReadable())continue;
   QSettings settings(file,QSettings::IniFormat);settings.sync();
   const auto name=settings.value("Icons/Theme").toString().trimmed();
   if(name.isEmpty())continue;
   if(name=="."||name==".."||name.contains('/')||name.contains('\\'))return {};
   for(const auto& root:roots)if(QFileInfo(QDir(root).filePath(name+"/index.theme")).isFile()){
    if(roots!=QIcon::themeSearchPaths())QIcon::setThemeSearchPaths(roots);
    return name;
   }
   return {}; // Invalid explicit preference: native fallback.
  }
  return {};
 }
 void applyIcons(){
  const auto before=QIcon::themeName(),configured=configuredIcons();
  if(!configured.isEmpty()){
   if(!iconOverride||before!=configured)QIcon::setThemeName(configured);
   iconOverride=true;
  }else if(iconOverride){
   QIcon::setThemeName({});iconOverride=false;
  }
  if(before==QIcon::themeName())return;
  // Native icon engines re-resolve with the new theme key. Repaint the
  // existing controls/menus exactly on a real icon theme transition.
  detail::refreshIconThemeButtons();
 }
 void apply(){
  applyIcons();
  paths(); // system settings may be atomically replaced
  if(!paletteFallback)return;
  auto palette=native;
  bool colors=false,window=false,foreground=false;
  if(QFileInfo(path).isReadable()){
   QSettings settings(path,QSettings::IniFormat);settings.sync();
   auto read=[&](const QString& key,QPalette::ColorRole role){
    auto value=settings.value(key);auto parts=value.toStringList();
    if(parts.size()!=3)parts=value.toString().split(',');
    if(parts.size()!=3)return false;
    bool a,b,c;const int r=parts[0].toInt(&a),g=parts[1].toInt(&b),bl=parts[2].toInt(&c);
    if(!a||!b||!c||r<0||r>255||g<0||g>255||bl<0||bl>255)return false;
    palette.setColor(role,QColor(r,g,bl));colors=true;return true;
   };
   window=read("Colors:Window/BackgroundNormal",QPalette::Window);
   foreground=read("Colors:Window/ForegroundNormal",QPalette::WindowText);
   read("Colors:View/BackgroundNormal",QPalette::Base);
   read("Colors:View/BackgroundAlternate",QPalette::AlternateBase);
   read("Colors:View/ForegroundNormal",QPalette::Text);
   read("Colors:Button/BackgroundNormal",QPalette::Button);
   read("Colors:Button/ForegroundNormal",QPalette::ButtonText);
   read("Colors:Selection/BackgroundNormal",QPalette::Highlight);
   read("Colors:Selection/ForegroundNormal",QPalette::HighlightedText);
   read("Colors:View/ForegroundLink",QPalette::Link);
  }
  // The frost border and subtle hover tones are relative to the actual
  // system colors, never a guessed fixed palette. If no readable window
  // roles exist, keep the platform's default derived roles.
  if(window&&foreground){
   const auto base=palette.color(QPalette::Window),fg=palette.color(QPalette::WindowText);
   auto blend=[&](int n){return QColor((base.red()*(100-n)+fg.red()*n)/100,(base.green()*(100-n)+fg.green()*n)/100,(base.blue()*(100-n)+fg.blue()*n)/100);};
   palette.setColor(QPalette::Mid,blend(25));palette.setColor(QPalette::Midlight,blend(12));
  }
  if((colors||applied)&&qApp->palette()!=palette)qApp->setPalette(palette);
  applied=colors;
 }
public:
 // Connect once after the application's initial style setup. The native
 // palette stays owned by Qt; only stylesheet caches are refreshed.
 void trackStyles(){
  stylePalette=qApp->palette();styleFont=qApp->font();
  QObject::connect(qApp,&QGuiApplication::paletteChanged,this,[this]{scheduleStyles();});
  QObject::connect(qApp,&QGuiApplication::fontChanged,this,[this]{scheduleStyles();});
 }
 explicit DesktopTheme(DesktopThemeOptions value={}):options(std::move(value)){
  const auto desktop=qEnvironmentVariable("XDG_CURRENT_DESKTOP").toLower();
  const auto desktops=desktop.split(':');
  const bool standalone=desktop.isEmpty()||std::any_of(options.standaloneDesktopNames.cbegin(),options.standaloneDesktopNames.cend(),
   [&](const QString& name){return desktops.contains(name.toLower());});
  paletteFallback=qEnvironmentVariable("QT_QPA_PLATFORMTHEME").isEmpty()&&standalone;
  configDirs=QStandardPaths::standardLocations(QStandardPaths::GenericConfigLocation);
  const auto dir=QStandardPaths::writableLocation(QStandardPaths::GenericConfigLocation);
  if(!dir.isEmpty())path=QDir(dir).filePath("kdeglobals");
  native=qApp->palette();
  watcher=std::make_unique<QFileSystemWatcher>();debounce=std::make_unique<QTimer>();debounce->setSingleShot(true);
  QObject::connect(debounce.get(),&QTimer::timeout,this,[this]{apply();});
  auto changed=[this]{debounce->start(100);};
  QObject::connect(watcher.get(),&QFileSystemWatcher::fileChanged,this,changed);
  QObject::connect(watcher.get(),&QFileSystemWatcher::directoryChanged,this,changed);
  apply();
 }
};

} // namespace smallthingz
