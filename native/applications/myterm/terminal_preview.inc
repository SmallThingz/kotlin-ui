    bool paintPreview(QPainter &painter,const QRect &target,std::vector<MytermCell> &scratch,GraphemeViewport &graphemes,QString &text,const std::shared_ptr<const FontSet>&font) {
        if(retired_||visualSuspended_||!session_||target.isEmpty())return false;
        MytermSnapshot meta{};
        // A live preview borrows current image pixels only for this paint.
        struct Release {TerminalView *view;bool hidden;~Release(){if(hidden)view->requestRenderRelease();} } release{this,!isVisible()&&!livePreview_};
        if(!capturePreview(meta,scratch,graphemes))return false;
        return paintPreviewCells(painter,target,meta,scratch,graphemes,text,font,true);
    }
    bool paintFrozenPreview(QPainter &painter,const QRect &target,FrozenPreview &f,
                            std::vector<MytermCell> &scratch,QString &text,const std::shared_ptr<const FontSet>&font){
        if(retired_||visualSuspended_)return false;
        if(f.omitted){
            painter.fillRect(target,Qt::black);painter.setPen(Qt::white);painter.setFont(QApplication::font());painter.drawText(target,Qt::AlignCenter,QStringLiteral("Preview paused"));return true;
        }
        const size_t n=size_t(f.meta.cols)*f.meta.rows;
        if(!n||f.rowOffsets.size()!=size_t(f.meta.rows)+1)return false;
        scratch.assign(n,MytermCell{0,0xffffff,f.meta.default_bg,MYTERM_DEFAULT_BG,{}});
        for(size_t y=0;y<f.meta.rows;++y){
            const auto first=f.rowOffsets[y],last=f.rowOffsets[y+1];
            if(last>first)std::copy_n(f.cells.data()+first,last-first,scratch.data()+y*f.meta.cols);
        }
        return paintPreviewCells(painter,target,f.meta,scratch,f.graphemes,text,font,false);
    }
    bool paintPreviewCells(QPainter &painter,const QRect &target,const MytermSnapshot &meta,
                           const std::vector<MytermCell> &scratch,const GraphemeViewport &graphemes,
                           QString &text,const std::shared_ptr<const FontSet>&font,bool liveImages){
        if(!font||target.isEmpty()||!meta.cols||!meta.rows||scratch.size()!=size_t(meta.cols)*meta.rows)return false;
        const qreal baseWidth=meta.cols*font->cellWidth,baseHeight=meta.rows*font->cellHeight;
        const qreal scale=std::min(target.width()/baseWidth,target.height()/baseHeight);
        if(scale<=0)return false;
        painter.save();painter.setClipRect(target,Qt::IntersectClip);
        painter.fillRect(target,Qt::black);
        painter.translate(target.x()+(target.width()-baseWidth*scale)/2,target.y()+(target.height()-baseHeight*scale)/2);
        painter.scale(scale,scale);
        const int cw=font->cellWidth,ch=font->cellHeight;
        const CellGrid glyphGrid(painter);
        const auto images=[&](uint32_t layer){
            if(!meta.has_images||!liveImages)return;
            ImageContext context{painter,QRectF(0,0,baseWidth,baseHeight),cw,ch,
                qreal(cw)/std::max(1,sentCellWidth_),qreal(ch)/std::max(1,sentCellHeight_)};
            myterm_visit_images(session_.get(),layer,visitImage,&context);
        };
        images(0);
        for(uint32_t row=0;row<meta.rows;++row){
            const auto *cells=scratch.data()+size_t(row)*meta.cols;
            // Merge runs of background colors. Most cells have black/default bg.
            for(uint32_t col=0;col<meta.cols;){
                uint32_t first=col,bg=cells[col].bg;
                const bool defaultBg=cells[col].flags&MYTERM_DEFAULT_BG;
                do{++col;}while(col<meta.cols&&cells[col].bg==bg&&bool(cells[col].flags&MYTERM_DEFAULT_BG)==defaultBg);
                if(bg!=0||!defaultBg)painter.fillRect(QRect(int(first)*cw,int(row)*ch,int(col-first)*cw,ch),rgb(bg));
            }
        }
        images(1);
        for(uint32_t row=0;row<meta.rows;++row){
            const auto *cells=scratch.data()+size_t(row)*meta.cols;
            for(uint32_t col=0;col<meta.cols;){
                const auto &cell=cells[col];
                if(!cell.ch || (cell.ch==' '&&!cell.combining[0]) || (cell.flags&MYTERM_SPACER)){++col;continue;}
                const uint32_t fg=cell.fg, style=cell.flags&(MYTERM_BOLD|MYTERM_ITALIC);
                const int x=int(col)*cw;
                const int span=(cell.flags&MYTERM_WIDE)&&col+1<meta.cols?2:1;
                if(drawCellGlyph(painter,glyphGrid,cell,x,int(row)*ch,span*cw,ch,rgb(fg))){++col;continue;}
                painter.setPen(rgb(fg));
                painter.setFont(font->styles[(style&MYTERM_BOLD?1:0)|(style&MYTERM_ITALIC?2:0)]);
                text.clear();
                if(asciiCell(cell)){
                    do{appendCell(text,cells[col]);++col;}while(col<meta.cols&&asciiCell(cells[col])&&cells[col].fg==fg&&(cells[col].flags&(MYTERM_BOLD|MYTERM_ITALIC))==style);
                }else{
                    appendCell(text,cell,graphemes.store,size_t(row)*meta.cols+col);++col;
                    painter.save();painter.setClipRect(QRect(x,int(row)*ch,span*cw,ch),Qt::IntersectClip);
                    painter.drawText(QPointF(x,int(row)*ch+font->baseline),text);painter.restore();continue;
                }
                painter.drawText(QPointF(x,int(row)*ch+font->baseline),text);
            }
        }
        images(2);
        painter.restore();
        if(meta.has_images&&!liveImages){
            // No frozen decoded pixel copy. Stable small label while the
            // inactive group remains frozen; the live pane still owns images.
            painter.save();painter.setClipRect(target,Qt::IntersectClip);painter.setFont(QApplication::font());
            const auto label=QStringLiteral("Image preview paused");
            const QRect box(target.x(),target.bottom()-20,std::min(target.width(),painter.fontMetrics().horizontalAdvance(label)+8),21);
            painter.fillRect(box,palette().color(QPalette::Window));painter.setPen(palette().color(QPalette::WindowText));
            painter.drawText(box,Qt::AlignCenter,painter.fontMetrics().elidedText(label,Qt::ElideRight,box.width()-4));painter.restore();
        }
        return true;
    }
