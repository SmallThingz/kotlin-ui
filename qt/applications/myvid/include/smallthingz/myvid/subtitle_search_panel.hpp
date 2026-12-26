// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
#pragma once
#include <QtWidgets>

namespace smallthingz::myvid {

struct SubtitleSearchInitial {QString title,season,episode;};
struct SubtitleSearchText {
 QString heading,titlePlaceholder,hearingImpaired,includeHash,hashUnavailable,languagesPlaceholder;
 QString titleLabel,hashLabel,languagesLabel,seasonLabel,episodeLabel;
 QString search,download,optionalSignIn,previous,next,firstPage;
};
struct SubtitleSearchPanel {
 QWidget* popup=nullptr;
 QLineEdit *query=nullptr,*lang=nullptr,*season=nullptr,*episode=nullptr,*hash=nullptr;
 QCheckBox *hi=nullptr,*includeHash=nullptr;
 QPushButton *search=nullptr,*download=nullptr,*account=nullptr,*previous=nullptr,*next=nullptr;
 QListWidget* results=nullptr;
 QLabel *message=nullptr,*pageLabel=nullptr;
};
// Qt owns the children; the app decides whether/when to destroy this retained
// panel and supplies only its visible initial fields. No search or account I/O.
inline SubtitleSearchPanel makeSubtitleSearchPanel(QWidget* host,const SubtitleSearchInitial& initial,const SubtitleSearchText& text){
 SubtitleSearchPanel view;
 auto* pop=new QWidget(host,Qt::Widget);view.popup=pop;
 auto l=new QVBoxLayout(pop);auto form=new QFormLayout;
 form->setRowWrapPolicy(QFormLayout::WrapLongRows);form->setFieldGrowthPolicy(QFormLayout::AllNonFixedFieldsGrow);
 l->addWidget(new QLabel(text.heading));l->addLayout(form);
 view.query=new QLineEdit(initial.title);view.query->setObjectName("subtitleQuery");view.query->setPlaceholderText(text.titlePlaceholder);view.query->setMaxLength(512);
 view.lang=new QLineEdit("en");view.season=new QLineEdit;view.episode=new QLineEdit;
 if(!initial.season.isEmpty())view.season->setText(initial.season);
 if(!initial.episode.isEmpty())view.episode->setText(initial.episode);
 view.hi=new QCheckBox(text.hearingImpaired);view.includeHash=new QCheckBox(text.includeHash);view.includeHash->setObjectName("subtitleIncludeHash");view.includeHash->setEnabled(false);
 view.hash=new QLineEdit;view.hash->setObjectName("subtitleMovieHash");view.hash->setReadOnly(true);view.hash->setPlaceholderText(text.hashUnavailable);
 view.lang->setPlaceholderText(text.languagesPlaceholder);form->addRow(text.titleLabel,view.query);form->addRow(text.hashLabel,view.hash);
 form->addRow(view.includeHash);form->addRow(text.languagesLabel,view.lang);form->addRow(text.seasonLabel,view.season);form->addRow(text.episodeLabel,view.episode);form->addRow(view.hi);
 view.search=new QPushButton(text.search);view.download=new QPushButton(text.download);view.account=new QPushButton(text.optionalSignIn);
 view.search->setObjectName("subtitleSearchButton");view.download->setObjectName("subtitleDownloadButton");
 view.results=new QListWidget;view.results->setObjectName("subtitleResults");view.results->setMinimumSize(160,180);
 view.message=new QLabel;view.message->setWordWrap(true);auto actions=new QHBoxLayout;
 actions->addWidget(view.search);actions->addWidget(view.account);l->addLayout(actions);l->addWidget(view.results);
 auto pages=new QHBoxLayout;view.previous=new QPushButton(text.previous);view.next=new QPushButton(text.next);view.pageLabel=new QLabel(text.firstPage);
 pages->addWidget(view.previous);pages->addWidget(view.pageLabel,1,Qt::AlignCenter);pages->addWidget(view.next);l->addLayout(pages);
 l->addWidget(view.download);l->addWidget(view.message);
 view.download->setEnabled(false);view.previous->setEnabled(false);view.next->setEnabled(false);
 return view;
}

} // namespace smallthingz::myvid
