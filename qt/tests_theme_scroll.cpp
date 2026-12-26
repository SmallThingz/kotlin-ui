// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
#include <smallthingz/desktop_theme.hpp>
#include <smallthingz/thin_scroll_style.hpp>
#include <QTemporaryDir>
#include <QStyleOption>
#include <QImage>

#define CHECK(condition) do { if (!(condition)) qFatal("Failed: " #condition); } while (false)
class DeletingThemeButton final : public QPushButton {
public:
 QPointer<DeletingThemeButton> sibling;
 int* receipts=nullptr;
 bool armed=false;
protected:
 bool event(QEvent* event) override {
  if(armed&&event->type()==QEvent::ThemeChange){
   armed=false;++*receipts;
   if(sibling)delete sibling.data();
   delete this;
   return true;
  }
  return QPushButton::event(event);
 }
};
int main(int argc,char **argv) {
 QTemporaryDir fixture;
 CHECK(fixture.isValid());
 const QByteArray isolated=QFile::encodeName(fixture.path());
 qputenv("XDG_CONFIG_HOME",isolated);
 qputenv("XDG_CONFIG_DIRS",isolated);
 qputenv("XDG_DATA_HOME",isolated);
 qputenv("XDG_DATA_DIRS",isolated);
 qputenv("XDG_CURRENT_DESKTOP","smallthingz-test");
 QApplication app(argc,argv);
 app.setStyle("Fusion");
 smallthingz::DesktopThemeOptions options;
 options.refreshedPopupNames={QStringLiteral("frostPopup")};
 smallthingz::DesktopTheme theme(options);
 app.setStyleSheet(QStringLiteral("QWidget { color: palette(window-text); }"));
 QWidget popup;popup.setObjectName("frostPopup");
 popup.setStyleSheet(QStringLiteral("background: palette(window);"));
 const auto global=app.styleSheet(),local=popup.styleSheet();
 theme.trackStyles();
 auto palette=app.palette();palette.setColor(QPalette::Window,QColor(24,36,48));
 app.setPalette(palette);
 QCoreApplication::processEvents();
 CHECK(app.palette().color(QPalette::Window)==QColor(24,36,48));
 CHECK(app.styleSheet()==global && popup.styleSheet()==local);
 // Use the production dispatch helper with real QWidget handlers. Whichever
 // button receives ThemeChange first destroys both itself and the other
 // pending recipient. No subsequent raw-pointer update/send is legal.
 int themeReceipts=0;
 QPointer<DeletingThemeButton> a=new DeletingThemeButton,b=new DeletingThemeButton;
 a->sibling=b;b->sibling=a;a->receipts=b->receipts=&themeReceipts;a->armed=b->armed=true;
 smallthingz::detail::refreshIconThemeButtons();
 CHECK(a.isNull()&&b.isNull()&&themeReceipts==1);

 // Scoped exact native scrollbar geometry: no invisible arrow hit areas,
 // correct page direction and live palette-derived paint.
 smallthingz::ThinScrollStyle style(QStyleFactory::create("Fusion"));
 const auto check=[&](Qt::Orientation axis,bool upsideDown) {
  QStyleOptionSlider s;
  s.orientation=axis;s.upsideDown=upsideDown;
  s.rect=axis==Qt::Horizontal?QRect(0,0,100,6):QRect(0,0,6,100);
  s.minimum=0;s.maximum=100;s.pageStep=25;s.sliderPosition=50;
  s.palette=palette;s.state=QStyle::State_Enabled;
  const auto thumb=style.subControlRect(QStyle::CC_ScrollBar,&s,QStyle::SC_ScrollBarSlider);
  CHECK((axis==Qt::Horizontal?thumb.width():thumb.height())==20);
  CHECK(thumb.center()==s.rect.center());
  CHECK(style.hitTestComplexControl(QStyle::CC_ScrollBar,&s,thumb.center())==QStyle::SC_ScrollBarSlider);
  CHECK(style.subControlRect(QStyle::CC_ScrollBar,&s,QStyle::SC_ScrollBarAddLine).isEmpty());
  const auto lead=s.rect.topLeft();
  CHECK(style.hitTestComplexControl(QStyle::CC_ScrollBar,&s,lead)==(upsideDown?QStyle::SC_ScrollBarAddPage:QStyle::SC_ScrollBarSubPage));
  QImage first(s.rect.size(),QImage::Format_ARGB32_Premultiplied);first.fill(Qt::transparent);
  QPainter p(&first);style.drawComplexControl(QStyle::CC_ScrollBar,&s,&p);p.end();
  CHECK(first.pixelColor(thumb.center()).alpha()>first.pixelColor(lead).alpha());
  s.palette.setColor(QPalette::WindowText,QColor(210,30,100));
  QImage second(s.rect.size(),QImage::Format_ARGB32_Premultiplied);second.fill(Qt::transparent);
  QPainter q(&second);style.drawComplexControl(QStyle::CC_ScrollBar,&s,&q);q.end();
  CHECK(first.pixelColor(thumb.center())!=second.pixelColor(thumb.center()));
  s.maximum=s.minimum;
  CHECK(style.subControlRect(QStyle::CC_ScrollBar,&s,QStyle::SC_ScrollBarSlider)==s.rect);
 };
 CHECK(style.pixelMetric(QStyle::PM_ScrollBarExtent)==6);
 CHECK(style.pixelMetric(QStyle::PM_ScrollBarSliderMin)==20);
 for(auto direction:{Qt::Horizontal,Qt::Vertical})for(bool invert:{false,true})check(direction,invert);
 qInfo("SMALLTHINGZ_QT_THEME_SCROLL_PASS");
}
