// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
#include <smallthingz/myvid/frost_chrome.hpp>
#include <smallthingz/myvid/transport_controls.hpp>
#include <smallthingz/myvid/subtitle_label.hpp>
#include <limits>
#define CHECK(c) do { if (!(c)) qFatal("Failed: " #c); } while(false)
using namespace smallthingz::myvid;
int main(int argc,char **argv){
 QApplication app(argc,argv);
 app.setStyle("Fusion");
 auto palette=app.palette();palette.setColor(QPalette::Window,QColor(20,40,60));
 palette.setColor(QPalette::Mid,QColor(110,120,130));app.setPalette(palette);
 CHECK(frostTint(palette)==QColor(20,40,60,148));
 CHECK(frostStroke(palette)==QColor(110,120,130,100));
 QImage glass(100,60,QImage::Format_ARGB32_Premultiplied);glass.fill(Qt::transparent);
 QPainter paint(&glass);frostPanel(paint,glass.rect(),palette,QRegion(QRect(45,20,10,20)));paint.end();
 CHECK(glass.pixelColor(25,30).alpha()==148);
 CHECK(glass.pixelColor(50,30).alpha()==255);
 MenuRow menu(QIcon(),QStringLiteral("Queue"),true,true);
 CHECK(menu.sizeHint().width()>=112 && menu.sizeHint().height()>=32);
 IconButton icon("play","Play");CHECK(icon.accessibleName()=="Play");
 QWidget host;host.resize(320,180);QPushButton anchor("Info",&host);anchor.setGeometry(100,70,64,30);
 host.show();anchor.show();QCoreApplication::processEvents();
 int receipts=0;QRect last;
 FrostHints hints(&host,nullptr,[&](QRect r){++receipts;last=r;});
 hints.showTip(&anchor,anchor.mapToGlobal(anchor.rect().center()),QStringLiteral("Fixture hint"));
 CHECK(!hints.visibleRect().isEmpty()&&host.rect().contains(hints.visibleRect())&&last==hints.visibleRect()&&receipts==1);
 hints.hideTip();CHECK(hints.visibleRect().isEmpty()&&last.isEmpty()&&receipts==2);
 hints.hideTip();CHECK(receipts==2);
 hints.setPresentationEnabled(false);
 hints.showTip(&anchor,anchor.mapToGlobal(anchor.rect().center()),QStringLiteral("Disabled"));
 CHECK(hints.visibleRect().isEmpty()&&receipts==2);
 auto fmt=TimelineClockFormat::forSource(7320.);
 CHECK(fmt.hours&&fmt.leading>=2);
 auto fixed=timelineClockFont(app.font());CHECK(fmt.width(fixed,&host)>0);
 CHECK(fmt.text(1.,true).size()==fmt.text(7210.,true).size());
 TimelineTrack ltr(120),rtl(120,true),tiny(3);
 CHECK(ltr.x(0.)==rtl.x(1.)&&ltr.x(1.)==rtl.x(0.));
 CHECK(ltr.fraction(ltr.x(.25))==.25&&rtl.fraction(rtl.x(.25))==.25&&tiny.span==0.);
 SubtitleLabel subtitle(&host);
 CHECK(subtitle.outlineWidth()==1.5);
 subtitle.appearance(Qt::white,Qt::transparent,Qt::black,99.);
 CHECK(subtitle.outlineWidth()==5.);
 subtitle.appearance(Qt::white,Qt::transparent,Qt::black,std::numeric_limits<double>::quiet_NaN());
 CHECK(subtitle.outlineWidth()==1.5);
 CHECK(subtitle.contentsMargins()==QMargins(10,5,10,5));
 subtitle.resize(240,80);
 subtitle.show();
 const auto empty=subtitle.grab();
 subtitle.setText(QStringLiteral("Caption"));
 const auto caption=subtitle.grab();
 CHECK(caption.deviceIndependentSize()==subtitle.size());
 CHECK(caption.toImage()!=empty.toImage());
 qInfo("MYVID_SHARED_CHROME_PASS dpr=%g",caption.devicePixelRatio());
}
