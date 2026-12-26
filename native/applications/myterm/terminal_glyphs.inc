// Braille is often used as a 2x4 subcell graphics grid. Font glyph ink
// occupies only its em box, leaving an extra seam at every cell boundary.
// Place the dots on the periodic cell grid instead, independently of
// baseline, font stretch, style, DPI or pane preview transform. No sprite,
// texture, shaping run or per-cell allocation is needed.
bool drawBrailleCell(QPainter &painter,const MytermCell &cell,int x,int y,int w,int h,QColor color) {
    if(cell.ch<0x2800||cell.ch>0x28ff||cell.combining[0]||cell.combining[1])return false;
    const unsigned mask=cell.ch-0x2800;
    const qreal dx=w/2.,dy=h/4.,dot=std::min(dx,dy)*.6;
    constexpr unsigned bits[4][2]={{0,3},{1,4},{2,5},{6,7}};
    for(unsigned row=0;row<4;++row) {
        const qreal top=y+(row+.5)*dy-dot/2;
        for(unsigned col=0;col<2;++col)if(mask&(1u<<bits[row][col]))
            painter.fillRect(QRectF(x+(col+.5)*dx-dot/2,top,dot,dot),color);
    }
    return true;
}


// Solid block elements are geometric subdivisions, not font ink. The
// font's glyph advance rounds independently of adjacent cell boundaries at
// fractional DPI, creating dark seams even between solid U+2588 cells.
// Keep shades (U+2591..2593) and combined Unicode on the shaped text path.
struct CellGrid {
    qreal sx=1,sy=1,tx=0,ty=0;
    bool snap=false;
    explicit CellGrid(const QPainter &painter) {
        const auto m=painter.deviceTransform();
        if(m.type()<=QTransform::TxScale&&m.m11()>0&&m.m22()>0){
            sx=m.m11();sy=m.m22();tx=m.dx();ty=m.dy();snap=true;
        }
    }
    // Snap absolute shared endpoints, never the per-cell advance. This
    // partitions the same pixels at odd sizes and fractional device scales,
    // including the tile preview's translated and scaled painter.
    qreal x(qreal v)const{return snap?(std::round(v*sx+tx)-tx)/sx:v;}
    qreal y(qreal v)const{return snap?(std::round(v*sy+ty)-ty)/sy:v;}
};
bool drawCellGlyph(QPainter &painter,const CellGrid &grid,const MytermCell &cell,int x,int y,int w,int h,QColor color) {
    if(drawBrailleCell(painter,cell,x,y,w,h,color))return true;
    const auto cp=cell.ch;
    if(cp<0x2580||cp>0x259f||cell.combining[0]||cell.combining[1]||(cp>=0x2591&&cp<=0x2593))return false;
    const auto fill=[&](qreal left,qreal top,qreal right,qreal bottom) {
        const qreal l=grid.x(x+left*w),t=grid.y(y+top*h),r=grid.x(x+right*w),b=grid.y(y+bottom*h);
        if(r>l&&b>t)painter.fillRect(QRectF(l,t,r-l,b-t),color);
    };
    if(cp==0x2580)fill(0,0,1,.5);
    else if(cp<=0x2588)fill(0,(0x2588-cp)/8.,1,1);
    else if(cp<=0x258f)fill(0,0,(0x2590-cp)/8.,1);
    else if(cp==0x2590)fill(.5,0,1,1);
    else if(cp==0x2594)fill(0,0,1,.125);
    else if(cp==0x2595)fill(.875,0,1,1);
    else {
        // Bits are upper left/right, lower left/right.
        constexpr unsigned masks[]={4,8,1,13,9,7,11,2,6,14};
        const auto mask=masks[cp-0x2596];
        for(unsigned row=0;row<2;++row) {
            const unsigned bits=(mask>>(2*row))&3;
            if(bits)fill(bits==2?.5:0,row/2.,bits==1?.5:1,(row+1)/2.);
        }
    }
    return true;
}
