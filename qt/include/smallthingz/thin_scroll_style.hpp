// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
// Source provenance: MyVid (MIT); see qt/licenses/MyVid-MIT.txt.
#pragma once
#include "scroll_style.hpp"
#include <QApplication>
#include <QStyleFactory>

namespace smallthingz {

// Keep Qt's native scroll bar input/drag handling, replacing only the
// scrollbar's geometry and paint. All colors come from the live widget palette.
class ThinScrollStyle final : public detail::ScrollStyle<QPalette::Window, false, 20, true> {
public:
 explicit ThinScrollStyle(QStyle* base):ScrollStyle(base){}
 void drawComplexControl(ComplexControl control,const QStyleOptionComplex* option,QPainter* painter,const QWidget* widget=nullptr)const override{
  const auto* s=qstyleoption_cast<const QStyleOptionSlider*>(option);
  if(control!=CC_ScrollBar||!s){QProxyStyle::drawComplexControl(control,option,painter,widget);return;}
  const QRect slider=subControlRect(control,option,SC_ScrollBarSlider,widget);
  if(s->rect.isEmpty()||slider.isEmpty())return;
  const bool horizontal=s->orientation==Qt::Horizontal,enabled=s->state.testFlag(State_Enabled);
  const bool active=s->activeSubControls.testFlag(SC_ScrollBarSlider)&&(s->state&(State_MouseOver|State_Sunken));
  auto base=s->palette.color(enabled?QPalette::Active:QPalette::Disabled,QPalette::WindowText);
  auto rail=base;rail.setAlpha(enabled?18:9);
  auto near=base,far=base;near.setAlpha(enabled?(active?205:155):75);far.setAlpha(enabled?(active?155:105):48);
  auto thumb=horizontal?slider.adjusted(0,1,0,-1):slider.adjusted(1,0,-1,0);
  if(thumb.isEmpty())thumb=slider;
  QLinearGradient gloss(thumb.topLeft(),horizontal?thumb.bottomLeft():thumb.topRight());
  gloss.setColorAt(0,near);gloss.setColorAt(1,far);
  painter->save();painter->setClipRect(s->rect,Qt::IntersectClip);painter->fillRect(s->rect,rail);painter->fillRect(thumb,gloss);painter->restore();
 }
};
inline void installThinScrollStyle(QApplication& app){
 // Preserve the platform-selected style; do not force a Breeze or other theme.
 if(auto* base=QStyleFactory::create(app.style()->objectName()))app.setStyle(new ThinScrollStyle(base));
}

} // namespace smallthingz
