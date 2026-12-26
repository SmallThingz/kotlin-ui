// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
#pragma once
#include <QtWidgets>

namespace smallthingz::myvid {

struct SubtitleAppearanceValues {
 int sizePercent=85,position=100;
 QString family;
 bool bold=true,italic=false;
 QColor foreground=Qt::white,background=Qt::black,outlineColor=Qt::black;
 double outlineWidth=1.5;
 int opacity=0;
 bool forceAss=false;
};
struct SubtitleAppearanceText {
 QString top,bottom,bold,italic,pixels,off;
 QString font,textSize,position,textStyle,textColor,outlineWidth,outlineColor,backgroundColor,backgroundOpacity;
 QString useAss,assHelp,reset;
};
struct SubtitleAppearancePanel {
 QWidget* popup=nullptr;
 QScrollArea* scroll=nullptr;
 QFormLayout* form=nullptr;
 QSpinBox* size=nullptr;
 QSlider *position=nullptr,*opacity=nullptr;
 QPushButton *fonts=nullptr,*foreground=nullptr,*background=nullptr,*outlineColor=nullptr,*reset=nullptr;
 QCheckBox *bold=nullptr,*italic=nullptr,*style=nullptr;
 QDoubleSpinBox* outline=nullptr;
};
// Typed visible settings only. The app owns persistence, media styling,
// actual selected ASS policy, callbacks and popup lifetime/placement.
inline SubtitleAppearancePanel makeSubtitleAppearancePanel(QWidget* host,const SubtitleAppearanceValues& v,const SubtitleAppearanceText& t){
 SubtitleAppearancePanel p;
 auto pop=new QWidget(host,Qt::Widget);p.popup=pop;pop->setAttribute(Qt::WA_DeleteOnClose);pop->setProperty("subtitleSettings",true);
 auto outer=new QVBoxLayout(pop);outer->setContentsMargins(8,8,8,8);outer->setSpacing(0);
 auto scroll=new QScrollArea;p.scroll=scroll;scroll->setWidgetResizable(true);scroll->setFrameShape(QFrame::NoFrame);
 scroll->setHorizontalScrollBarPolicy(Qt::ScrollBarAlwaysOff);scroll->viewport()->setObjectName("popupViewport");
 auto content=new QWidget;content->setObjectName("popupRows");auto form=new QFormLayout(content);p.form=form;
 form->setContentsMargins(4,4,4,4);form->setHorizontalSpacing(12);form->setVerticalSpacing(6);
 form->setLabelAlignment(Qt::AlignLeft|Qt::AlignVCenter);form->setFormAlignment(Qt::AlignLeft|Qt::AlignTop);
 form->setFieldGrowthPolicy(QFormLayout::AllNonFixedFieldsGrow);form->setRowWrapPolicy(QFormLayout::WrapLongRows);
 scroll->setWidget(content);outer->addWidget(scroll);
 p.size=new QSpinBox;p.size->setRange(25,400);p.size->setSuffix("%");p.size->setSingleStep(10);p.size->setValue(v.sizePercent);
 p.position=new QSlider(Qt::Horizontal);p.position->setRange(0,100);p.position->setValue(v.position);p.position->setMinimumHeight(24);p.position->setMinimumWidth(90);
 auto visual=new QWidget;auto row=new QHBoxLayout(visual);row->setContentsMargins(0,0,0,0);
 row->addWidget(new QLabel(t.top));row->addWidget(p.position,1);row->addWidget(new QLabel(t.bottom));
 p.fonts=new QPushButton(v.family);p.fonts->setObjectName("subtitleFontPicker");p.fonts->setSizePolicy(QSizePolicy::Ignored,QSizePolicy::Preferred);p.fonts->setMinimumWidth(80);
 p.bold=new QCheckBox(t.bold);p.bold->setChecked(v.bold);p.italic=new QCheckBox(t.italic);p.italic->setChecked(v.italic);
 auto emphasis=new QWidget;auto emph=new QHBoxLayout(emphasis);emph->setContentsMargins(0,0,0,0);emph->addWidget(p.bold);emph->addWidget(p.italic);emph->addStretch();
 p.foreground=new QPushButton(v.foreground.name());p.background=new QPushButton(v.background.name());p.outlineColor=new QPushButton(v.outlineColor.name());
 p.outline=new QDoubleSpinBox;p.outline->setObjectName("subtitleOutlineWidth");p.outline->setRange(0.,5.);p.outline->setDecimals(1);
 p.outline->setSingleStep(.5);p.outline->setSuffix(t.pixels);p.outline->setSpecialValueText(t.off);p.outline->setValue(v.outlineWidth);
 p.opacity=new QSlider(Qt::Horizontal);p.opacity->setRange(0,255);p.opacity->setValue(v.opacity);
 form->addRow(t.font,p.fonts);form->addRow(t.textSize,p.size);form->addRow(t.position,visual);
 form->addRow(t.textStyle,emphasis);form->addRow(t.textColor,p.foreground);form->addRow(t.outlineWidth,p.outline);
 form->addRow(t.outlineColor,p.outlineColor);form->addRow(t.backgroundColor,p.background);form->addRow(t.backgroundOpacity,p.opacity);
 p.style=new QCheckBox(t.useAss);p.style->setToolTip(t.assHelp);p.style->setChecked(v.forceAss);form->addRow(p.style);
 p.reset=new QPushButton(t.reset);form->addRow(p.reset);return p;
}
// Called after owner styling/preparePopup, keeping the old measured geometry.
inline void fitSubtitleAppearancePanel(const SubtitleAppearancePanel& p,QWidget* host,QWidget* bar){
 p.form->invalidate();p.form->activate();
 const auto natural=p.form->sizeHint();const int above=host->height()-(bar->isVisible()?bar->height():0);
 const int available=qMax(72,(above>=104?above:host->height())-24);
 const int width=qMin(qMax(180,host->width()-24),qMax(300,natural.width()+18));
 p.scroll->setFixedSize(width,qMin(natural.height()+2,available));
}

struct SubtitleColorText {QString hex,preview,red,green,blue;};
struct SubtitleColorPanel {
 QWidget* popup=nullptr;
 QLineEdit* hex=nullptr;
 QLabel* swatch=nullptr;
 QSlider *red=nullptr,*green=nullptr,*blue=nullptr;
 QDialogButtonBox* buttons=nullptr;
};
// Local visual RGB editing only. Owner accepts/rejects and applies a color.
inline SubtitleColorPanel makeSubtitleColorPanel(QWidget* host,QColor initial,const SubtitleColorText& t){
 SubtitleColorPanel p;
 auto pop=new QWidget(host,Qt::Widget);p.popup=pop;pop->setAttribute(Qt::WA_DeleteOnClose);auto form=new QFormLayout(pop);
 auto hex=new QLineEdit(initial.name());p.hex=hex;form->addRow(t.hex,hex);
 auto swatch=new QLabel;p.swatch=swatch;swatch->setMinimumHeight(26);form->addRow(t.preview,swatch);
 auto red=new QSlider(Qt::Horizontal),green=new QSlider(Qt::Horizontal),blue=new QSlider(Qt::Horizontal);
 p.red=red;p.green=green;p.blue=blue;
 for(auto slider:{red,green,blue}){slider->setRange(0,255);slider->setMinimumWidth(160);}
 form->addRow(t.red,red);form->addRow(t.green,green);form->addRow(t.blue,blue);
 auto sync=[=](const QColor& c){if(!c.isValid())return;QSignalBlocker r(red),g(green),b(blue);red->setValue(c.red());green->setValue(c.green());blue->setValue(c.blue());swatch->setStyleSheet("background:"+c.name()+";border-radius:5px;");};
 sync(initial);QObject::connect(hex,&QLineEdit::textEdited,pop,[=](const QString& t){sync(QColor(t));});
 for(auto slider:{red,green,blue})QObject::connect(slider,&QSlider::valueChanged,pop,[=]{QColor c(red->value(),green->value(),blue->value());hex->setText(c.name());sync(c);});
 p.buttons=new QDialogButtonBox(QDialogButtonBox::Ok|QDialogButtonBox::Cancel);form->addRow(p.buttons);return p;
}

struct SubtitleFontPanel {QWidget* popup=nullptr;QLineEdit* search=nullptr;QListView* view=nullptr;};
inline SubtitleFontPanel makeSubtitleFontPanel(QWidget* host,const QString& placeholder){
 auto panel=new QWidget(host,Qt::Widget);panel->setAttribute(Qt::WA_DeleteOnClose);panel->setProperty("subtitleFontPanel",true);auto layout=new QVBoxLayout(panel);
 auto search=new QLineEdit;search->setPlaceholderText(placeholder);layout->addWidget(search);
 auto view=new QListView;view->setMinimumSize(260,180);view->setMaximumHeight(260);layout->addWidget(view);
 auto model=new QStringListModel(QFontDatabase::families(),panel);auto proxy=new QSortFilterProxyModel(panel);proxy->setSourceModel(model);
 proxy->setFilterCaseSensitivity(Qt::CaseInsensitive);view->setModel(proxy);
 QObject::connect(search,&QLineEdit::textChanged,proxy,&QSortFilterProxyModel::setFilterFixedString);
 return {panel,search,view};
}

} // namespace smallthingz::myvid
