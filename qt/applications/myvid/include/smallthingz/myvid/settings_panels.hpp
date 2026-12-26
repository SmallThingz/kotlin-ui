// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
#pragma once
#include <QtWidgets>

namespace smallthingz::myvid {

struct SpeedSettingsPanel {QWidget* popup=nullptr;QDoubleSpinBox* rate=nullptr;QLabel* hint=nullptr;};
inline void updateSpeedHint(const SpeedSettingsPanel& panel,const QString& translatedFormat){
 panel.hint->setText(translatedFormat.arg(60/panel.rate->value(),0,'f',1));
}
inline SpeedSettingsPanel makeSpeedSettingsPanel(QWidget* host,double rate,const QString& label,const QString& hintFormat){
 SpeedSettingsPanel p;auto pop=new QWidget(host,Qt::Widget);p.popup=pop;pop->setAttribute(Qt::WA_DeleteOnClose);auto form=new QFormLayout(pop);
 p.rate=new QDoubleSpinBox;p.rate->setRange(.3,4);p.rate->setDecimals(1);p.rate->setSingleStep(.1);p.rate->setSuffix("×");p.rate->setValue(rate);
 p.hint=new QLabel;updateSpeedHint(p,hintFormat);form->addRow(label,p.rate);form->addRow("",p.hint);return p;
}
struct AudioSettingsPanel {QWidget* popup=nullptr;QDoubleSpinBox* delay=nullptr;QLabel* hint=nullptr;QPushButton* reset=nullptr;};
inline void updateAudioTimingHint(const AudioSettingsPanel& p){
 p.hint->setText(p.delay->value()==0?"In sync":QString("%1 ms %2 than video").arg(qAbs(qRound(p.delay->value()*1000))).arg(p.delay->value()<0?"earlier":"later"));
}
inline AudioSettingsPanel makeAudioSettingsPanel(QWidget* host,double delay){
 AudioSettingsPanel p;auto pop=new QWidget(host,Qt::Widget);p.popup=pop;pop->setAttribute(Qt::WA_DeleteOnClose);auto form=new QFormLayout(pop);
 p.delay=new QDoubleSpinBox;p.delay->setRange(-3600,3600);p.delay->setDecimals(3);p.delay->setSingleStep(.1);p.delay->setSuffix(" s");p.delay->setValue(delay);
 form->addRow("Audio delay (positive = later)",p.delay);p.hint=new QLabel;updateAudioTimingHint(p);form->addRow("",p.hint);
 p.reset=new QPushButton("Reset");form->addRow(p.reset);return p;
}

struct SubtitleTimingText {QString label,secondsSuffix,accessibleName,tooltip,reset,resetAccessible,resetTooltip;};
struct SubtitleTimingRow {QWidget* row=nullptr;QDoubleSpinBox* delay=nullptr;QPushButton* reset=nullptr;};
inline SubtitleTimingRow makeSubtitleTimingRow(QWidget* parent,double seconds,const SubtitleTimingText& text){
 SubtitleTimingRow p;auto row=new QWidget(parent);p.row=row;auto layout=new QHBoxLayout(row);layout->setContentsMargins(6,2,6,2);layout->setSpacing(6);
 auto label=new QLabel(text.label);p.delay=new QDoubleSpinBox;p.delay->setObjectName("subtitleDelayControl");p.delay->setRange(-3600,3600);
 p.delay->setDecimals(3);p.delay->setSingleStep(.1);p.delay->setSuffix(text.secondsSuffix);p.delay->setValue(seconds);
 p.delay->setAccessibleName(text.accessibleName);p.delay->setToolTip(text.tooltip);label->setBuddy(p.delay);
 p.reset=new QPushButton(text.reset);p.reset->setObjectName("subtitleDelayReset");p.reset->setAccessibleName(text.resetAccessible);p.reset->setToolTip(text.resetTooltip);
 layout->addWidget(label);layout->addWidget(p.delay,1);layout->addWidget(p.reset);return p;
}

// Accept only already formatted, visible input. The app still owns all
// clipboard admission, raw URI parsing, queue mutation, and network policy.
struct PasteQueuePanel {QWidget* popup=nullptr;QPlainTextEdit* text=nullptr;QCheckBox* forward=nullptr;QDialogButtonBox* buttons=nullptr;QPushButton* add=nullptr;};
inline PasteQueuePanel makePasteQueuePanel(QWidget* host,const QString& initialText){
 PasteQueuePanel p;auto pop=new QWidget(host,Qt::Widget);p.popup=pop;pop->setAttribute(Qt::WA_DeleteOnClose);
 auto l=new QVBoxLayout(pop);l->addWidget(new QLabel("Add URLs to queue"));
 p.text=new QPlainTextEdit(initialText);p.text->setPlaceholderText("One URL per line");p.text->setMinimumSize(360,120);l->addWidget(p.text);
 p.forward=new QCheckBox("Force forward-only mode (normally auto-detected)");l->addWidget(p.forward);
 p.buttons=new QDialogButtonBox(QDialogButtonBox::Cancel);p.add=p.buttons->addButton("Add",QDialogButtonBox::AcceptRole);p.add->setDefault(true);l->addWidget(p.buttons);
 return p;
}

} // namespace smallthingz::myvid
