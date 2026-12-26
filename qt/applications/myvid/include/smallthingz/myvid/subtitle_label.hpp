// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
// MyVid UI-only source; see qt/applications/myvid/LICENSE.txt.
#pragma once

#include <QLabel>
#include <QPainter>
#include <QPainterPath>
#include <QTextLayout>
#include <QGlyphRun>
#include <QRawFont>
#include <QtMath>
#include <cmath>
#include <optional>

namespace smallthingz::myvid {
// Keep Qt's shaping, wrapping and color glyph rendering intact. Build the
// optional outline from the already-shaped glyph positions, then draw the
// ordinary layout over it; a centered stroke cannot eat the white fill.
// Retain only the current cue's vector geometry, not a video-sized bitmap.
class SubtitleLabel final : public QLabel {
 QColor foreground_=Qt::white,background_=Qt::transparent,outline_=Qt::black;
 qreal stroke_=1.5;
 QString cachedText_;
 QFont cachedFont_;
 int cachedWidth_=-1,cachedHeight_=-1;
 qreal layoutHeight_=0,cachedDpr_=0;
 std::optional<QTextLayout> layout_;
 QPainterPath path_;
 void invalidateLayout(){cachedWidth_=-1;}
 void ensureLayout(const QRect& area){
  if(cachedText_==text()&&cachedFont_==font()&&cachedWidth_==area.width()&&cachedHeight_==area.height()&&cachedDpr_==devicePixelRatioF())return;
  cachedText_=text();cachedFont_=font();cachedWidth_=area.width();cachedHeight_=area.height();cachedDpr_=devicePixelRatioF();
  auto value=cachedText_;value.replace(QStringLiteral("\r\n"),QStringLiteral("\n"));value.replace(QChar('\r'),QChar('\n'));value.replace(QChar('\n'),QChar::LineSeparator);
  layout_.emplace(value,cachedFont_,this);layout_->setCacheEnabled(true);
  QTextOption option;option.setAlignment(Qt::AlignHCenter);option.setWrapMode(QTextOption::WrapAtWordBoundaryOrAnywhere);layout_->setTextOption(option);
  layoutHeight_=0;layout_->beginLayout();
  while(true){
   auto line=layout_->createLine();if(!line.isValid())break;
   line.setLineWidth(qMax(1,area.width()));line.setPosition(QPointF(0,layoutHeight_));layoutHeight_+=line.height();
  }
  layout_->endLayout();
  path_=QPainterPath();
  if(stroke_<=0)return;
  // Only visible lines need outline paths. Long malformed cues cannot
  // generate offscreen per-glyph paths for the whole document.
  // Query the same layout that will paint, in layout (not per-line)
  // coordinates. Keep a single contiguous range of visible lines including
  // the stroke halo; no string-index/string retrieval or re-shaping.
  const qreal clippedTop=qMax(0.,(layoutHeight_-area.height())/2.-stroke_);
  const qreal clippedBottom=clippedTop+area.height()+2*stroke_;
  int first=-1,end=0;
  for(int i=0;i<layout_->lineCount();++i){
   const auto line=layout_->lineAt(i);if(line.y()+line.height()<clippedTop)continue;if(line.y()>clippedBottom)break;
   if(first<0)first=line.textStart();end=line.textStart()+line.textLength();
  }
  if(first<0||end<=first)return;
  for(const auto& run:layout_->glyphRuns(first,end-first,QTextLayout::RetrieveGlyphIndexes|QTextLayout::RetrieveGlyphPositions)){
   const auto raw=run.rawFont();if(!raw.isValid())continue;
   // A color bitmap-only SFNT (e.g. Noto Color Emoji) has maxp 1.0
   // but no loca/glyf. Asking FreeType for its vector path can alter the
   // shared bitmap strike metrics before the ordinary text pass. Avoid
   // that query entirely. CFF/CFF2 uses maxp 0.5; other font containers
   // without SFNT tables may still offer paths.
   const auto maxp=raw.fontTable("maxp");
   if(maxp.startsWith(QByteArrayView("\0\1\0\0",4))&&raw.fontTable("loca").isEmpty())continue;
   const auto indexes=run.glyphIndexes();const auto positions=run.positions();
   const auto count=qMin(indexes.size(),positions.size());
   for(qsizetype k=0;k<count;++k){
    // A bitmap-only color glyph may have no vector contour. Leave it
    // unoutlined; the ordinary text layout still paints its exact color.
    auto glyph=raw.pathForGlyph(indexes[k]);if(!glyph.isEmpty()){glyph.translate(positions[k]);path_.addPath(glyph);}
   }
  }
 }
public:
 explicit SubtitleLabel(QWidget* parent):QLabel(parent){
  setTextFormat(Qt::PlainText);setWordWrap(true);setAlignment(Qt::AlignCenter);
  setAutoFillBackground(false);setAttribute(Qt::WA_TransparentForMouseEvents);
  setContentsMargins(10,5,10,5);
 }
 void appearance(QColor foreground,QColor background,QColor outline,qreal stroke){
  stroke=std::isfinite(stroke)?qBound(0.,stroke,5.):1.5;
  const bool geometry=stroke_!=stroke;
  if(!geometry&&foreground_==foreground&&background_==background&&outline_==outline)return;
  foreground_=foreground;background_=background;outline_=outline;stroke_=stroke;
  if(geometry){const int pad=qCeil(stroke_);setContentsMargins(8+pad,3+pad,8+pad,3+pad);invalidateLayout();updateGeometry();}
  update();
 }
 qreal outlineWidth()const{return stroke_;}
 QColor outlineColor()const{return outline_;}
 QColor captionBackground()const{return background_;}
protected:
 void hideEvent(QHideEvent* e)override{invalidateLayout();cachedText_.clear();layout_.reset();path_=QPainterPath();QLabel::hideEvent(e);}
 void paintEvent(QPaintEvent*)override{
  QPainter p(this);p.setRenderHint(QPainter::Antialiasing);p.setRenderHint(QPainter::TextAntialiasing);
  if(background_.alpha()){p.setPen(Qt::NoPen);p.setBrush(background_);p.drawRoundedRect(QRectF(rect()),3,3);}
  const auto area=contentsRect();if(area.isEmpty())return;
  ensureLayout(area);
  const QPointF origin(area.left(),area.top()+(area.height()-layoutHeight_)/2.);
  p.save();p.translate(origin);

  if(stroke_>0&&!path_.isEmpty()){QPen pen(outline_,stroke_*2,Qt::SolidLine,Qt::RoundCap,Qt::RoundJoin);p.setPen(pen);p.setBrush(Qt::NoBrush);p.drawPath(path_);}
  p.setPen(foreground_);p.setBrush(Qt::NoBrush);layout_->draw(&p,QPointF(),{},QRectF(rect()).translated(-origin));p.restore();
 }
};

} // namespace smallthingz::myvid
