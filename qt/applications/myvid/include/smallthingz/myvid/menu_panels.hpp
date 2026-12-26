// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
#pragma once
#include "frost_chrome.hpp"
#include <QtWidgets>

namespace smallthingz::myvid {

struct MediaInfoPanel {QWidget* popup=nullptr;QFormLayout* form=nullptr;};
inline MediaInfoPanel makeMediaInfoPanel(QWidget* host){
 MediaInfoPanel p;p.popup=new QWidget(host,Qt::Widget);p.popup->setAttribute(Qt::WA_DeleteOnClose);p.form=new QFormLayout(p.popup);return p;
}
inline void appendMediaInfo(const MediaInfoPanel& p,const QString& label,const QString& value){
 if(value.isEmpty())return;
 auto text=new QLabel(value);text->setTextFormat(Qt::PlainText);text->setWordWrap(true);text->setTextInteractionFlags(Qt::TextSelectableByMouse);text->setMaximumWidth(420);p.form->addRow(label,text);
}

// Borrowed visual children. The app owns QAction trees, click callbacks,
// focus/event filters, cascade stack and placement. No action can be triggered
// merely by constructing or fitting this view.
struct MenuPanelView {
 QWidget *popup=nullptr,*content=nullptr;
 QVBoxLayout *layout=nullptr,*rows=nullptr;
 QScrollArea* scroll=nullptr;
 QList<QPushButton*> choices;
 bool cascades=false;
};
struct MenuRowVisual {QIcon icon;QString text;bool checked=false,submenu=false,enabled=true;int symbol=0;};
inline MenuPanelView makeMenuPanel(QWidget* host,bool nested){
 MenuPanelView p;p.cascades=nested;
 p.popup=new QWidget(host,Qt::Widget);p.popup->setAttribute(Qt::WA_DeleteOnClose);p.popup->setProperty("myvidMenuPanel",true);
 p.layout=new QVBoxLayout(p.popup);p.layout->setContentsMargins(6,6,6,6);p.layout->setSpacing(2);
 p.scroll=new QScrollArea;p.scroll->setWidgetResizable(true);p.scroll->setFrameShape(QFrame::NoFrame);p.scroll->setHorizontalScrollBarPolicy(Qt::ScrollBarAlwaysOff);
 p.scroll->viewport()->setObjectName("popupViewport");p.scroll->viewport()->setAutoFillBackground(false);
 p.content=new QWidget;p.content->setObjectName("popupRows");p.content->setAutoFillBackground(false);p.rows=new QVBoxLayout(p.content);p.rows->setContentsMargins(0,0,0,0);p.rows->setSpacing(2);
 return p;
}
inline void appendMenuSeparator(MenuPanelView& p){
 auto line=new QFrame;line->setFrameShape(QFrame::HLine);p.rows->addWidget(line);
}
inline MenuRow* createMenuRow(const MenuRowVisual& v){
 auto button=new MenuRow(v.icon,v.text,v.checked,v.submenu,v.symbol);
 button->setEnabled(v.enabled);button->setProperty("myvidMenuRow",true);button->setProperty("myvidSubmenu",v.submenu);button->setFocusPolicy(Qt::StrongFocus);button->setCursor(Qt::PointingHandCursor);button->setAccessibleName(v.text);
 return button;
}
// A caller can install its event filter before the additional accessibility
// description/parenting, preserving its existing ownership and event order.
inline void appendMenuRow(MenuPanelView& p,MenuRow* button,bool checkable,const QString& description){
 if(checkable)button->setAccessibleDescription(description);
 if(button->isEnabled())p.choices.append(button);
 p.rows->addWidget(button);p.cascades|=button->property("myvidSubmenu").toBool();
}
inline void attachMenuScroll(MenuPanelView& p){p.scroll->setWidget(p.content);p.layout->addWidget(p.scroll);}
inline void fitMenuPanel(MenuPanelView& p,QWidget* timing,int hostWidth,int hostHeight,int visibleTransportHeight){
 p.rows->invalidate();p.rows->activate();
 const auto natural=p.rows->sizeHint();
 const int lost=p.layout->contentsMargins().top()+p.layout->contentsMargins().bottom()+(timing?timing->sizeHint().height()+p.layout->spacing():0);
 const int above=hostHeight-visibleTransportHeight;
 const int available=qMax(32,(above>=104?above:hostHeight)-8-lost);
 const bool overflow=natural.height()>available;
 p.scroll->setVerticalScrollBarPolicy(overflow?Qt::ScrollBarAlwaysOn:Qt::ScrollBarAlwaysOff);
 const int scrollbar=overflow?p.scroll->verticalScrollBar()->sizeHint().width():0;
 // Leave room for a true lateral child even on a narrow window.
 const int maxWidth=p.cascades?qMax(108,(hostWidth-4)/2-12):qMax(120,hostWidth-28);
 const int wanted=qMax(218,qMax(natural.width()+scrollbar,timing?timing->sizeHint().width():0));
 p.scroll->setFixedSize(qMin(maxWidth,wanted),qMax(32,qMin(natural.height(),available)));
 for(auto row:p.choices)if(row->sizeHint().width()>p.scroll->width()-scrollbar)row->setToolTip(row->text());
}

} // namespace smallthingz::myvid
