    void drawDecorations(QPainter &painter, uint32_t style, QColor color, int x, int y, int width) const {
        if (!(style & (MYTERM_UNDERLINE | MYTERM_STRIKE))) return;
        painter.setPen(color);
        if (style & MYTERM_UNDERLINE) painter.drawLine(x, y + cellHeight_ - 2, x + width - 1, y + cellHeight_ - 2);
        if (style & MYTERM_STRIKE) painter.drawLine(x, y + baseline_ / 2, x + width - 1, y + baseline_ / 2);
    }

    void drawCursor(QPainter &painter,const CellGrid &glyphGrid) const {
        if (meta_.exited || meta_.display_offset || meta_.cursor_shape == MYTERM_CURSOR_HIDDEN
                || meta_.cursor_col >= meta_.cols || meta_.cursor_row >= meta_.rows) return;
        const size_t index = static_cast<size_t>(meta_.cursor_row) * meta_.cols + meta_.cursor_col;
        if (index >= cells_.size()) return;
        const MytermCell &cell = cells_[index];
        const int span = (cell.flags & MYTERM_WIDE) && meta_.cursor_col + 1 < meta_.cols ? 2 : 1;
        const QRect box(margin + static_cast<int>(meta_.cursor_col) * cellWidth_,
                        margin + static_cast<int>(meta_.cursor_row) * cellHeight_, cellWidth_ * span, cellHeight_);
        const QColor cursor = rgb(cell.fg);
        if (!hasFocus() || meta_.cursor_shape == MYTERM_CURSOR_HOLLOW) {
            painter.setPen(cursor);
            painter.drawRect(box.adjusted(0, 0, -1, -1));
        } else if (meta_.cursor_shape == MYTERM_CURSOR_BEAM) {
            painter.fillRect(box.x(), box.y(), 2, box.height(), cursor);
        } else if (meta_.cursor_shape == MYTERM_CURSOR_UNDERLINE) {
            painter.fillRect(box.x(), box.bottom() - 1, box.width(), 2, cursor);
        } else {
            painter.fillRect(box, cursor);
            if (!(cell.flags & MYTERM_SPACER) && cell.ch) {
                if(drawCellGlyph(painter,glyphGrid,cell,box.x(),box.y(),box.width(),box.height(),rgb(cell.bg)))return;
                painter.setPen(rgb(cell.bg));
                painter.setFont(fontSet_->styles[(cell.flags & MYTERM_BOLD ? 1 : 0) | (cell.flags & MYTERM_ITALIC ? 2 : 0)]);
                QString glyph;
                appendCell(glyph, cell,graphemes_.store,index);
                if(cell.flags&MYTERM_GRAPHEME_OVERFLOW){
                    painter.save();painter.setClipRect(box,Qt::IntersectClip);
                    painter.drawText(QPointF(box.x(), box.y() + baseline_),glyph);painter.restore();
                }else painter.drawText(QPointF(box.x(), box.y() + baseline_), glyph);
            }
        }
    }
