// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
#include <smallthingz/myvid/player_chrome.hpp>
#define CHECK(c) do { if (!(c)) qFatal("Failed: " #c); } while(false)
using namespace smallthingz::myvid;
int main(int argc,char** argv){
 QApplication app(argc,argv);app.setStyle("Fusion");
 QPointer<QWidget> barGuard,seekGuard,osdGuard;
 {
  QWidget host;host.resize(1200,360);
  auto* seek=new QSlider(Qt::Horizontal);seek->setFixedHeight(20);
  const auto chrome=makeTransportChrome(&host,seek,{QStringLiteral("Ready"),QStringLiteral("Remaining"),QStringLiteral("Speed")});
  const auto& c=chrome.layout;
  const auto status=makeStatusOverlayChrome(&host,QStringLiteral("Restart"),QStringLiteral("Restart tip"));
  barGuard=c.bar;seekGuard=seek;osdGuard=status.host;
  CHECK(c.bar->parentWidget()==&host&&status.host->parentWidget()==&host);
  CHECK(!c.bar->isAncestorOf(status.status)&&c.bar->isAncestorOf(seek));
  CHECK(c.bar->objectName()=="transport"&&status.host->objectName()=="statusOverlay");
  CHECK(c.bar->layout()->contentsMargins()==QMargins(16,8,16,10));
  CHECK(c.bar->layout()->spacing()==3&&c.bar->layout()->count()==4);
  CHECK(c.metaRow->spacing()==4&&c.metaRow->itemAt(0)->widget()==c.titleLabel);
  CHECK(c.titleLabel->objectName()=="mediaTitle"&&c.titleLabel->minimumWidth()==0&&c.titleLabel->text()=="Ready");
  CHECK(c.titleLabel->sizePolicy().horizontalPolicy()==QSizePolicy::Ignored&&c.titleLabel->isFlat());
  auto* timeline=c.bar->layout()->itemAt(1)->layout();CHECK(timeline&&timeline->count()==3&&timeline->spacing()==6);
  CHECK(timeline->itemAt(0)->widget()==chrome.time&&timeline->itemAt(1)->widget()==seek&&timeline->itemAt(2)->widget()==chrome.endTime);
  CHECK(chrome.time->contentsMargins()==QMargins(6,0,6,0)&&chrome.time->textFormat()==Qt::PlainText);
  CHECK(chrome.endTime->objectName()=="timeEnd"&&chrome.endTime->toolTip()=="Remaining"&&chrome.endTime->text()=="0:00");
  CHECK(chrome.speedButton->objectName()=="speedControl"&&chrome.speedButton->toolTip()=="Speed"&&chrome.speedButton->text()==QStringLiteral("1.0×"));
  CHECK(chrome.volume->minimum()==0&&chrome.volume->maximum()==200&&chrome.volume->value()==100&&chrome.volume->width()==64);
  CHECK(chrome.volume->focusPolicy()==Qt::NoFocus&&chrome.volume->toolTip()=="Volume: 100%");
  auto* left=c.leftControls->layout();auto* audio=c.audioControls->layout();auto* aux=c.auxControls->layout();
  CHECK(left->count()==4&&audio->count()==3&&aux->count()==4&&c.rightGroup->count()==2);
  CHECK(left->itemAt(0)->widget()==chrome.openButton&&left->itemAt(1)->widget()==chrome.previousButton&&left->itemAt(2)->widget()==chrome.playButton&&left->itemAt(3)->widget()==chrome.nextButton);
  CHECK(audio->itemAt(0)->widget()==chrome.speedButton&&audio->itemAt(1)->widget()==chrome.muteButton&&audio->itemAt(2)->widget()==chrome.volume);
  CHECK(aux->itemAt(0)->widget()==chrome.queueButton&&aux->itemAt(1)->widget()==chrome.subtitleButton&&aux->itemAt(2)->widget()==chrome.fullscreenButton&&aux->itemAt(3)->widget()==chrome.moreButton);
  CHECK(chrome.playButton->accessibleName()=="Play / pause (Space)"&&chrome.playButton->size()==QSize(34,34));
  CHECK(status.host->layout()->contentsMargins()==QMargins(10,5,10,5)&&status.host->layout()->spacing()==4);
  CHECK(status.status->objectName()=="status"&&status.status->textFormat()==Qt::PlainText&&status.status->wordWrap());
  CHECK(status.osd->alignment()==Qt::AlignCenter&&status.osd->wordWrap()&&status.restart->text()=="Restart"&&status.restart->toolTip()=="Restart tip");
  CHECK(status.host->isHidden()&&status.status->isHidden()&&status.restart->isHidden()&&status.osd->isHidden());
  CHECK(c.extraHost->isHidden()&&c.controlRow->count()==3&&c.controlRow->itemAt(1)->spacerItem());
  bool wide=false,compact=false;
  auto groups=[&]{return c.leftControls->sizeHint().width()+c.audioControls->sizeHint().width()+c.auxControls->sizeHint().width()+3;};
  host.resize(groups()+300,360);host.show();c.bar->resize(host.width(),c.bar->sizeHint().height());c.bar->show();QCoreApplication::processEvents();
  reflowTransport(&host,c,wide,compact);CHECK(wide&&!compact&&c.controlRow->itemAt(1)->widget()==c.titleLabel&&c.metaHost->isHidden());
  CHECK(c.rightGroup->itemAt(1)->widget()==c.auxControls&&c.controlRow->itemAt(2)->widget()==c.rightControls);
  host.resize(groups()+40,360);reflowTransport(&host,c,wide,compact);CHECK(!wide&&!compact&&!c.metaHost->isHidden()&&c.metaRow->itemAt(0)->widget()==c.titleLabel&&c.controlRow->itemAt(1)->spacerItem());
  host.resize(qMax(1,groups()+39),360);reflowTransport(&host,c,wide,compact);CHECK(!wide&&compact&&!c.extraHost->isHidden());
  CHECK(c.bar->layout()->contentsMargins()==QMargins(8,8,8,10)&&c.controlRow->itemAt(2)->widget()==c.auxControls&&c.extraRow->itemAt(0)->widget()==c.rightControls);
  CHECK(c.rightGroup->count()==1&&c.bar->isAncestorOf(seek)&&status.host->isHidden());
  host.resize(groups()+300,360);reflowTransport(&host,c,wide,compact);CHECK(wide&&!compact&&c.extraHost->isHidden()&&c.metaHost->isHidden());
  CHECK(c.bar->layout()->contentsMargins()==QMargins(16,8,16,10)&&c.rightGroup->itemAt(1)->widget()==c.auxControls&&c.controlRow->itemAt(1)->widget()==c.titleLabel&&c.controlRow->itemAt(2)->widget()==c.rightControls);
  CHECK(c.bar->isAncestorOf(seek)&&timeline->itemAt(1)->widget()==seek&&status.host->isHidden());
 }
 CHECK(barGuard.isNull()&&seekGuard.isNull()&&osdGuard.isNull());
 qInfo("MYVID_SHARED_TRANSPORT_LAYOUT_AND_OWNERSHIP_PASS");
}
