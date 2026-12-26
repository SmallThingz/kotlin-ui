#pragma once
#include <algorithm>

namespace myfm_grid {
struct Cells { int width,columns; };

// Both widths are positive. Even a single column must fit the pane.
constexpr Cells cells(int available,int base,int count,bool dragging=false){
 const int columns=std::max(1,available/base);
 const bool distribute=count>columns&&!(dragging&&count>=4096);
 return {distribute?available/columns:std::min(base,available),columns};
}

// Rounded equality can hide fractional overflow. Ask QTextLayout on ties.
constexpr bool definitelyFits(int roundedAdvance,int width){
 return roundedAdvance<width;
}

class WheelZoom {
 long long remainder=0;
public:
 void reset(){remainder=0;}
 bool pending()const{return remainder!=0;}
 int apply(int size,int angle,int pixels=0){
  // Prefer angle units when both are present. For pixel-only devices
  // use 120 logical pixels per step, never count the same packet twice.
  remainder+=angle?angle:pixels;
  const auto steps=remainder/120;
  remainder%=120;
  const auto next=std::clamp(size+steps*8,24LL,160LL);
  if((next==160&&remainder>0)||(next==24&&remainder<0))reset();
  return int(next);
 }
};

// Only new routes may infer a departing selection from the destination.
// Traversal preserves the actual selection, including an empty one.
template<class Selection,class Resolve>
void rememberChild(int cursor,Selection&selected,Resolve resolve){
 if(cursor>=0)return;
 const auto child=resolve();
 if(!child.name.isEmpty())selected=child;
}
}
