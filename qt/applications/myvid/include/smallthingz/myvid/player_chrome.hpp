// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
#pragma once
#include "frost_chrome.hpp"
#include "transport_controls.hpp"
#include <QtWidgets>

namespace smallthingz::myvid {

// Borrowed Qt children of the supplied host. The owner injects the private
// timeline and connects its actions. No backend, controller or GL ownership.
struct TransportLayoutView {
 QWidget *bar=nullptr,*metaHost=nullptr,*leftControls=nullptr,*rightControls=nullptr,
         *audioControls=nullptr,*auxControls=nullptr,*extraHost=nullptr;
 QPushButton* titleLabel=nullptr;
 QHBoxLayout *metaRow=nullptr,*controlRow=nullptr,*rightGroup=nullptr,*extraRow=nullptr;
};
struct TransportChrome {
 TransportLayoutView layout;
 QLabel* time=nullptr;
 QPushButton *endTime=nullptr,*speedButton=nullptr;
 IconButton *openButton=nullptr,*previousButton=nullptr,*playButton=nullptr,*nextButton=nullptr,
            *muteButton=nullptr,*queueButton=nullptr,*subtitleButton=nullptr,*fullscreenButton=nullptr,*moreButton=nullptr;
 QSlider* volume=nullptr;
};
struct TransportChromeText { QString readyTitle,toggleTime,speed; };

inline TransportChrome makeTransportChrome(QWidget* host,QSlider* injectedTimeline,const TransportChromeText& text){
 Q_ASSERT(host&&injectedTimeline);
 TransportChrome result;auto& c=result.layout;
 auto* bar=new FrostBar(host);c.bar=bar;bar->setObjectName("transport");
 auto controls=new QVBoxLayout(bar);controls->setContentsMargins(16,8,16,10);controls->setSpacing(3);
 c.metaHost=new QWidget(bar);c.metaRow=new QHBoxLayout(c.metaHost);c.metaRow->setContentsMargins(0,0,0,0);c.metaRow->setSpacing(4);
 c.titleLabel=new TransportTextButton(text.readyTitle);c.titleLabel->setObjectName("mediaTitle");c.titleLabel->setMinimumWidth(0);
 c.titleLabel->setSizePolicy(QSizePolicy::Ignored,QSizePolicy::Preferred);c.titleLabel->setCursor(Qt::PointingHandCursor);c.titleLabel->setFlat(true);
 c.metaRow->addWidget(c.titleLabel,1);controls->addWidget(c.metaHost);
 auto timeline=new QHBoxLayout;timeline->setSpacing(6);
 result.time=new QLabel("0:00");result.time->setObjectName("time");result.time->setAlignment(Qt::AlignRight|Qt::AlignVCenter);
 result.time->setContentsMargins(6,0,6,0);result.time->setTextFormat(Qt::PlainText);timeline->addWidget(result.time);
 timeline->addWidget(injectedTimeline,1);
 auto* end=new TransportTextButton("0:00");end->setTextAlignment(Qt::AlignRight|Qt::AlignVCenter);result.endTime=end;
 end->setObjectName("timeEnd");end->setFlat(true);end->setCursor(Qt::PointingHandCursor);end->setToolTip(text.toggleTime);
 timeline->addWidget(end);controls->addLayout(timeline);
 c.controlRow=new QHBoxLayout;c.controlRow->setSpacing(4);controls->addLayout(c.controlRow);
 c.leftControls=new QWidget(bar);c.rightControls=new QWidget(bar);c.audioControls=new QWidget(c.rightControls);c.auxControls=new QWidget(c.rightControls);c.extraHost=new QWidget(bar);
 auto left=new QHBoxLayout(c.leftControls);auto audio=new QHBoxLayout(c.audioControls);auto aux=new QHBoxLayout(c.auxControls);
 c.rightGroup=new QHBoxLayout(c.rightControls);c.extraRow=new QHBoxLayout(c.extraHost);
 for(auto g:{left,audio,aux,c.rightGroup,c.extraRow}){g->setContentsMargins(0,0,0,0);g->setSpacing(3);}
 c.rightGroup->addWidget(c.audioControls);c.rightGroup->addWidget(c.auxControls);c.extraRow->setAlignment(Qt::AlignRight);
 controls->addWidget(c.extraHost);c.extraHost->hide();
 c.controlRow->addWidget(c.leftControls);c.controlRow->addStretch(1);c.controlRow->addWidget(c.rightControls);
 auto button=[](QHBoxLayout* group,QString icon,QString tip){auto* b=new IconButton(icon,tip);group->addWidget(b);return b;};
 result.openButton=button(left,"open","Open files");result.previousButton=button(left,"prev","Previous");
 result.playButton=button(left,"play","Play / pause (Space)");result.nextButton=button(left,"next","Next");
 result.speedButton=new TransportTextButton("1.0×");result.speedButton->setObjectName("speedControl");
 result.speedButton->setFlat(true);result.speedButton->setCursor(Qt::PointingHandCursor);result.speedButton->setFocusPolicy(Qt::StrongFocus);
 result.speedButton->setToolTip(text.speed);audio->addWidget(result.speedButton);
 result.muteButton=button(audio,"volume","Mute / unmute (M)");
 result.volume=new QSlider(Qt::Horizontal);result.volume->setRange(0,200);result.volume->setValue(100);result.volume->setToolTip("Volume: 100%");
 result.volume->setFixedWidth(64);result.volume->setFocusPolicy(Qt::NoFocus);audio->addWidget(result.volume);
 result.queueButton=button(aux,"queue","Queue");result.subtitleButton=button(aux,"sub","Subtitles");
 result.fullscreenButton=button(aux,"full","Fullscreen (F)");result.moreButton=button(aux,"more","More options");
 return result;
}

struct StatusOverlayChrome {
 FrostOverlay* host=nullptr;
 QLabel *status=nullptr,*osd=nullptr;
 QPushButton* restart=nullptr;
};
inline StatusOverlayChrome makeStatusOverlayChrome(QWidget* videoHost,const QString& restartText,const QString& restartTip){
 Q_ASSERT(videoHost);
 StatusOverlayChrome result;
 auto* host=new FrostOverlay(videoHost);result.host=host;host->setObjectName("statusOverlay");
 auto osdLayout=new QVBoxLayout(host);osdLayout->setContentsMargins(10,5,10,5);osdLayout->setSpacing(4);
 auto statusRow=new QWidget(host);auto statusLayout=new QHBoxLayout(statusRow);statusLayout->setContentsMargins(0,0,0,0);statusLayout->setSpacing(6);
 result.status=new QLabel(statusRow);result.status->setObjectName("status");result.status->setTextFormat(Qt::PlainText);
 result.status->setWordWrap(true);result.status->hide();statusLayout->addWidget(result.status);
 result.restart=new QPushButton(QIcon::fromTheme("view-refresh"),restartText,statusRow);result.restart->hide();
 result.restart->setToolTip(restartTip);statusLayout->addWidget(result.restart);
 osdLayout->addWidget(statusRow);result.osd=new QLabel(host);result.osd->setTextFormat(Qt::PlainText);
 result.osd->setAlignment(Qt::AlignCenter);result.osd->setWordWrap(true);result.osd->hide();osdLayout->addWidget(result.osd);host->hide();
 return result;
}

// Reflow the same widgets with the original measured geometry. Caller
// retains its two visual state flags, lifetime and all controller wiring.
inline void reflowTransport(QWidget* videoHost,const TransportLayoutView& c,bool& wideTitle,bool& compactTransport){
 if(!c.controlRow||!c.metaRow||!c.rightGroup||!c.extraRow)return;
 const int groups=c.leftControls->sizeHint().width()+c.audioControls->sizeHint().width()+c.auxControls->sizeHint().width()+3;
 const bool compact=videoHost->width()<groups+40;const bool reflow=compact!=compactTransport;
 if(reflow){
  compactTransport=compact;
  if(compact){
   c.controlRow->removeWidget(c.rightControls);c.rightGroup->removeWidget(c.auxControls);
   c.controlRow->addWidget(c.auxControls);c.extraRow->addWidget(c.rightControls);
   c.extraHost->show();c.rightControls->show();c.auxControls->show();
  }else{
   c.controlRow->removeWidget(c.auxControls);c.extraRow->removeWidget(c.rightControls);
   c.rightGroup->addWidget(c.auxControls);c.controlRow->addWidget(c.rightControls);
   c.extraHost->hide();c.rightControls->show();c.auxControls->show();
  }
  c.bar->layout()->setContentsMargins(compact?8:16,8,compact?8:16,10);
 }
 const bool wide=!compact&&videoHost->width()>=groups+224;const bool titleMoved=wide!=wideTitle;
 if(titleMoved){wideTitle=wide;if(wide){c.metaRow->removeWidget(c.titleLabel);delete c.controlRow->takeAt(1);c.controlRow->insertWidget(1,c.titleLabel,1);}else{c.controlRow->removeWidget(c.titleLabel);c.controlRow->insertStretch(1,1);c.metaRow->insertWidget(0,c.titleLabel,1);}}
 const bool showMeta=!wide;if(c.metaHost->isHidden()==showMeta)c.metaHost->setVisible(showMeta);
 if(reflow||titleMoved){c.bar->layout()->invalidate();c.bar->layout()->activate();}
}

} // namespace smallthingz::myvid
