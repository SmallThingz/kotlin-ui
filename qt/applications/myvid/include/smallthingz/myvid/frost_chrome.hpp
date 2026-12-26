// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
// MyVid UI-only source; see qt/applications/myvid/LICENSE.txt.
#pragma once
#include <QtWidgets>
#include <functional>
#include <utility>

namespace smallthingz::myvid {
inline QPalette frostPalette(){return qApp->palette();}
inline QColor frostTint(const QPalette& p){auto c=p.color(QPalette::Window);c.setAlpha(148);return c;}
inline QColor frostStroke(const QPalette& p){auto c=p.color(QPalette::Mid);c.setAlpha(100);return c;}
inline void frostPanel(QPainter& painter,const QRect& rect,const QPalette& palette,const QRegion& tintOnly={}){
 painter.setRenderHint(QPainter::Antialiasing);painter.setBrush(frostTint(palette));painter.setPen(frostStroke(palette));painter.drawRoundedRect(QRectF(rect).adjusted(.5,.5,-.5,-.5),8,8);
 if(!tintOnly.isEmpty()){painter.save();painter.setClipRegion(tintOnly,Qt::IntersectClip);auto tint=palette.color(QPalette::Window);tint.setAlpha(255);painter.setBrush(tint);painter.setPen(frostStroke(palette));painter.drawRoundedRect(QRectF(rect).adjusted(.5,.5,-.5,-.5),8,8);painter.restore();}
}
class FrostBar:public QWidget{public:using QWidget::QWidget;protected:void paintEvent(QPaintEvent*)override{QPainter p(this);const auto material=frostPalette();p.fillRect(rect(),frostTint(material));p.fillRect(QRectF(0,0,width(),1),frostStroke(material));}};
class FrostOverlay final:public QWidget{
public:using QWidget::QWidget;
protected:void paintEvent(QPaintEvent*)override{QPainter p(this);frostPanel(p,rect(),frostPalette());}
};
class FrostLabel:public QLabel {
public: explicit FrostLabel(QWidget* parent):QLabel(parent){setAutoFillBackground(false);setForegroundRole(QPalette::WindowText);setContentsMargins(9,5,9,5);}
protected: void paintEvent(QPaintEvent* e)override{{QPainter p(this);frostPanel(p,rect(),frostPalette(),property("myvidTintOverlap").value<QRegion>());}QLabel::paintEvent(e);}
};
class MenuRow final:public QPushButton {
 bool marked=false,sub=false;int symbol=0;
public:
 MenuRow(const QIcon& icon,const QString& label,bool checked=false,bool submenu=false,int glyph=0):QPushButton(icon,label),marked(checked),sub(submenu),symbol(glyph){setFlat(true);setAutoDefault(false);setDefault(false);setMouseTracking(true);}
 QSize sizeHint()const override{return QSize(qMax(112,fontMetrics().horizontalAdvance(text())+68),qMax(32,fontMetrics().height()+12));}
 QSize minimumSizeHint()const override{return QSize(100,sizeHint().height());}
protected:
 void paintEvent(QPaintEvent*)override{
  QPainter p(this);p.setRenderHint(QPainter::Antialiasing);
  const bool keyboard=property("myvidKeyboardCurrent").toBool();
  if(isEnabled()&&(underMouse()||isDown()||keyboard||property("myvidCascadeOpen").toBool())){auto c=palette().color(QPalette::Highlight);c.setAlpha(isDown()?95:56);p.setPen(Qt::NoPen);p.setBrush(c);p.drawRoundedRect(rect().adjusted(2,1,-2,-1),6,6);}
  const auto group=isEnabled()?QPalette::Active:QPalette::Disabled;
  if(symbol){
   p.save();p.translate(9,(height()-18)/2);p.setPen(QPen(palette().color(group,QPalette::WindowText),1.4,Qt::SolidLine,Qt::RoundCap,Qt::RoundJoin));
   if(symbol==1){p.drawEllipse(QRectF(2,2,14,14));p.drawEllipse(QRectF(6,2,6,14));p.drawLine(QPointF(2.4,9),QPointF(15.6,9));}
   else{p.drawLine(QPointF(9,3),QPointF(9,15));p.drawLine(QPointF(3,9),QPointF(15,9));}
   p.restore();
  }else icon().paint(&p,QRect(9,(height()-18)/2,18,18),Qt::AlignCenter,isEnabled()?QIcon::Normal:QIcon::Disabled);
  p.setPen(palette().color(group,QPalette::WindowText));
  QRect label=rect().adjusted(36,0,-28,0);
  p.drawText(label,Qt::AlignLeft|Qt::AlignVCenter,fontMetrics().elidedText(text(),Qt::ElideRight,label.width()));
  if(marked||sub)p.drawText(QRect(width()-26,0,22,height()),Qt::AlignCenter,sub?(property("myvidCascadeLeft").toBool()?QStringLiteral("‹"):QStringLiteral("›")):QStringLiteral("✓"));
 }
};
// One child hint with a caller-owned geometry callback, not a renderer.
class FrostHints final : public QObject {
 QPointer<QWidget> host,owner; QPointer<QLabel> label; QTimer expiry;QString hintText;QSize hintHost;QFont hintFont;bool presentationEnabled=true;
 std::function<void(QRect)> blur;
public:
 FrostHints(QWidget* h,QObject* parent,std::function<void(QRect)> cb):QObject(parent),host(h),blur(std::move(cb)) {
  expiry.setSingleShot(true);connect(&expiry,&QTimer::timeout,this,[this]{hideTip();});qApp->installEventFilter(this);
 }
 ~FrostHints() override {qApp->removeEventFilter(this);}
 void setPresentationEnabled(bool enabled){presentationEnabled=enabled;if(!enabled)hideTip();}
 void hideTip(){expiry.stop();if(!label||label->isHidden())return;label->hide();owner.clear();blur({});}
 void raiseTip(){if(label&&!label->isHidden())label->raise();}
 QRect visibleRect()const{return label&&!label->isHidden()?label->geometry():QRect();}
 void setTintOverlap(const QRegion& lower){if(!label||label->isHidden())return;const auto rect=label->geometry();const auto overlap=(lower&QRegion(rect)).translated(-rect.topLeft());if(label->property("myvidTintOverlap").value<QRegion>()!=overlap){label->setProperty("myvidTintOverlap",QVariant::fromValue(overlap));label->update();}}
 void showTip(QWidget* anchor,QPoint global,const QString& text){
  if(!presentationEnabled||text.isEmpty()||!anchor||!anchor->isVisible()||!host||!host->isVisible()){hideTip();return;}
  if(!label){label=new FrostLabel(host);label->setObjectName("myvidHint");label->setTextFormat(Qt::PlainText);label->setWordWrap(false);label->setAttribute(Qt::WA_TransparentForMouseEvents);label->setFocusPolicy(Qt::NoFocus);}
  const bool wasVisible=!label->isHidden(),ownerChanged=owner!=anchor;owner=anchor;
  const int maxW=qMin(340,host->width()-12);if(maxW<=20||host->height()<30){hideTip();return;}
  if(hintText!=text||hintHost!=host->size()||hintFont!=label->font()){
   hintText=text;hintHost=host->size();hintFont=label->font();
   const auto metrics=label->fontMetrics();QStringList rows;int contentW=0;
   for(const auto& part:text.left(512).split('\n')){
    const auto line=part.simplified();if(line.isEmpty())continue;if(rows.size()>=3)break;
    auto fitted=metrics.elidedText(line,Qt::ElideRight,qMax(1,maxW-20));contentW=qMax(contentW,metrics.horizontalAdvance(fitted));rows.append(fitted);
   }
   if(rows.isEmpty()){hintText.clear();hideTip();return;}
   const auto clean=rows.join('\n');const int w=qBound(20,contentW+20,maxW),h=qMin(host->height()-12,int(rows.size())*metrics.lineSpacing()+12);
   if(label->text()!=clean)label->setText(clean);if(label->size()!=QSize(w,h))label->setFixedSize(w,h);
  }
  const auto pos=host->mapFromGlobal(global),top=anchor->mapTo(host,QPoint());int x=pos.x()-label->width()/2,y=top.y()-label->height()-5;
  if(y<6)y=top.y()+anchor->height()+5;
  x=qBound(6,x,qMax(6,host->width()-label->width()-6));y=qBound(6,y,qMax(6,host->height()-label->height()-6));
  QRect rect(QPoint(x,y),label->size());const bool moved=rect!=label->geometry();if(moved)label->setGeometry(rect);if(!wasVisible)label->show();if(!wasVisible||ownerChanged)label->raise();if(moved||!wasVisible)blur(rect);expiry.start(anchor->toolTipDuration()>0?anchor->toolTipDuration():6000);
 }
protected:
 bool eventFilter(QObject* obj,QEvent* e) override {
  auto w=qobject_cast<QWidget*>(obj);if(!w||!host)return false;auto type=e->type();
  if(type==QEvent::ToolTip&&host->isAncestorOf(w)){
   auto help=static_cast<QHelpEvent*>(e);QString text=w->toolTip();
   if(auto view=qobject_cast<QAbstractItemView*>(w->parentWidget());view&&view->viewport()==w){auto v=view->indexAt(help->pos()).data(Qt::ToolTipRole);if(v.isValid())text=v.toString();}
   if(text.isEmpty()){hideTip();return false;}showTip(w,help->globalPos(),text);e->accept();return true;
  }
  if(label&&!label->isHidden()&&(type==QEvent::MouseButtonPress||type==QEvent::KeyPress||type==QEvent::Wheel||type==QEvent::WindowDeactivate||(type==QEvent::Leave&&w==owner.data())||(type==QEvent::Hide&&(w==host.data()||w==owner.data()||(owner&&w->isAncestorOf(owner.data()))))||(type==QEvent::Resize&&w==host.data())||(type==QEvent::Destroy&&w==owner.data())))hideTip();
  return false;
 }
};
} // namespace smallthingz::myvid
