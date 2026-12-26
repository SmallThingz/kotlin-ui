#include "../grid_interaction.hpp"
#include <cassert>
#include <climits>
#include <cstdio>

using namespace myfm_grid;
struct Name { int id; bool isEmpty()const{return !id;} };
struct Selection { Name name; int identity; };

int main(){
 for(int base:{116,128,172,204})for(int width=1;width<=4096;++width){
  const int cols=std::max(1,width/base);
  for(int count:{0,1,cols,cols+1,4095,4096,1000000})for(bool drag:{false,true}){
   const auto c=cells(width,base,count,drag);
   assert(c.columns==cols&&c.width>0&&c.columns*c.width<=width);
   if(width<base)assert(c.width==width&&c.columns==1);
   else if(count<=cols||(drag&&count>=4096))assert(c.width==base);
   else assert(width-c.columns*c.width<c.columns);
  }
 }
 assert(definitelyFits(101,102)&&!definitelyFits(102,102)&&!definitelyFits(103,102));
 WheelZoom wheel;
 int size=64,changes=0;
 for(int n=0;n<8;++n){
  const int next=wheel.apply(size,15);
  changes+=size!=next;size=next;
 }
 assert(changes==1&&size==72&&size==wheel.apply(64,120));
 assert(wheel.apply(64,240)==80&&wheel.apply(64,-240)==48);
 assert(wheel.apply(64,90)==64&&wheel.apply(64,-90)==64);
 assert(wheel.apply(64,-70)==64&&wheel.apply(64,-50)==56);
 assert(wheel.apply(64,100)==64&&wheel.pending());wheel.reset();assert(!wheel.pending());
 assert(wheel.apply(64,20)==64&&wheel.pending());wheel.reset();assert(!wheel.pending());
 assert(wheel.apply(152,180)==160&&wheel.apply(160,-120)==152);
 assert(wheel.apply(32,-180)==24&&wheel.apply(24,120)==32);
 assert(wheel.apply(64,INT_MAX)==160&&wheel.apply(160,INT_MIN)==24);
 assert(wheel.apply(64,0,60)==64&&wheel.apply(64,0,60)==72);
 assert(wheel.apply(64,120,120)==72);
 int lookups=0;
 auto child=[&]{++lookups;return Selection{{1},42};};
 Selection saved{{2},73};
 rememberChild(0,saved,child);
 assert(saved.name.id==2&&saved.identity==73&&lookups==0);
 saved={};
 rememberChild(2,saved,child);
 assert(saved.name.isEmpty()&&lookups==0);
 rememberChild(-1,saved,child);
 assert(saved.name.id==1&&saved.identity==42&&lookups==1);
 rememberChild(-1,saved,[]{return Selection{};});
 assert(saved.identity==42);
 std::puts("PASS 229376 cell cases, wrap boundaries, Ctrl-wheel, history selection");
}
