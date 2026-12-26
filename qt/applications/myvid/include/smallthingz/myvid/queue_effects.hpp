// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
#pragma once
#include <QtWidgets>
#include <utility>

namespace smallthingz::myvid {

struct QueueVisualRow {
 QString title, clickToken;
 bool provisional=false;
};
struct QueuePanel {
 QWidget* popup=nullptr;
 QListWidget* list=nullptr;
};
inline QueuePanel makeQueuePanel(QWidget* host){
 auto* popup=new QWidget(host,Qt::Widget);popup->setAttribute(Qt::WA_DeleteOnClose);popup->setProperty("queue",true);
 auto layout=new QVBoxLayout(popup);layout->addWidget(new QLabel("Queue"));
 auto list=new QListWidget;list->setMinimumSize(340,180);layout->addWidget(list);
 return {popup,list};
}
// The row provider yields only display data and its exact click token. No
// second playlist array, path interpretation, source resolution or mutation.
template<class RowAt>
inline void populateQueue(QListWidget* list,qsizetype count,const QString& provisionalSuffix,RowAt&& rowAt){
 list->clear();
 for(qsizetype i=0;i<count;++i){
  auto row=rowAt(i);
  if(row.title.isEmpty())row.title=row.clickToken;
  if(row.provisional)row.title+=provisionalSuffix;
  auto* item=new QListWidgetItem(row.title,list);
  item->setData(Qt::UserRole,row.clickToken);
 }
}

struct EffectsPanel {QWidget* popup=nullptr;QFormLayout* form=nullptr;};
struct EffectVisualRow {QSlider* slider=nullptr;QLabel* value=nullptr;QPushButton* reset=nullptr;};
inline EffectsPanel makeEffectsPanel(QWidget* host){
 auto pop=new QWidget(host,Qt::Widget);pop->setAttribute(Qt::WA_DeleteOnClose);
 auto form=new QFormLayout(pop);form->setContentsMargins(12,12,12,12);
 return {pop,form};
}
inline EffectVisualRow addEffectRow(const EffectsPanel& panel,QString label,int initial){
 auto slider=new QSlider(Qt::Horizontal);slider->setRange(-100,100);slider->setMinimumWidth(180);slider->setValue(initial);
 auto value=new QLabel(QString::number(slider->value()));value->setFixedWidth(36);auto reset=new QPushButton("Reset");
 auto row=new QWidget;auto h=new QHBoxLayout(row);h->setContentsMargins(0,0,0,0);h->addWidget(slider);h->addWidget(value);h->addWidget(reset);
 QObject::connect(slider,&QSlider::valueChanged,panel.popup,[value](int n){value->setText(QString::number(n));});
 QObject::connect(reset,&QPushButton::clicked,slider,[slider]{slider->setValue(0);});
 panel.form->addRow(label,row);
 return {slider,value,reset};
}

} // namespace smallthingz::myvid
