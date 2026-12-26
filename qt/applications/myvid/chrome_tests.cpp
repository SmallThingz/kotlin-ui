// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
#include <smallthingz/myvid/frost_chrome.hpp>
#include <smallthingz/myvid/transport_controls.hpp>
#include <smallthingz/myvid/subtitle_label.hpp>
#include <smallthingz/myvid/application_styles.hpp>
#include <smallthingz/myvid/timeline_paint.hpp>
#include <QCryptographicHash>
#include <array>
#include <limits>
#define CHECK(c) do { if (!(c)) qFatal("Failed: " #c); } while(false)
using namespace smallthingz::myvid;
// Frozen pre-extraction MyVid visual oracle; test-only, never linked by apps.
static void previousTimeline(QPainter& p,const QPalette& palette,const TimelineTrack& geometry,
                             qreal height,const TimelineVisualState& state,
                             const QVector<QPair<double,double>>& cacheRanges){
  p.setRenderHint(QPainter::Antialiasing);p.setPen(Qt::NoPen);
  const auto duration=state.duration;
  const qreal y=height/2.0;
  auto fraction=[&](double seconds){return duration>0&&std::isfinite(seconds)?qBound(0.,seconds,duration)/duration:0.;};
  const auto played=fraction(state.position);
  const auto center=QPointF(geometry.x(played),y);
  const QRectF groove=geometry.between(0.,1.,y-2,4);
  if(!groove.isEmpty()){
   QPainterPath shape;shape.addRoundedRect(groove,2,2);
   p.fillPath(shape,palette.color(QPalette::Mid));
   p.save();p.setClipPath(shape);
   p.fillRect(geometry.between(0.,played,y-2,4),palette.color(QPalette::Highlight));
   // Retain the played/unplayed color distinction beneath cache.
   auto retained=palette.color(QPalette::WindowText);retained.setAlpha(state.staleRanges?40:state.estimatedRanges?80:125);
   for(const auto& range:cacheRanges){
    if(!std::isfinite(range.first)||!std::isfinite(range.second)||range.second<=range.first)continue;
    const auto area=geometry.between(fraction(range.first),fraction(range.second),y-2,4);
    if(!area.isEmpty())p.fillRect(area,retained);
   }
   p.restore();
  }
  p.setBrush(palette.color(QPalette::Highlight));
  if(state.previewing){p.setPen(QPen(palette.color(QPalette::Highlight),2));p.setBrush(palette.color(QPalette::Window));p.drawEllipse(center,5,5);}
  else{const auto radius=state.hovered||state.sliderDown?6:4;p.drawEllipse(center,radius,radius);}
}
static QImage drawTimelineFixture(const QPalette& palette,int width,qreal dpr,bool reverse,
                                 const TimelineVisualState& state,
                                 const QVector<QPair<double,double>>& ranges,bool legacy){
 QImage image(qMax(1,qRound(width*dpr)),qMax(1,qRound(20*dpr)),QImage::Format_ARGB32_Premultiplied);
 image.setDevicePixelRatio(dpr);image.fill(Qt::transparent);
 QPainter p(&image);const TimelineTrack track(width,reverse);
 if(legacy)previousTimeline(p,palette,track,20.,state,ranges);
 else paintTimeline(p,palette,track,20.,state,ranges);
 p.end();return image;
}
static void checkStaticStylesAndTimeline(const QPalette& palette){
 CHECK(QCryptographicHash::hash(applicationStyleSheet().toUtf8(),QCryptographicHash::Sha256).toHex()==QByteArrayLiteral("c7959787845ff29a22ce1b9837888e84fbee393112a918e110a51cb7fe350809"));
 CHECK(QCryptographicHash::hash(frostPopupStyleSheet().toUtf8(),QCryptographicHash::Sha256).toHex()==QByteArrayLiteral("85aea863e8381a544fedb568ab0539c52563ecafd534624b3782b7c453620e48"));
 const auto nan=std::numeric_limits<double>::quiet_NaN();
 const QVector<QPair<double,double>> ranges{{0.,4.},{5.,12.},{70.,85.},{90.,60.},{nan,30.},{100.,105.}};
 const QVector<QPair<double,double>> empty;
 const std::array<TimelineVisualState,8> states{{
  {100.,30.,false,false,false,false,false},
  {100.,63.,false,true,false,true,false},
  {100.,7.,false,false,true,false,false},
  {100.,49.,true,false,true,true,false},
  {100.,80.,false,false,false,true,true},
  {0.,12.,false,false,false,false,false},
  {100.,nan,false,false,false,false,false},
  {100.,200.,false,true,false,false,false}
 }};
 int cases=0;
 for(const auto& state:states)for(int width:{3,120,641})for(qreal dpr:{1.,1.25,2.})for(bool rtl:{false,true}){
  for(const auto* sample:{&empty,&ranges}){
   const auto expected=drawTimelineFixture(palette,width,dpr,rtl,state,*sample,true);
   const auto actual=drawTimelineFixture(palette,width,dpr,rtl,state,*sample,false);
   CHECK(actual==expected);
   ++cases;
  }
 }
 CHECK(cases==288);
 qInfo("MYVID_SHARED_STATIC_STYLE_TIMELINE_PARITY_PASS cases=%d",cases);
}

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
 checkStaticStylesAndTimeline(app.palette());
 qInfo("MYVID_SHARED_CHROME_PASS dpr=%g",caption.devicePixelRatio());
}
