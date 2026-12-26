// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
#pragma once
#include "transport_controls.hpp"
#include <QPainter>
#include <QPainterPath>
#include <QPalette>
#include <QPair>
#include <QVector>
#include <cmath>

namespace smallthingz::myvid {

// The caller samples its model/clock once and supplies an already selected
// displayed position. No timer, widget ownership, seek or cache policy here.
struct TimelineVisualState {
 double duration=0., position=0.;
 bool previewing=false,hovered=false,sliderDown=false,estimatedRanges=false,staleRanges=false;
};

// Draw the original MyVid timeline, with no allocations/copies of range data.
// Preserve groove, clip path, alpha, play position, RTL and thumb formulas.
inline void paintTimeline(QPainter& p,const QPalette& palette,const TimelineTrack& geometry,
                          qreal height,const TimelineVisualState& state,
                          const QVector<QPair<double,double>>& cacheRanges){
  p.setRenderHint(QPainter::Antialiasing);p.setPen(Qt::NoPen);
  const auto duration=state.duration;
  const qreal y=height/2.0;
  auto fraction=[&](double seconds){return duration>0&&std::isfinite(seconds)?qBound(0.,seconds,duration)/duration:0.;};
  const auto played=fraction(state.position);
  const auto center=QPointF(geometry.x(played),y);
  const QRectF groove=geometry.between(0.,1.,y-2,4);
  if(!groove.isEmpty()){
   QPainterPath shape;shape.addRoundedRect(groove,2,2);
   p.fillPath(shape,palette.color(QPalette::Mid));
   p.save();p.setClipPath(shape);
   p.fillRect(geometry.between(0.,played,y-2,4),palette.color(QPalette::Highlight));
   // Retain the played/unplayed color distinction beneath cache.
   auto retained=palette.color(QPalette::WindowText);retained.setAlpha(state.staleRanges?40:state.estimatedRanges?80:125);
   for(const auto& range:cacheRanges){
    if(!std::isfinite(range.first)||!std::isfinite(range.second)||range.second<=range.first)continue;
    const auto area=geometry.between(fraction(range.first),fraction(range.second),y-2,4);
    if(!area.isEmpty())p.fillRect(area,retained);
   }
   p.restore();
  }
  p.setBrush(palette.color(QPalette::Highlight));
  if(state.previewing){p.setPen(QPen(palette.color(QPalette::Highlight),2));p.setBrush(palette.color(QPalette::Window));p.drawEllipse(center,5,5);}
  else{const auto radius=state.hovered||state.sliderDown?6:4;p.drawEllipse(center,radius,radius);}
}

} // namespace smallthingz::myvid
