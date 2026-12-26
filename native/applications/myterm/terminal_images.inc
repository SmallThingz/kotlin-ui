    struct ImageContext {
        QPainter &painter;
        QRectF grid;
        int cellWidth, cellHeight;
        qreal logicalPerPixelX, logicalPerPixelY;
        const QRegion *damage=nullptr;
        PaintWork *work=nullptr;
    };
    static void visitImage(void *opaque, const MytermImage *image) noexcept {
        if (!opaque || !image || !image->pixels || !image->width || !image->height
                || !image->src_w || !image->src_h || !image->dest_w || !image->dest_h
                || image->src_x > image->width || image->src_w > image->width - image->src_x
                || image->src_y > image->height || image->src_h > image->height - image->src_y
                || image->width > static_cast<uint32_t>(std::numeric_limits<int>::max())
                || image->height > static_cast<uint32_t>(std::numeric_limits<int>::max())) return;
        auto &ctx = *static_cast<ImageContext *>(opaque);
        size_t bpp = 0;
        QImage::Format format = QImage::Format_Invalid;
        switch (image->format) {
            case 0: bpp = 3; format = QImage::Format_RGB888; break;
            case 1: bpp = 4; format = QImage::Format_RGBA8888; break;
            case 4: bpp = 1; format = QImage::Format_Grayscale8; break;
            case 3: bpp = 2; break;
            default: return;
        }
        if (image->width > std::numeric_limits<size_t>::max() / bpp) return;
        const size_t stride = static_cast<size_t>(image->width) * bpp;
        if (!stride || stride > static_cast<size_t>(std::numeric_limits<qsizetype>::max())
                || image->height > image->len / stride) return;
        const QRectF dest(margin + static_cast<qreal>(image->col) * ctx.cellWidth + image->offset_x * ctx.logicalPerPixelX,
                          margin + static_cast<qreal>(image->row) * ctx.cellHeight + image->offset_y * ctx.logicalPerPixelY,
                          image->dest_w * ctx.logicalPerPixelX, image->dest_h * ctx.logicalPerPixelY);
        const QRectF gridVisible=dest.intersected(ctx.grid);
        if(gridVisible.isEmpty())return;
        // Keep the original image origin and scaling. A logical-pixel fringe
        // is conservative at fractional DPR and nearest-sample boundaries.
        QRectF visible=gridVisible;
        if(ctx.damage) {
            if(!ctx.damage->intersects(gridVisible.adjusted(-1,-1,1,1).toAlignedRect()))return;
            visible=visible.intersected(QRectF(ctx.damage->boundingRect()).adjusted(-1,-1,1,1));
            if(visible.isEmpty())return;
        }
        const QRectF source(image->src_x, image->src_y, image->src_w, image->src_h);
        if (format != QImage::Format_Invalid) {
            const QImage view(image->pixels, static_cast<int>(image->width),
                static_cast<int>(image->height), static_cast<qsizetype>(stride), format);
            if (!view.isNull()) ctx.painter.drawImage(dest, view, source);
            return;
        }
        // Gray+alpha conversion uses a bounded row chunk only.
        constexpr uint32_t chunkPixels = 4096;
        alignas(4) uchar rgba[chunkPixels * 4];
        const qreal sx = dest.width() / image->src_w, sy = dest.height() / image->src_h;
        const uint32_t firstRow = static_cast<uint32_t>(std::clamp(std::floor((visible.top() - dest.top()) / sy), 0.0, static_cast<double>(image->src_h)));
        const uint32_t lastRow = static_cast<uint32_t>(std::clamp(std::ceil((visible.bottom() - dest.top()) / sy), 0.0, static_cast<double>(image->src_h)));
        const uint32_t gridFirstCol=static_cast<uint32_t>(std::clamp(std::floor((gridVisible.left()-dest.left())/sx),0.0,double(image->src_w)));
        const uint32_t gridLastCol=static_cast<uint32_t>(std::clamp(std::ceil((gridVisible.right()-dest.left())/sx),0.0,double(image->src_w)));
        const uint32_t visibleFirstCol=static_cast<uint32_t>(std::clamp(std::floor((visible.left()-dest.left())/sx),0.0,double(image->src_w)));
        const uint32_t visibleLastCol=static_cast<uint32_t>(std::clamp(std::ceil((visible.right()-dest.left())/sx),0.0,double(image->src_w)));
        // Preserve the original chunk destinations so QPainter's fixed-point
        // scaling and alpha interpolation are identical to a complete paint.
        const uint32_t firstCol=gridFirstCol+((visibleFirstCol-gridFirstCol)/chunkPixels)*chunkPixels;
        for (uint32_t y = firstRow; y < lastRow; ++y) {
            const uchar *row = image->pixels + static_cast<size_t>(image->src_y + y) * stride;
            for (uint32_t x = firstCol; x < visibleLastCol;) {
                const uint32_t count = std::min(chunkPixels, gridLastCol - x);
                if(ctx.work)ctx.work->grayPixels+=count;
                const uchar *in = row + static_cast<size_t>(image->src_x + x) * 2;
                for (uint32_t n = 0; n < count; ++n) {
                    const uchar gray = in[n * 2];
                    rgba[n * 4] = gray; rgba[n * 4 + 1] = gray; rgba[n * 4 + 2] = gray;
                    rgba[n * 4 + 3] = in[n * 2 + 1];
                }
                const QImage view(static_cast<const uchar *>(rgba), static_cast<int>(count), 1,
                                  static_cast<qsizetype>(count * 4), QImage::Format_RGBA8888);
                ctx.painter.drawImage(QRectF(dest.x() + x * sx, dest.y() + y * sy, count * sx, sy), view);
                x += count;
            }
        }
    }

    bool drawImages(QPainter &painter, uint32_t layer,const QRegion &damage,PaintWork *work) {
        if (!session_ || !meta_.cols || !meta_.rows || !meta_.has_images) return true;
        const QRectF grid(margin, margin, meta_.cols * cellWidth_, meta_.rows * cellHeight_);
        painter.save();
        painter.setClipRect(grid, Qt::IntersectClip);
        const qreal sx=static_cast<qreal>(cellWidth_)/std::max(1,sentCellWidth_);
        const qreal sy=static_cast<qreal>(cellHeight_)/std::max(1,sentCellHeight_);
        ImageContext context{painter, grid, cellWidth_, cellHeight_,sx,sy,&damage,work};
        const bool stable=imageRevision_?myterm_visit_images_at(session_.get(),layer,imageRevision_,visitImage,&context)!=0:
            (myterm_visit_images(session_.get(),layer,visitImage,&context),true);
        painter.restore();
        if(!stable){
            // A PTY mutation between snapshot and a paint layer must never
            // leave partial pixels from an unexpected image generation.
            snapshotDirty_=true;
            if(!imageRecoveryQueued_){
                imageRecoveryQueued_=true;
                QTimer::singleShot(0,this,[this]{
                    imageRecoveryQueued_=false;
                    if(isVisible()&&ready()&&!visualSuspended_){refresh();schedulePaint();}
                });
            }
        }
        return stable;
    }
