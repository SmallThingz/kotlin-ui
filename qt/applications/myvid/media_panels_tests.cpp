// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
#include <smallthingz/myvid/queue_effects.hpp>
#include <smallthingz/myvid/subtitle_search_panel.hpp>
#include <smallthingz/myvid/subtitle_appearance_panel.hpp>
#include <smallthingz/myvid/settings_panels.hpp>
#include <smallthingz/myvid/menu_panels.hpp>
#include <array>
#define CHECK(c) do { if (!(c)) qFatal("Failed: " #c); } while(false)
using namespace smallthingz::myvid;
int main(int argc,char** argv){
 QApplication app(argc,argv);app.setStyle("Fusion");
 QPointer<QWidget> queueGuard,effectGuard,searchGuard,appearanceGuard,colorGuard,fontGuard,speedGuard,audioGuard,timingGuard,pasteGuard,infoGuard,menuGuard,nestedGuard;
 {
  QWidget host;
  const auto q=makeQueuePanel(&host);queueGuard=q.popup;
  CHECK(q.popup->parentWidget()==&host&&q.popup->testAttribute(Qt::WA_DeleteOnClose)&&q.popup->property("queue").toBool());
  CHECK(q.list->minimumSize()==QSize(340,180));
  const QString special=QStringLiteral("file name %\nraw.mkv");
  const std::array<QueueVisualRow,3> rows{{{QStringLiteral("Visible source"),QStringLiteral("myvid-pending:42"),false},
     {QString(),special,false},{QStringLiteral("Archive"),QStringLiteral("myvid-pending:43"),true}}};
  int calls=0;populateQueue(q.list,rows.size(),QStringLiteral(" (ZIP CRC pending)"),[&](qsizetype i){++calls;return rows[i];});
  CHECK(calls==3&&q.list->count()==3);
  CHECK(q.list->item(0)->text()=="Visible source"&&q.list->item(0)->data(Qt::UserRole).toString()=="myvid-pending:42");
  CHECK(q.list->item(1)->text()==special&&q.list->item(1)->data(Qt::UserRole).toString()==special);
  CHECK(q.list->item(2)->text()=="Archive (ZIP CRC pending)"&&q.list->item(2)->data(Qt::UserRole).toString()=="myvid-pending:43");
  q.list->setCurrentRow(2);CHECK(q.list->currentRow()==2);
  populateQueue(q.list,0,QString(),[](qsizetype){qFatal("empty row provider called");return QueueVisualRow{};});CHECK(q.list->count()==0);
  const auto effects=makeEffectsPanel(&host);effectGuard=effects.popup;
  CHECK(effects.popup->parentWidget()==&host&&effects.popup->testAttribute(Qt::WA_DeleteOnClose)&&effects.form->contentsMargins()==QMargins(12,12,12,12));
  const auto first=addEffectRow(effects,QStringLiteral("Brightness"),38),second=addEffectRow(effects,QStringLiteral("Gamma"),-7);
  CHECK(effects.form->rowCount()==2&&first.slider->minimum()==-100&&first.slider->maximum()==100&&first.slider->minimumWidth()==180);
  CHECK(first.value->width()==36&&first.slider->value()==38&&first.value->text()=="38");
  first.reset->click();CHECK(first.slider->value()==0&&first.value->text()=="0"&&second.slider->value()==-7&&second.value->text()=="-7");
  second.slider->setValue(83);CHECK(second.value->text()=="83");
  const auto panel=makeSubtitleSearchPanel(&host,{QStringLiteral("Synthetic title"),QStringLiteral("2"),QStringLiteral("7")},
      {"Download","Title placeholder","HI","Hash","Unavailable","Languages placeholder","Title","Movie hash","Languages","Season","Episode","Search","Download selected","Optional Sign In","Previous","Next","Page 1"});
  searchGuard=panel.popup;
  CHECK(panel.popup->parentWidget()==&host&&!panel.popup->testAttribute(Qt::WA_DeleteOnClose));
  CHECK(panel.query->objectName()=="subtitleQuery"&&panel.query->text()=="Synthetic title"&&panel.query->maxLength()==512);
  CHECK(panel.lang->text()=="en"&&panel.lang->placeholderText()=="Languages placeholder"&&panel.season->text()=="2"&&panel.episode->text()=="7");
  CHECK(panel.hash->objectName()=="subtitleMovieHash"&&panel.hash->isReadOnly()&&panel.hash->text().isEmpty()&&!panel.includeHash->isEnabled());
  CHECK(panel.hash->placeholderText()=="Unavailable"&&panel.includeHash->objectName()=="subtitleIncludeHash");
  CHECK(panel.search->objectName()=="subtitleSearchButton"&&panel.download->objectName()=="subtitleDownloadButton");
  CHECK(panel.results->objectName()=="subtitleResults"&&panel.results->minimumSize()==QSize(160,180));
  CHECK(!panel.download->isEnabled()&&!panel.previous->isEnabled()&&!panel.next->isEnabled()&&panel.pageLabel->text()=="Page 1");
  CHECK(panel.message->wordWrap()&&panel.account->text()=="Optional Sign In");
  const auto appearance=makeSubtitleAppearancePanel(&host,
      {85,100,QStringLiteral("Fixture font"),true,false,QColor(242,243,244),QColor(1,2,3),QColor(4,5,6),1.5,16,true},
      {"Top","Bottom","Bold","Italic"," px","Off","Font","Text size","Position","Text style","Text color","Outline width","Outline color","Background color","Background opacity","ASS","ASS help","Reset appearance"});
  appearanceGuard=appearance.popup;
  CHECK(appearance.popup->parentWidget()==&host&&appearance.popup->testAttribute(Qt::WA_DeleteOnClose)&&appearance.popup->property("subtitleSettings").toBool());
  CHECK(appearance.form->rowCount()==11&&appearance.scroll->widgetResizable()&&appearance.scroll->viewport()->objectName()=="popupViewport");
  CHECK(appearance.scroll->widget()->objectName()=="popupRows"&&appearance.form->horizontalSpacing()==12&&appearance.form->verticalSpacing()==6);
  CHECK(appearance.size->minimum()==25&&appearance.size->maximum()==400&&appearance.size->singleStep()==10&&appearance.size->value()==85);
  CHECK(appearance.position->value()==100&&appearance.position->minimumHeight()==24&&appearance.position->minimumWidth()==90);
  CHECK(appearance.fonts->objectName()=="subtitleFontPicker"&&appearance.fonts->text()=="Fixture font"&&appearance.bold->isChecked()&&!appearance.italic->isChecked());
  CHECK(appearance.foreground->text()=="#f2f3f4"&&appearance.background->text()=="#010203"&&appearance.outlineColor->text()=="#040506");
  CHECK(appearance.outline->objectName()=="subtitleOutlineWidth"&&appearance.outline->minimum()==0.&&appearance.outline->maximum()==5.&&appearance.outline->singleStep()==.5&&appearance.outline->value()==1.5&&appearance.outline->specialValueText()=="Off");
  CHECK(appearance.opacity->maximum()==255&&appearance.opacity->value()==16&&appearance.style->isChecked()&&appearance.style->toolTip()=="ASS help");
  QWidget geometryHost;geometryHost.resize(640,360);QWidget geometryBar(&geometryHost);geometryBar.resize(640,40);geometryHost.show();geometryBar.show();
  fitSubtitleAppearancePanel(appearance,&geometryHost,&geometryBar);
  const auto natural=appearance.form->sizeHint();
  CHECK(appearance.scroll->size()==QSize(qMin(616,qMax(300,natural.width()+18)),qMin(natural.height()+2,296)));
  const auto color=makeSubtitleColorPanel(&host,QColor(12,34,56),{"Color","Preview","Red","Green","Blue"});
  colorGuard=color.popup;
  CHECK(color.popup->testAttribute(Qt::WA_DeleteOnClose)&&color.hex->text()=="#0c2238"&&color.red->value()==12&&color.green->value()==34&&color.blue->value()==56);
  CHECK(color.swatch->styleSheet()=="background:#0c2238;border-radius:5px;"&&color.red->minimumWidth()==160);
  color.red->setValue(200);CHECK(color.hex->text()=="#c82238"&&color.swatch->styleSheet()=="background:#c82238;border-radius:5px;");
  CHECK(QMetaObject::invokeMethod(color.hex,"textEdited",Qt::DirectConnection,Q_ARG(QString,QStringLiteral("invalid"))));
  CHECK(color.red->value()==200&&color.green->value()==34&&color.blue->value()==56);
  CHECK(color.buttons->standardButtons()==(QDialogButtonBox::Ok|QDialogButtonBox::Cancel));
  const auto fonts=makeSubtitleFontPanel(&host,QStringLiteral("Find font"));
  fontGuard=fonts.popup;
  CHECK(fonts.popup->property("subtitleFontPanel").toBool()&&fonts.search->placeholderText()=="Find font"&&fonts.view->minimumSize()==QSize(260,180)&&fonts.view->maximumHeight()==260);
  fonts.search->setText(QStringLiteral("__myvid_no_such_font_fixture__"));CHECK(fonts.view->model()->rowCount()==0);
  const auto speed=makeSpeedSettingsPanel(&host,1.5,QStringLiteral("Playback speed"),QStringLiteral("1 minute plays in %1 seconds"));
  speedGuard=speed.popup;
  CHECK(speed.rate->minimum()==.3&&speed.rate->maximum()==4.&&speed.rate->decimals()==1&&speed.rate->singleStep()==.1&&speed.rate->suffix()==QStringLiteral("×"));
  CHECK(speed.hint->text()=="1 minute plays in 40.0 seconds");
  speed.rate->setValue(2.);updateSpeedHint(speed,QStringLiteral("1 minute plays in %1 seconds"));CHECK(speed.hint->text()=="1 minute plays in 30.0 seconds");
  const auto audio=makeAudioSettingsPanel(&host,-.125);audioGuard=audio.popup;
  CHECK(audio.delay->minimum()==-3600.&&audio.delay->maximum()==3600.&&audio.delay->decimals()==3&&audio.delay->singleStep()==.1);
  CHECK(audio.hint->text()=="125 ms earlier than video");
  audio.delay->setValue(.2);updateAudioTimingHint(audio);CHECK(audio.hint->text()=="200 ms later than video");
  audio.delay->setValue(0.);updateAudioTimingHint(audio);CHECK(audio.hint->text()=="In sync");
  const auto timing=makeSubtitleTimingRow(&host,.2,{"Delay"," s","Subtitle delay in seconds","Positive delays subtitles; negative shows them earlier","Reset","Reset subtitle delay","Reset subtitle delay to zero"});
  timingGuard=timing.row;
  CHECK(timing.delay->objectName()=="subtitleDelayControl"&&timing.delay->value()==.2&&timing.delay->suffix()==" s");
  CHECK(timing.delay->accessibleName()=="Subtitle delay in seconds"&&timing.reset->objectName()=="subtitleDelayReset");
  const auto label=qobject_cast<QLabel*>(timing.row->layout()->itemAt(0)->widget());CHECK(label&&label->buddy()==timing.delay);
  CHECK(timing.row->layout()->contentsMargins()==QMargins(6,2,6,2)&&timing.row->layout()->spacing()==6);
  const QString initial=QStringLiteral("https://example.invalid/a%20b\nhttps://example.invalid/second");
  const auto paste=makePasteQueuePanel(&host,initial);pasteGuard=paste.popup;
  CHECK(paste.popup->testAttribute(Qt::WA_DeleteOnClose)&&paste.text->toPlainText()==initial&&paste.text->minimumSize()==QSize(360,120));
  CHECK(!paste.forward->isChecked()&&paste.add->isDefault()&&paste.buttons->buttonRole(paste.add)==QDialogButtonBox::AcceptRole);
  {
  const auto info=makeMediaInfoPanel(&host);infoGuard=info.popup;
  appendMediaInfo(info,"Missing",QString{});CHECK(info.form->rowCount()==0);
  appendMediaInfo(info,"Title",QStringLiteral("<b>Literal media name</b>"));
  const auto labelValue=qobject_cast<QLabel*>(info.form->itemAt(0,QFormLayout::FieldRole)->widget());
  CHECK(info.form->rowCount()==1&&labelValue&&labelValue->textFormat()==Qt::PlainText&&labelValue->wordWrap());
  CHECK(labelValue->text()==QStringLiteral("<b>Literal media name</b>")&&labelValue->maximumWidth()==420&&labelValue->textInteractionFlags()==Qt::TextSelectableByMouse);
  auto menu=makeMenuPanel(&host,false);menuGuard=menu.popup;
  CHECK(menu.popup->property("myvidMenuPanel").toBool()&&menu.layout->contentsMargins()==QMargins(6,6,6,6)&&menu.layout->spacing()==2);
  CHECK(menu.scroll->widgetResizable()&&menu.scroll->frameShape()==QFrame::NoFrame&&menu.scroll->horizontalScrollBarPolicy()==Qt::ScrollBarAlwaysOff);
  CHECK(menu.scroll->viewport()->objectName()=="popupViewport"&&menu.content->objectName()=="popupRows");
  auto menuFirst=createMenuRow({{},QString(128,'w'),true,false,true,0});appendMenuRow(menu,menuFirst,true,"Selected");
  appendMenuSeparator(menu);
  auto disabled=createMenuRow({{},"Disabled",false,false,false,0});appendMenuRow(menu,disabled,false,{});
  auto child=createMenuRow({{},"Nested",false,true,true,2});appendMenuRow(menu,child,true,"Not selected");
  CHECK(menu.choices.size()==2&&menu.choices[0]==menuFirst&&menu.choices[1]==child&&menu.cascades);
  CHECK(menu.rows->count()==4);auto* separator=qobject_cast<QFrame*>(menu.rows->itemAt(1)->widget());CHECK(separator&&separator->frameShape()==QFrame::HLine);
  CHECK(!disabled->isEnabled()&&child->property("myvidSubmenu").toBool()&&menuFirst->property("myvidMenuRow").toBool());
  CHECK(menuFirst->accessibleName()==menuFirst->text()&&menuFirst->accessibleDescription()=="Selected"&&child->accessibleDescription()=="Not selected"&&menuFirst->focusPolicy()==Qt::StrongFocus);
  attachMenuScroll(menu);CHECK(menu.scroll->widget()==menu.content&&menu.layout->itemAt(0)->widget()==menu.scroll);
  auto timingForMenu=new QWidget(menu.popup);timingForMenu->setFixedSize(120,24);auto timingLayout=new QVBoxLayout(timingForMenu);timingLayout->setContentsMargins(0,0,0,0);timingLayout->addWidget(new QLabel("Delay"));menu.layout->addWidget(timingForMenu);
  fitMenuPanel(menu,timingForMenu,320,110,100);
  CHECK(menu.scroll->width()==146&&menu.scroll->verticalScrollBarPolicy()==Qt::ScrollBarAlwaysOn&&menuFirst->toolTip()==menuFirst->text());
  const int natural=menu.rows->sizeHint().height();const int lost=12+timingForMenu->sizeHint().height()+2;
  CHECK(menu.scroll->height()==qMax(32,qMin(natural,qMax(32,110-8-lost))));
  auto nested=makeMenuPanel(&host,true);nestedGuard=nested.popup;
  auto row=createMenuRow({{},"One",false,false,true,0});appendMenuRow(nested,row,false,{});attachMenuScroll(nested);
  fitMenuPanel(nested,nullptr,1600,900,0);CHECK(nested.cascades&&nested.scroll->width()==218&&nested.scroll->verticalScrollBarPolicy()==Qt::ScrollBarAlwaysOff);
  CHECK(nested.scroll->height()==qMax(32,nested.rows->sizeHint().height())&&row->toolTip().isEmpty());
  }
 }
 CHECK(queueGuard.isNull()&&effectGuard.isNull()&&searchGuard.isNull()&&appearanceGuard.isNull()&&colorGuard.isNull()&&fontGuard.isNull()&&speedGuard.isNull()&&audioGuard.isNull()&&timingGuard.isNull()&&pasteGuard.isNull()&&infoGuard.isNull()&&menuGuard.isNull()&&nestedGuard.isNull());
 qInfo("MYVID_SHARED_QUEUE_EFFECTS_SUBTITLE_SEARCH_PASS");
 qInfo("MYVID_SHARED_SUBTITLE_APPEARANCE_COLOR_FONT_PASS");
 qInfo("MYVID_SHARED_SIMPLE_SETTINGS_PASTE_PASS");
 qInfo("MYVID_SHARED_MENU_INFO_VISUAL_PASS");
}
