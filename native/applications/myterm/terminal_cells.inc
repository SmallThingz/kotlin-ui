    // QPainter already has the system damage clip. Limit model traversal and
    // image conversion too, while retaining complete shaped ASCII runs.
    void paintContents(QPainter &painter,const QRegion &damage,PaintWork *work=nullptr) {
        if(damage.isEmpty())return;
        const QRect dirty=damage.boundingRect();
        painter.fillRect(dirty, defaultBg_);
        if (!error_.isEmpty()) {
            painter.setFont(fontSet_->normal);
            painter.setPen(chromeForegroundOnTerminal(QPalette::Text));
            painter.drawText(rect().adjusted(margin, margin, -margin, -margin),
                             Qt::AlignLeft | Qt::TextWordWrap, error_);
            return;
        }
        if (!meta_.cols || cells_.size() != static_cast<size_t>(meta_.cols) * meta_.rows)
            return;

        const int firstRow = std::clamp((dirty.top() - margin) / cellHeight_, 0, static_cast<int>(meta_.rows) - 1);
        const int lastRow = std::clamp((dirty.bottom() - margin) / cellHeight_, 0, static_cast<int>(meta_.rows) - 1);
        const auto columnsInRow=[&](int y)->std::pair<uint32_t,uint32_t> {
            const int gridWidth=int(meta_.cols)*cellWidth_;
            int left=margin+gridWidth,right=margin;
            const auto add=[&](const QRect &r) {
                if(r.top()<y+cellHeight_&&r.bottom()>=y) {
                    left=std::min(left,r.left());right=std::max(right,r.right()+1);
                }
            };
            if(damage.rectCount()==1)add(dirty);
            else for(const QRect &r:damage)add(r);
            left=std::clamp(left-margin,0,gridWidth);
            right=std::clamp(right-margin,0,gridWidth);
            if(left>=right)return {0,0};
            return {uint32_t(left/cellWidth_),uint32_t((right+cellWidth_-1)/cellWidth_)};
        };
        if(!drawImages(painter, 0, damage,work))return;
        for (int row = firstRow; row <= lastRow; ++row) {
            const int y = margin + row * cellHeight_;
            const size_t rowStart = static_cast<size_t>(row) * meta_.cols;
            const auto paintBg = [&](uint32_t col) {
                size_t index = rowStart + col;
                return selected(index) || !(cells_[index].flags & MYTERM_DEFAULT_BG);
            };
            const auto [lo,hi]=columnsInRow(y);
            if(work)work->bgCells+=hi-lo;
            for (uint32_t col = lo; col < hi;) {
                if (!paintBg(col)) {
                    do { ++col; } while (col < hi && !paintBg(col));
                    continue;
                }
                const uint32_t start = col;
                const QColor color = effectiveBg(rowStart + col);
                do { ++col; } while (col < hi && paintBg(col) && effectiveBg(rowStart + col) == color);
                painter.fillRect(QRect(margin + static_cast<int>(start) * cellWidth_, y,
                                      static_cast<int>(col - start) * cellWidth_, cellHeight_), color);
            }
        }
        if(!drawImages(painter, 1, damage,work))return;
        const CellGrid glyphGrid(painter);
        for (int row = firstRow; row <= lastRow; ++row) {
            const int y = margin + row * cellHeight_;
            const size_t rowStart = static_cast<size_t>(row) * meta_.cols;
            // Text uses arbitrary fallback fonts for codepoints outside ASCII.
            // They are constrained to exact cell coordinates to maintain a grid.
            // Common ASCII text is drawn as a reusable contiguous run.
            const auto [lo,hi]=columnsInRow(y);
            if(lo==hi)continue;
            const uint32_t bleed=fontSet_->horizontalBleed;
            uint32_t first=lo>bleed?lo-bleed:0;
            const uint32_t last=std::min(meta_.cols,hi+bleed);
            constexpr uint32_t runStyle=MYTERM_BOLD|MYTERM_ITALIC|MYTERM_UNDERLINE|MYTERM_STRIKE;
            // Never restart shaping in the middle of a ligature or shift the
            // origin of a run laid out at fractional font advances. Expand
            // only the first intersecting run back to its original start.
            if(first && asciiCell(cells_[rowStart+first])) {
                const uint32_t style=cells_[rowStart+first].flags&runStyle;
                const QColor color=effectiveFg(rowStart+first);
                uint32_t start=first;
                while(start) {
                    const size_t index=rowStart+start-1;
                    const auto &cell=cells_[index];
                    if(!asciiCell(cell)||(cell.flags&runStyle)!=style||effectiveFg(index)!=color)break;
                    --start;
                }
                // The original outer loop skips leading spaces, while an
                // existing ASCII group can include trailing/internal spaces.
                while(start<first&&cells_[rowStart+start].ch==' ')++start;
                first=start;
            }
            for (uint32_t col = first; col < last;) {
                const size_t index = rowStart + col;
                const MytermCell &cell = cells_[index];
                if (cell.flags & MYTERM_SPACER || cell.ch == 0 || (cell.ch == ' '&&!cell.combining[0])) {
                    if ((cell.flags & (MYTERM_UNDERLINE | MYTERM_STRIKE)) && !(cell.flags & MYTERM_SPACER))
                        drawDecorations(painter, cell.flags, effectiveFg(index),
                                        margin + static_cast<int>(col) * cellWidth_, y, cellWidth_);
                    if(work)++work->fgCells;
                    ++col;
                    continue;
                }
                const QColor color = effectiveFg(index);
                const uint32_t style = cell.flags & (MYTERM_BOLD | MYTERM_ITALIC | MYTERM_UNDERLINE | MYTERM_STRIKE);
                const int x = margin + static_cast<int>(col) * cellWidth_;
                const int span=(cell.flags&MYTERM_WIDE)&&col+1<meta_.cols?2:1;
                if(drawCellGlyph(painter,glyphGrid,cell,x,y,span*cellWidth_,cellHeight_,color)) {
                    drawDecorations(painter,style,color,x,y,span*cellWidth_);
                    if(work)++work->fgCells;
                    ++col;
                    continue;
                }
                painter.setPen(color);
                painter.setFont(fontSet_->styles[(style & MYTERM_BOLD ? 1 : 0) | (style & MYTERM_ITALIC ? 2 : 0)]);
                if (asciiCell(cell)) {
                    const uint32_t start = col;
                    run_.clear();
                    do {
                        run_.append(QChar(static_cast<ushort>(cells_[rowStart + col].ch)));
                        ++col;
                    } while (col < meta_.cols && asciiCell(cells_[rowStart + col])
                             && (cells_[rowStart + col].flags & (MYTERM_BOLD | MYTERM_ITALIC | MYTERM_UNDERLINE | MYTERM_STRIKE)) == style
                             && effectiveFg(rowStart + col) == color);
                    if(work)work->fgCells+=col-start;
                    painter.drawText(QPointF(x, y + baseline_), run_);
                    drawDecorations(painter, style, color, x, y,
                                    static_cast<int>(col - start) * cellWidth_);
                } else {
                    glyph_.clear();
                    appendCell(glyph_, cell,graphemes_.store,index);
                    painter.save();
                    painter.setClipRect(QRect(x, y, span * cellWidth_, cellHeight_), Qt::IntersectClip);
                    painter.drawText(QPointF(x, y + baseline_), glyph_);
                    painter.restore();
                    drawDecorations(painter, style, color, x, y, span * cellWidth_);
                    if(work)++work->fgCells;
                    ++col;
                }
            }
        }
        if(!drawImages(painter, 2, damage,work))return;
        drawCursor(painter,glyphGrid);
        paintExitFooter(painter,damage);
    }
