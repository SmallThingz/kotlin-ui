#include "myterm.h"
#include "myterm_ui.h"
#include "keys.hpp"
#include "wayland_trim.hpp"
#include "page_stack.hpp"
#include "notification_router.hpp"
#include "native_icon_theme.hpp"
#include <smallthingz/chrome.hpp>
#include <smallthingz/overview.hpp>

#include <QAction>
#include <QApplication>
#include <QByteArray>
#include <QBuffer>
#include <QClipboard>
#include <QCommandLineParser>
#include <QContextMenuEvent>
#include <QCloseEvent>
#include <QMessageBox>
#include <QPushButton>
#include <QScopedValueRollback>
#include <QFocusEvent>
#include <QFontDatabase>
#include <QFontMetrics>
#include <QInputMethodEvent>
#include <QKeyEvent>
#include <QMainWindow>
#include <QMenu>
#include <QStyle>
#include <QCommonStyle>
#include <QStyleFactory>
#include <QSaveFile>
#include <QFile>
#include <QFileInfo>
#include <unordered_map>
#include <QMouseEvent>
#include <QPainter>
#include <QtMath>
#include <QPointer>
#include <QFontMetricsF>
#include <QHash>
#include <QImage>
#include <QJsonDocument>
#include <QJsonObject>
#include <QResizeEvent>
#include <QScrollBar>
#include <QSocketNotifier>
#include <QSplitter>
#include <QStackedWidget>
#include <QWindow>
#include <QRegion>
#include <QDBusConnection>
#include <QDBusPendingCall>
#include <QDBusVirtualObject>
#include <QDBusMessage>
#include <QVariantMap>
#include <QFontInfo>
#include <QTemporaryDir>
#include <QTemporaryFile>
#include <QMimeData>
#include <QDir>
#include <QProcess>

#include <QTimer>
#include <QBasicTimer>
#include <QTimerEvent>
#include <QToolTip>
#include <QElapsedTimer>
#include <QThread>
#include <QWheelEvent>

#include <algorithm>
#include <array>
#include <cstdint>
#include <memory>
#include <optional>
#include <functional>
#include <limits>
#include <cstddef>
#include <cmath>
#include <vector>
#include <utility>
#include <cerrno>
#include <signal.h>
#include <sys/socket.h>
#include <unistd.h>
#if defined(__GLIBC__)
#include <malloc.h>
#endif

#include "terminal_view.hpp"

namespace {
using smallthingz::chromeSurface;
using smallthingz::ChromeMenu;
using smallthingz::contextMenuPalette;
using smallthingz::refreshTooltipPalette;
using smallthingz::OverviewScrollStyle;
using smallthingz::OverviewViewport;

class Overview final : public QWidget {
public:
    struct Entry {QPointer<TerminalView> view; int group; int pane; bool live; QString title;};
    explicit Overview(QWidget *parent=nullptr):QWidget(parent) {
        setFocusPolicy(Qt::StrongFocus);setAttribute(Qt::WA_OpaquePaintEvent);
        setMouseTracking(true);
        scroll_=new QScrollBar(Qt::Vertical,this);
        auto *scrollStyle=new OverviewScrollStyle;scrollStyle->setParent(scroll_);scroll_->setStyle(scrollStyle);
        scroll_->setFocusPolicy(Qt::NoFocus);
        connect(scroll_,&QScrollBar::valueChanged,this,[this]{hovered_=closeHovered_=-1;updateLive();if(!visualSuspended_)update();});
    }
    void setCallbacks(std::function<void(int)> choose,std::function<void()> close,std::function<void(int)> remove,std::function<void()> add,std::function<void(int)> cycle,std::function<void(const QRegion&)> paint) {
        choose_=std::move(choose);close_=std::move(close);remove_=std::move(remove);add_=std::move(add);cycle_=std::move(cycle);damage_=std::move(paint);
    }
    void setEntries(QList<Entry> entries,int selected){
        entries_=std::move(entries);selected_=selected;hovered_=closeHovered_=-1;addHovered_=false;
        previewDirty_.assign(size_t(entries_.size()),false);
        index_.clear();for(int i=0;i<entries_.size();++i)if(entries_[i].view)index_.insert(entries_[i].view->paneId(),i);
        for(auto it=frozen_.begin();it!=frozen_.end();){
            const auto i=index_.value(it->first,-1);
            if(i>=0&&!entries_[i].live)++it;else {if(it->second)frozenBytes_-=charge(*it->second);it=frozen_.erase(it);}
        }
        if(frozen_.bucket_count()>256&&frozen_.size()<frozen_.bucket_count()/4)frozen_.rehash(frozen_.size());
        if(index_.capacity()>256&&index_.size()<index_.capacity()/4)index_.squeeze();trimVector(previewDirty_);
        layoutCards();if(isVisible())ensureVisible(selected_);if(!visualSuspended_)update();
    }
    void projectSelection(int index){setSelected(index);}
    const QList<Entry> &entries()const{return entries_;}
    int selected()const{return selected_;}
    int renderedTiles()const{return renderedTiles_;}
    QRect cardRect(int i)const{return geometryModel().map(cards_.value(i));}
    int visibleTiles()const{auto [a,b]=visibleRange();int count=0;for(int i=a;i<b;++i)if(viewport().intersects(previewRect(i)))++count;return count;}
    QRect closeRect(int i)const{return OverviewViewport::closeRect(cardRect(i));}
    QRect addRect()const{
        const int extent=std::min(width(),addWidth_);
        return QRect(width()-extent,0,extent,std::min(toolbarHeight_,height()));
    }
    QRect toolbarTitleRect()const{return QRect(0,0,addRect().left(),std::min(toolbarHeight_,height()));}
    QRect groupTitleRect(int g)const{
        if(g<0||g>=groupCards_.size()||size_t(g)>=groupFirst_.size())return {};
        const auto group=geometryModel().map(groupCards_[g]);
        // Match the actual card edge instead of painting a continuous strip
        // across the gaps between neighboring one-pane groups.
        const int first=groupFirst_[size_t(g)];
        const int step=viewport().width()/std::max(1,columns_);
        const int gap=std::max(0,step-cards_.value(first).width());
        return QRect(group.x(),group.y(),std::max(0,group.width()-gap),std::min(headerHeight_,group.height()));
    }
    bool verifyZeroPadding()const{
        if(cards_.isEmpty()||groupCards_.isEmpty()||scroll_->width()!=scrollWidth()||
           scrollWidth()!=std::min(6,std::max(0,width()/6))||viewport().width()!=std::max(0,width()-scrollWidth()))return false;
        const auto size=cards_[0].size();
        QRegion occupied;
        for(int i=0;i<entries_.size();++i){
            const auto card=cards_[i],box=groupCards_[entries_[i].group];
            if(card.size()!=size||!box.contains(card)||occupied.intersects(card))return false;
            if(card.top()<box.top()+headerHeight_||previewRect(i)!=cardRect(i).adjusted(1,1,-1,-1))return false;
            if(entries_[i].pane==0&&groupTitleRect(entries_[i].group).left()!=cardRect(i).left())return false;
            occupied+=card;
        }
        return size.width()<width()/3 && size.height()<height()/2;
    }
    void ensureVisible(int i){
        const int page=viewportHeight();
        if(i<0||i>=cards_.size()||page<=0)return;
        const auto r=cards_[i];if(r.isEmpty())return;
        // If a scaled heading and tile cannot both fit, prioritize the tile.
        // Keeping an entire preceding heading used to scroll the selected
        // card completely out of view at short window heights.
        if(r.height()>=page)scroll_->setValue(r.top());
        else if(r.top()<scroll_->value())
            scroll_->setValue(std::max(0,r.top()-std::min(headerHeight_,page-r.height())));
        else if(r.bottom()>=qint64(scroll_->value())+page)
            scroll_->setValue(r.bottom()-page+1);
    }
    bool verifyAdaptiveChrome()const{
        if(headerHeight_>std::max(1,viewportHeight())||toolbarHeight_>height()/2||
            viewportHeight()!=height()-toolbarHeight_||
            scroll_->isVisible()!=(scroll_->maximum()>0&&viewportHeight()>0&&scrollWidth()>0)||
            addRect().height()!=toolbarHeight_)return false;
        if(headerHeight_>=8&&QFontMetrics(groupFont_,this).height()>headerHeight_)return false;
        if(selected_>=0&&selected_<cards_.size()&&viewportHeight()>0&&!viewport().intersects(cardRect(selected_)))return false;
        return true;
    }
    bool isFrozen(int i)const{
        const auto e=entries_.value(i);if(!e.view)return false;
        auto it=frozen_.find(e.view->paneId());return it!=frozen_.end()&&bool(it->second);
    }
    bool frozenHasImage(int i)const{
        const auto e=entries_.value(i);if(!e.view)return false;
        const auto it=frozen_.find(e.view->paneId());return it!=frozen_.end()&&it->second&&it->second->meta.has_images;
    }
    size_t frozenCells()const{size_t n=0;for(const auto&item:frozen_)if(item.second)n+=item.second->cells.size();return n;}
    static size_t charge(const FrozenPreview &f){return f.cells.size()*sizeof(MytermCell)+f.rowOffsets.size()*sizeof(uint32_t)+myterm_graphemes_bytes(f.graphemes.store);}
    size_t frozenBytes()const{return frozenBytes_;}
    bool releasedGeometry()const{return entries_.capacity()==0&&cards_.capacity()==0&&groupCards_.capacity()==0&&modelGeometry_.capacity()==0&&cardGeometry_.capacity()==0&&groupGeometry_.capacity()==0&&groupFirst_.capacity()==0&&previewDirty_.capacity()==0&&frozen_.empty()&&frozenBytes_==0;}
    bool snapshotText(int i,QStringView marker)const{
        const auto e=entries_.value(i);if(!e.view)return false;
        auto it=frozen_.find(e.view->paneId());if(it==frozen_.end()||!it->second)return false;
        QString text;
        for(const auto &c:it->second->cells)if(c.ch&&c.ch<128)text.append(QChar(ushort(c.ch)));else text.append(QLatin1Char(' '));
        return text.contains(marker);
    }
    void refreshChrome(bool geometry){
        chromeGeometryDirty_|=geometry;
        if(visualSuspended_||!isVisible())return;
        if(chromeGeometryDirty_){chromeGeometryDirty_=false;layoutCards();ensureVisible(selected_);}
        damage(QRegion(rect()));
    }
    void setVisualSuspended(bool b){
        if(visualSuspended_==b)return;visualSuspended_=b;std::fill(previewDirty_.begin(),previewDirty_.end(),false);
        if(b){
            fonts_.clear();std::vector<MytermCell>().swap(scratch_);graphemes_.reset();QString().swap(text_);
            // Frozen previews are visual copies, not the pane's authoritative
            // terminal state. If the entire window cannot be observed, return
            // their memory too. Visible overview sessions still freeze inactive
            // panes; after exposure we take fresh snapshots only as painted.
            std::unordered_map<uint32_t,std::unique_ptr<FrozenPreview>>().swap(frozen_);
            frozenBytes_=0;
        }
        else if(isVisible()){
            if(chromeGeometryDirty_){chromeGeometryDirty_=false;layoutCards();ensureVisible(selected_);}
            update();
        }
        updateLive();
    }
    void outputChanged(TerminalView *view){
        if(visualSuspended_||!isVisible())return;
        const int i=index_.value(view->paneId(),-1);
        if(i>=0&&entries_[i].live&&viewport().intersects(cardRect(i))&&!previewDirty_[size_t(i)]){
            previewDirty_[size_t(i)]=true;damage(QRegion(previewRect(i)).intersected(viewport()));
        }
    }
    bool verifyPartialPaint() {
        if(entries_.isEmpty())return false;
        ensureVisible(0);
        if(QGuiApplication::platformName().startsWith("wayland"))return !borderRegion(0).intersects(previewRect(0).adjusted(0,closeSize,0,0));
        // Drain initial full expose/update before deliberately measuring partial
        // damage. This is test-only; production does not spin an event loop.
        QCoreApplication::processEvents();
        repaint(borderRegion(0));if(renderedTiles_!=0){fprintf(stderr,"overview border repaint rendered %d tiles\n",renderedTiles_);return false;}
        repaint(previewRect(0));if(renderedTiles_!=1){fprintf(stderr,"overview tile repaint rendered %d tiles\n",renderedTiles_);return false;}return true;
    }
    void cycle(int delta){if(cycle_)cycle_(delta);}
    void release() {
        for(const auto&e:entries_)if(e.view)e.view->setLivePreview(false);
        QList<Entry>().swap(entries_);QList<QRect>().swap(cards_);QList<QRect>().swap(groupCards_);QList<QPointer<TerminalView>>().swap(liveVisible_);QHash<uint32_t,int>().swap(index_);scroll_->setRange(0,0);scroll_->hide();std::fill(previewDirty_.begin(),previewDirty_.end(),false);fonts_.clear();std::unordered_map<uint32_t,std::unique_ptr<FrozenPreview>>().swap(frozen_);frozenBytes_=0;
        std::vector<MytermUiEntry>().swap(modelGeometry_);std::vector<MytermUiRect>().swap(cardGeometry_);std::vector<MytermUiRect>().swap(groupGeometry_);std::vector<int>().swap(groupFirst_);std::vector<bool>().swap(previewDirty_);
        // No screenshot/texture cache; transient cells release on overview close.
        std::vector<MytermCell>().swap(scratch_);graphemes_.reset();QString().swap(text_);
    }
protected:
    void showEvent(QShowEvent *event)override{QWidget::showEvent(event);chromeGeometryDirty_=false;layoutCards();ensureVisible(selected_);updateLive();}
    void hideEvent(QHideEvent *event)override{for(auto &v:liveVisible_)if(v)v->setLivePreview(false);liveVisible_.clear();QWidget::hideEvent(event);}
    void wheelEvent(QWheelEvent *event)override{
        const int delta=event->pixelDelta().y()?event->pixelDelta().y():event->angleDelta().y()/2;
        scroll_->setValue(int(std::clamp<int64_t>(int64_t(scroll_->value())-delta,0,scroll_->maximum())));event->accept();
    }
    void resizeEvent(QResizeEvent*)override{std::fill(previewDirty_.begin(),previewDirty_.end(),false);layoutCards();ensureVisible(selected_);}
    bool event(QEvent *event)override{
#if QT_VERSION >= QT_VERSION_CHECK(6,6,0)
        if(event->type()==QEvent::DevicePixelRatioChange){fonts_.clear();update();}
#endif
        return QWidget::event(event);
    }
    void paintEvent(QPaintEvent *event)override {
        if(visualSuspended_)return;
        QPainter painter(this);auto pal=palette();
        pal.setCurrentColorGroup(!isEnabled()?QPalette::Disabled:isActiveWindow()?QPalette::Active:QPalette::Inactive);
        painter.fillRect(event->rect(),pal.window());
        painter.fillRect(event->rect().intersected(QRect(0,0,width(),std::min(toolbarHeight_,height()))),chromeSurface(pal));
        painter.setRenderHint(QPainter::Antialiasing,false);renderedTiles_=0;
        const QFont normal=QApplication::font();
        QFont section=normal;section.setWeight(QFont::DemiBold);
        painter.setFont(section);
        const QRect toolbarTitle=toolbarTitleRect().adjusted(8,0,-4,0);
        if(event->region().intersects(toolbarTitle)&&toolbarTitle.width()>0&&toolbarTitle.height()>=painter.fontMetrics().height()){
            painter.setPen(pal.windowText().color());
            painter.drawText(toolbarTitle,Qt::AlignVCenter|Qt::AlignLeft,
                painter.fontMetrics().elidedText(QStringLiteral("Panes"),Qt::ElideRight,toolbarTitle.width()));
        }
        painter.setFont(normal);
        if(event->region().intersects(addRect())){
            painter.fillRect(addRect(),addHovered_?pal.highlight():QBrush(chromeSurface(pal)));
            painter.setPen(addHovered_?pal.highlightedText().color():pal.buttonText().color());
            const auto label=QStringLiteral("+  New tab");
            const QRect add=addRect();
            if(add.height()>=painter.fontMetrics().height()&&painter.fontMetrics().horizontalAdvance(label)+8<=add.width())
                painter.drawText(add,Qt::AlignCenter,label);
            else if(!add.isEmpty()){
                // On a genuinely tiny window, retain an unclipped plus hit
                // target rather than forcing a giant label into the canvas.
                const QPoint c=add.center();
                const int extent=std::max(0,std::min(add.width(),add.height())/3);
                painter.drawLine(c-QPoint(extent,0),c+QPoint(extent,0));
                painter.drawLine(c-QPoint(0,extent),c+QPoint(0,extent));
            }
        }
        const QRegion visibleDamage=event->region().intersected(viewport());if(visibleDamage.isEmpty())return;
        painter.setClipRegion(visibleDamage,Qt::IntersectClip);
        const int offset=scroll_->value();
        const auto start=std::lower_bound(groupCards_.cbegin(),groupCards_.cend(),offset,[](const QRect&r,int y){return r.bottom()<y;});
        for(int g=int(start-groupCards_.cbegin());g<groupCards_.size()&&groupCards_[g].top()<qint64(offset)+viewportHeight();++g){
            const QRect title=groupTitleRect(g);
            if(!visibleDamage.intersects(title))continue;
            painter.fillRect(title,chromeSurface(pal));
            const auto it=entries_.cbegin()+groupFirst_[size_t(g)];
            painter.setPen(pal.windowText().color());painter.setFont(groupFont_);
            const auto labelRect=title.adjusted(6,0,-6,0);
            if(labelRect.width()>0&&labelRect.height()>=painter.fontMetrics().height())
                painter.drawText(labelRect,Qt::AlignVCenter|Qt::AlignLeft,
                painter.fontMetrics().elidedText(it->title,Qt::ElideRight,labelRect.width()));
        }
        painter.setFont(normal);
        const auto [first,last]=visibleRange();size_t peakScratch=0;
        for(int i=first;i<last;++i){
            const QRect card=cardRect(i);
            if(!visibleDamage.intersects(card))continue;
            const bool selected=i==selected_,hovered=i==hovered_;
            const QRect preview=previewRect(i),close=closeRect(i);
            const auto border=selected?pal.highlight().color():hovered?pal.midlight().color():pal.mid().color();
            // Only paint the one-pixel border (no card padding).
            for(const QRect &r:QRegion(card).subtracted(preview))painter.fillRect(r,border);
            const QRegion content=QRegion(preview).subtracted(close);
            if(entries_[i].view&&!preview.isEmpty()&&visibleDamage.intersects(content)){
                painter.fillRect(preview,Qt::black);
                auto *view=entries_[i].view.data();const int size=view->previewFontSize();
                auto &font=fonts_[size];if(!font)font=sharedFonts(size,this);
                if(entries_[i].live){
                    previewDirty_[size_t(i)]=false;
                    if(view->paintPreview(painter,preview,scratch_,graphemes_,text_,font))++renderedTiles_;
                }else{
                    auto [found,inserted]=frozen_.try_emplace(view->paneId());auto &f=found->second;
                    if(inserted){
                        constexpr size_t budget=8*1024*1024;
                        if(frozenBytes_<budget){
                            auto fresh=std::make_unique<FrozenPreview>();
                            if(view->freezePreview(*fresh,scratch_,budget-frozenBytes_)){frozenBytes_+=charge(*fresh);f=std::move(fresh);}
                        }
                    }
                    if(f&&view->paintFrozenPreview(painter,preview,*f,scratch_,text_,font))++renderedTiles_;
                    else if(!f){painter.setPen(Qt::white);painter.setFont(QApplication::font());painter.drawText(preview,Qt::AlignCenter,QStringLiteral("Preview paused"));++renderedTiles_;}
                }
            }
            if(visibleDamage.intersects(content))peakScratch=std::max(peakScratch,scratch_.size());
            if(visibleDamage.intersects(close)){
                const bool closeHot=i==closeHovered_;
                painter.fillRect(close,closeHot?pal.highlight():QBrush(chromeSurface(pal)));
                painter.setPen(closeHot?pal.highlightedText().color():pal.buttonText().color());
                const int inset=std::max(2,close.width()/4);
                painter.drawLine(close.topLeft()+QPoint(inset,inset),close.bottomRight()-QPoint(inset,inset));
                painter.drawLine(close.topRight()+QPoint(-inset,inset),close.bottomLeft()+QPoint(inset,-inset));
            }
        }
        if(visibleDamage.contains(viewport())&&peakScratch&&scratch_.capacity()>8192&&peakScratch<scratch_.capacity()/4){scratch_.resize(peakScratch);std::vector<MytermCell>(scratch_).swap(scratch_);}
    }
    void mouseMoveEvent(QMouseEvent *event)override {
        const QPoint point=event->position().toPoint();
        const bool addHover=addRect().contains(point);
        QRegion changed;
        if(addHover!=addHovered_){addHovered_=addHover;changed+=addRect();}
        const int next=indexAt(point);
        if(next!=hovered_){const int before=hovered_;hovered_=next;changed+=borderRegion(before);changed+=borderRegion(next);}
        const int closeNext=next>=0&&closeRect(next).contains(point)?next:-1;
        if(closeNext!=closeHovered_){
            if(closeHovered_>=0)changed+=closeRect(closeHovered_);
            closeHovered_=closeNext;
            if(closeHovered_>=0)changed+=closeRect(closeHovered_);
        }
        damage(changed);
    }
    void leaveEvent(QEvent *event)override {const int old=hovered_;hovered_=closeHovered_=-1;QRegion changed=borderRegion(old);if(addHovered_){addHovered_=false;changed+=addRect();}damage(changed);QWidget::leaveEvent(event);}
    void mousePressEvent(QMouseEvent *event)override {
        const QPoint point=event->position().toPoint();
        const bool left=event->button()==Qt::LeftButton,middle=event->button()==Qt::MiddleButton;
        if(left||middle){
            const int index=indexAt(point);
            event->accept();
            if(left&&addRect().contains(point)){if(add_)add_();return;}
            if(index>=0){
                if(middle||closeRect(index).contains(point)){if(remove_)remove_(index);}
                else if(left&&choose_)choose_(index);
            }
            return;
        }
        QWidget::mousePressEvent(event);
    }
    void keyPressEvent(QKeyEvent *event)override {
        const auto mods=event->modifiers();
        const uint32_t bits=(mods.testFlag(Qt::ShiftModifier)?1:0)|(mods.testFlag(Qt::ControlModifier)?2:0);
        int32_t delta=0;
        switch(myterm_overview_key(logicalKey(event->key(),mods.testFlag(Qt::KeypadModifier)),bits,event->key()==Qt::Key_Backtab,columns_,&delta)){
        case 1:if(close_)close_();break;
        case 2:if(choose_)choose_(selected_);break;
        case 3:{
            const int k=event->key();
            if(k==Qt::Key_Left||k==Qt::Key_Right||k==Qt::Key_Up||k==Qt::Key_Down)
                delta=myterm_ui_card_neighbor(cardGeometry_.data(),size_t(cards_.size()),size_t(std::max(0,selected_)),
                        k==Qt::Key_Left?0:k==Qt::Key_Right?1:k==Qt::Key_Up?2:3);
            if(delta)cycle(delta);break;
        }
        default:QWidget::keyPressEvent(event);return;
        }
        event->accept();
    }
private:
    template<class T>static void trimVector(std::vector<T>&v){
        if(v.capacity()>256&&v.size()<v.capacity()/4)std::vector<T>(v).swap(v);
    }
    template<class T>static void trimList(QList<T>&v){
        if(v.capacity()>256&&v.size()<v.capacity()/4)v.squeeze();
    }
    void damage(const QRegion &r){if(!r.isEmpty()){if(damage_)damage_(r);else update(r);}}
    QRect previewRect(int i)const{return cardRect(i).adjusted(1,1,-1,-1);}
    QRegion borderRegion(int i)const{return QRegion(cardRect(i)).subtracted(previewRect(i))+closeRect(i);}
    void setSelected(int index){if(index==selected_)return;QRegion r=borderRegion(selected_);selected_=index;ensureVisible(index);r+=borderRegion(selected_);damage(r);}
    OverviewViewport geometryModel()const{return {size(),toolbarHeight_,scroll_->value()};}
    int viewportHeight()const{return viewport().height();}
    QRect viewport()const{return geometryModel().bounds();}
    int scrollWidth()const{return geometryModel().scrollWidth();}
    std::pair<int,int> visibleRange()const{return geometryModel().visibleRange(cards_);}
    int indexAt(const QPoint &p)const{return geometryModel().indexAt(cards_,p);}
    void updateLive(){
        QList<QPointer<TerminalView>> next;
        if(!visualSuspended_&&isVisible()){
            const auto [first,last]=visibleRange();
            for(int i=first;i<last;++i)if(entries_[i].live&&entries_[i].view)next.append(entries_[i].view);
        }
        for(auto &v:liveVisible_)if(v&&!next.contains(v))v->setLivePreview(false);
        for(auto &v:next)if(v&&!liveVisible_.contains(v))v->setLivePreview(true);
        liveVisible_=std::move(next);
    }
    void layoutCards(){
        // Only recompute chrome measurements on actual layout/font changes,
        // never during paint, mouse motion or scrolling.
        const QFont normal=QApplication::font();groupFont_=normal;groupFont_.setWeight(QFont::DemiBold);
        const QFontMetrics normalMetrics(normal,this),sectionMetrics(groupFont_,this);
        toolbarHeight_=std::min(std::max(28,std::clamp(normalMetrics.height(),1,4096)+8),std::max(0,height()/2));
        headerHeight_=std::min(std::clamp(sectionMetrics.height(),18,4092)+4,std::max(1,viewportHeight()));
        if(sectionMetrics.height()>headerHeight_){
            // A viewport shorter than one line of the system UI font cannot
            // display it at full scale. Fit only this heading, preserving the
            // real terminal font and tile aspect, and never clip its glyphs.
            const int desired=std::max(1,headerHeight_-2);
            int px=int(std::clamp(qint64(std::max(1,QFontInfo(groupFont_).pixelSize()))*desired/std::max(1,sectionMetrics.height()),qint64(1),qint64(desired)));
            groupFont_.setPixelSize(px);
            while(px>1&&QFontMetrics(groupFont_,this).height()>desired)groupFont_.setPixelSize(--px);
        }
        addWidth_=int(std::clamp(qint64(normalMetrics.horizontalAdvance(QStringLiteral("+  New tab")))+16,qint64(96),qint64(std::numeric_limits<int>::max())));
        cards_.clear();groupCards_.clear();const auto count=size_t(entries_.size());size_t groupCount=0;
        modelGeometry_.resize(count);cardGeometry_.resize(count);
        groupFirst_.clear();
        for(size_t i=0;i<count;++i){const auto &e=entries_[qsizetype(i)];modelGeometry_[i]={e.view?e.view->paneId():0,uint32_t(e.group),uint32_t(e.pane),0};groupCount=std::max(groupCount,size_t(e.group+1));if(e.pane==0)groupFirst_.push_back(int(i));}
        groupGeometry_.resize(groupCount);
        columns_=myterm_ui_group_cards(modelGeometry_.data(),count,viewport().width(),int(int64_t(height())*viewport().width()/std::max(1,width())),headerHeight_,cardGeometry_.data(),groupGeometry_.data(),groupCount);
        cards_.reserve(qsizetype(count));groupCards_.reserve(qsizetype(groupCount));
        int bottom=0;
        for(size_t i=0;i<count;++i){const auto &r=cardGeometry_[i];cards_.append(QRect(r.x,r.y,r.w,r.h));bottom=std::max(bottom,r.y+r.h);}
        for(size_t i=0;i<groupCount;++i){const auto &r=groupGeometry_[i];groupCards_.append(QRect(r.x,r.y,r.w,r.h));}
        trimVector(modelGeometry_);trimVector(cardGeometry_);trimVector(groupGeometry_);trimVector(groupFirst_);trimList(cards_);trimList(groupCards_);
        scroll_->setGeometry(width()-scrollWidth(),toolbarHeight_,scrollWidth(),viewportHeight());
        scroll_->setPageStep(viewportHeight());scroll_->setRange(0,std::max(0,bottom-viewportHeight()));
        scroll_->setVisible(scroll_->maximum()>0&&viewportHeight()>0&&scrollWidth()>0);
        updateLive();
    }
    std::vector<MytermUiEntry> modelGeometry_;
    std::vector<MytermUiRect> cardGeometry_,groupGeometry_;
    std::vector<bool> previewDirty_;
    std::vector<int> groupFirst_;
    QHash<uint32_t,int> index_;
    QList<QPointer<TerminalView>> liveVisible_;
    QScrollBar *scroll_;
    QList<Entry> entries_;QList<QRect> cards_,groupCards_;std::vector<MytermCell> scratch_;GraphemeViewport graphemes_;QString text_;
    std::unordered_map<uint32_t,std::unique_ptr<FrozenPreview>> frozen_;size_t frozenBytes_=0;
    static constexpr int closeSize=OverviewViewport::closeSize;
    int toolbarHeight_=28,headerHeight_=22,addWidth_=96;
    QFont groupFont_;
    int selected_=0,hovered_=-1,closeHovered_=-1,columns_=1,renderedTiles_=0;bool addHovered_=false,visualSuspended_=false,chromeGeometryDirty_=false;
    QHash<int,std::shared_ptr<const FontSet>> fonts_;
    std::function<void(int)> choose_,remove_,cycle_;std::function<void()> close_,add_;std::function<void(const QRegion&)> damage_;
};

class TestNotificationSink final : public QDBusVirtualObject {
public:
    int received=0; bool correct=true;
    QString introspect(const QString &) const override {
        return QStringLiteral("<interface name=\"org.freedesktop.Notifications\"><method name=\"Notify\"><arg direction=\"out\" type=\"u\"/></method></interface>");
    }
    bool handleMessage(const QDBusMessage &message,const QDBusConnection &connection) override {
        if(message.member()!="Notify")return false;
        const auto args=message.arguments();
        if(args.size()!=8 || args[0].toString()!="MyTerm" ||
           args[5].toStringList()!=QStringList{"default","Open terminal"})correct=false;
        else if(received==0 && (args[3].toString()!="MyTerm" || args[4].toString()!="fixture-one"))correct=false;
        else if(received==1 && (args[3].toString()!="Codex <done> & ready" || args[4].toString()!="fixture-two"))correct=false;
        else if(received==2 && args[3].toString()!="fixture-three")correct=false;
        else if(received==3 && (args[3].toString()!="hidden origin" || args[4].toString()!="task done"))correct=false;
        else if(received==4 && (args[3].toString()!="old origin" || args[4].toString()!="close me"))correct=false;
        ++received;
        connection.send(message.createReply(QVariant::fromValue(quint32(received))));
        return true;
    }
};

class Window final : public QMainWindow {
    struct UiDeleter {void operator()(MytermUiModel *m)const{myterm_ui_free(m);}};
public:
    Window(QByteArray cwd, QByteArray shell, unsigned history, unsigned initialPanes,
           bool focused, QSize initialSize, unsigned fontSize)
        : model_(myterm_ui_new(fontSize)),cwd_(std::move(cwd)), shell_(std::move(shell)), history_(history) {
        setWindowTitle(QStringLiteral("MyTerm"));
        iconTheme_=std::make_unique<NativeIconTheme>(this,[this]{deferChromeRefresh(false);});
        notices_.live=[this](uint32_t pane){return livePane(pane)!=nullptr;};
        notices_.activate=[this](uint32_t pane,const QString &token){
            if(!livePane(pane))return;
            dispatchUi(MYTERM_UI_ACTIVATE_NOTICE_PANE,pane);
            if(!livePane(pane)||activeView()!=livePane(pane))return;
            if(isMinimized())setWindowState(windowState()&~Qt::WindowMinimized);
            show();
            if(!QGuiApplication::platformName().startsWith("wayland"))raise();
            myterm_shm::activationToken(this,token);
            activateWindow();
        };
        trimTimer_.setSingleShot(true);
        connect(&trimTimer_,&QTimer::timeout,this,[this] {
            if(!pendingDamage_.isEmpty()&&windowHandle()&&windowHandle()->isExposed())return;
            const auto left=lastFrameActivity_.isValid()?3000-lastFrameActivity_.elapsed():0;
            if(left>0){trimTimer_.start(int(left));return;}
            myterm_shm::trim(this);
            if(trimRetry_){trimRetry_=false;trimTimer_.start(400);}
        });
        setWindowFlag(Qt::FramelessWindowHint);
        tabs_ = new CurrentPageStack(this);
        tabs_->setFrameShape(QFrame::NoFrame);
        surface_=new CurrentPageStack(this);
        surface_->setFrameShape(QFrame::NoFrame);
        surface_->addWidget(tabs_);
        overview_=new Overview(surface_);
        surface_->addWidget(overview_);
        surface_->setCurrentWidget(tabs_);
        setCentralWidget(surface_);
        clipboardFocusConnection_=connect(qApp,&QApplication::focusChanged,this,[this](QWidget*,QWidget*){
            updateClipboardLease();
        });
        overview_->setCallbacks([this](int i){choosePreview(i);},[this]{hideOverview();},
            [this](int i){if(i>=0&&i<overview_->entries().size()){auto view=overview_->entries()[i].view;if(view)closePane(view);}},
            [this]{newTab(1,true);},[this](int delta){dispatchUi(MYTERM_UI_OVERVIEW_CYCLE,0,delta);},
            [this](const QRegion &r){queueDamage(overview_,r);});
        newTabAction_ = shortcut(QStringLiteral("New tab"), QKeySequence(QStringLiteral("Ctrl+Shift+T")), [this] { newTab(1, true); });
        shortcut("Close tab", QKeySequence("Ctrl+Shift+Q"), [this] {closeTab(tabs_->currentIndex());})->setAutoRepeat(false);
        shortcut("New OS window", QKeySequence("Ctrl+Shift+N"), [this] { QProcess::startDetached(QCoreApplication::applicationFilePath(), {}); });
        closeAction_ = shortcut(QStringLiteral("Close pane / tab"), QKeySequence(QStringLiteral("Ctrl+Shift+W")), [this] { closePane(); });
        closeAction_->setAutoRepeat(false);
        hSplitAction_ = shortcut(QStringLiteral("Split horizontally"), QKeySequence(QStringLiteral("Ctrl+Shift+Return")), [this] { split(Qt::Horizontal); });
        vSplitAction_ = shortcut(QStringLiteral("Split vertically"), QKeySequence(QStringLiteral("Ctrl+Alt+Return")), [this] { split(Qt::Vertical); });
        shortcut(QStringLiteral("Next tab"), QKeySequence(QStringLiteral("Ctrl+PageDown")), [this] {
            dispatchUi(MYTERM_UI_SWITCH_GROUP_DIRECT,0,1);
        });
        shortcut(QStringLiteral("Previous tab"), QKeySequence(QStringLiteral("Ctrl+PageUp")), [this] {
            dispatchUi(MYTERM_UI_SWITCH_GROUP_DIRECT,0,-1);
        });
        shortcut("Next tab (Ctrl+Tab)", QKeySequence("Ctrl+Tab"), [this] {switchGroup(1);});
        shortcut("Previous tab (Ctrl+Shift+Tab)", QKeySequence("Ctrl+Shift+Tab"), [this] {switchGroup(-1);});
        shortcut("Next pane", QKeySequence("Ctrl+Shift+]"), [this] {cyclePane(1);});
        shortcut("Previous pane", QKeySequence("Ctrl+Shift+["), [this] {cyclePane(-1);});
        for(int i=0;i<10;++i) shortcut("Focus pane",QKeySequence(QString("Ctrl+Shift+%1").arg((i+1)%10)),[this,i]{dispatchUi(MYTERM_UI_FOCUS_INDEX,0,i);});
        shortcut("Next layout",QKeySequence("Ctrl+Shift+L"),[this]{toggleZoom();});
        zoomAction_ = shortcut(QStringLiteral("Pane overview"), QKeySequence(QStringLiteral("Ctrl+Space")), [this] { toggleOverview(); });
        zoomAction_->setAutoRepeat(false);
        refreshChromeIcons();
        shortcut("Increase font size",QKeySequence("Ctrl+Shift+="),[this]{changeAllFonts(2);});
        shortcut("Increase font size (+)",QKeySequence("Ctrl+Shift++"),[this]{changeAllFonts(2);});
        shortcut("Decrease font size",QKeySequence("Ctrl+Shift+-"),[this]{changeAllFonts(-2);});
        shortcut("Reset font size",QKeySequence("Ctrl+Shift+Backspace"),[this]{changeAllFonts(0);});
        newTab(initialPanes);
        resize(initialSize);
        if (focused && initialPanes > 1) QTimer::singleShot(0, this, [this] { toggleZoom(); });
    }

    ~Window()override{
        QObject::disconnect(clipboardFocusConnection_);
        clipboardLease_.select(nullptr);
    }

    TerminalView *activeView() const {
        return paneWidget(uiState().pane);
    }
    void updateActiveTitle(){const auto *view=activeView();const QString title=view&&!view->terminalTitle().isEmpty()?view->terminalTitle():QStringLiteral("MyTerm");if(windowTitle()!=title)setWindowTitle(title);}

    static bool waitCloseRisk(TerminalView *view,uint32_t risk){
        if(!view)return false;
        QElapsedTimer timer;timer.start();
        while(timer.elapsed()<2000){
            QCoreApplication::processEvents();
            if(view->closeRisk()==risk)return true;
            QThread::msleep(5);
        }
        return false;
    }

    bool verifyKittyBindings(bool dispatchKeyEvents) {
        auto *original = activeView(); if(!original) return false;
        const int before=tabs_->count(), index=tabs_->currentIndex();
        const auto key=[&](TerminalView *target, int k, Qt::KeyboardModifiers mods) {
            if(!dispatchKeyEvents) {
                // Isolated Wayland kiosks may have no input seat. Validate the
                // registered shortcut and dispatch its action directly there.
                const QKeySequence shortcut(QKeyCombination(mods,Qt::Key(k)));
                for (auto *action:actions()) if(action->shortcut()==shortcut) { action->trigger(); return; }
                return;
            }
            QPointer<TerminalView> guard(target);
            QKeyEvent event(QEvent::KeyPress,k,mods); QApplication::sendEvent(target,&event);
            if(guard){ QKeyEvent release(QEvent::KeyRelease,k,mods); QApplication::sendEvent(guard,&release); }
        };
        const auto mod=Qt::ControlModifier|Qt::ShiftModifier;
        key(original,Qt::Key_T,mod);
        if(tabs_->count()!=before+1 || tabs_->currentIndex()!=index+1) {fprintf(stderr,"new group failed\n");return false;}
        auto *added=activeView(); if(!added || added==original) return false;
        // The real overview must include separate groups, not merely split
        // panes in the active group. Select the old group by clicking its tile.
        key(added,Qt::Key_Space,Qt::ControlModifier);
        if(surface_->currentWidget()!=overview_ || overview_->entries().size()!=totalViews())return false;
        int target=-1;
        for(int i=0;i<overview_->entries().size();++i)if(overview_->entries()[i].view==original){target=i;break;}
        if(target<0)return false;
        overview_->ensureVisible(target);
        const auto previewPixels=overview_->grab().toImage();
        if(previewPixels.isNull() || overview_->renderedTiles()!=overview_->visibleTiles())return false;
        const QPoint point=overview_->cardRect(target).center();
        QMouseEvent click(QEvent::MouseButtonPress,point,overview_->mapToGlobal(point),Qt::LeftButton,Qt::LeftButton,Qt::NoModifier);
        QApplication::sendEvent(overview_,&click);
        if(surface_->currentWidget()!=tabs_ || tabs_->currentIndex()!=index)return false;
        switchGroup(1);
        if(tabs_->currentIndex()!=index+1)return false;
        // Ctrl+Shift+Tab is delivered as either Tab or Backtab depending on
        // compositor and keymap. Exercise both direct translations.
        if(dispatchKeyEvents) {
            key(added,Qt::Key_Backtab,mod);
            if(tabs_->currentIndex()!=index) return false;
            key(activeView(),Qt::Key_Tab,Qt::ControlModifier);
        } else { switchGroup(-1);switchGroup(1); }
        if(tabs_->currentIndex()!=index+1) return false;
        if(!waitCloseRisk(added,MYTERM_CLOSE_SAFE))return false;
        key(added,Qt::Key_Q,mod);
        return tabs_->count()==before && tabs_->currentIndex()==index;
    }

    bool verifyDamageRequestCoalescing(){
        if(!wayland_||!windowHandle()||!windowHandle()->isExposed())return true;
        auto *view=activeView();if(!view)return false;
        // Scope the existing gate to one frame and verify repeated damage
        // keeps one merged entry and one outstanding native request.
        QCoreApplication::processEvents();
        if(!pendingDamage_.isEmpty()&&requestedHandle_!=windowHandle())return false;
        for(int i=0;i<1000;++i){queueDamage(view,QRegion(QRect(0,0,8+i%4,8)));queueRefresh(view);}
        const auto found=std::count_if(pendingDamage_.cbegin(),pendingDamage_.cend(),[view](const auto& e){return e.first==view;});
        const auto refreshes=std::count_if(pendingRefresh_.cbegin(),pendingRefresh_.cend(),[view](const auto& e){return e==view;});
        if(found!=1||refreshes!=1||requestedHandle_!=windowHandle())return false;
        return true;
    }

    bool verifyFrozenOverview(){
        const auto originalGroup=uiState().group;const auto before=totalViews();
        auto waitText=[](TerminalView *view,QStringView marker){
            QElapsedTimer elapsed;elapsed.start();
            while(elapsed.elapsed()<1800){QCoreApplication::processEvents();view->repaint();if(view->visibleText().contains(marker))return true;QThread::msleep(5);}
            return false;
        };
        newTab(1,true);QPointer<TerminalView> inactive=activeView();
        if(!inactive||!inactive->sendInput(QByteArray(R"(printf '\033[2J\033[H\033[?25l%s%s\033[3;1H\033_Ga=T,t=d,f=32,s=1,v=1,i=73,c=2,r=2,C=1,q=2;/wAA/w==\033\\' FROZEN_ OLD)")+ "\n") ||
           !waitText(inactive,u"FROZEN_OLD"))return false;
        {QElapsedTimer imageWait;imageWait.start();while(!inactive->visualHasImages()&&imageWait.elapsed()<1200){
            QCoreApplication::processEvents();inactive->repaint();QThread::msleep(5);
        }if(!inactive->visualHasImages())return false;}
        newTab(1,true);QPointer<TerminalView> active=activeView();
        if(!active||!active->sendInput("printf '\\033[2J\\033[H\\033[?25l%s%s' ACTIVE_ OLD\n")||!waitText(active,u"ACTIVE_OLD"))return false;
        toggleOverview();const auto find=[&](TerminalView*view){for(int i=0;i<overview_->entries().size();++i)if(overview_->entries()[i].view==view)return i;return -1;};
        const int frozenIndex=find(inactive),liveIndex=find(active);
        if(frozenIndex<0||liveIndex<0||!overview_->verifyZeroPadding())return false;
        const auto first=overview_->grab().toImage();
        if(first.isNull()||!overview_->isFrozen(frozenIndex)||overview_->isFrozen(liveIndex)||
            !overview_->snapshotText(frozenIndex,u"FROZEN_OLD")||!overview_->frozenHasImage(frozenIndex))return false;
        const auto frozenRect=overview_->cardRect(frozenIndex),activeRect=overview_->cardRect(liveIndex);
        const auto frozenPixels=first.copy(frozenRect),activePixels=first.copy(activeRect);
        const size_t retained=overview_->frozenBytes();
        if(!retained||retained>8*1024*1024)return false;
        if(!inactive->sendInput(QByteArray(R"(printf '\033[2J\033[H%s%s\033[3;1H\033_Ga=T,t=d,f=32,s=1,v=1,i=73,c=2,r=2,C=1,q=2;AP8A/w==\033\\' FROZEN_ NEW)")+ "\n")||
            !active->sendInput("printf '\\033[2J\\033[H%s%s' ACTIVE_ NEW\n"))return false;
        bool liveChanged=false;QElapsedTimer wait;wait.start();
        while(wait.elapsed()<1800){QCoreApplication::processEvents();const auto next=overview_->grab().toImage();
            if(next.copy(frozenRect)!=frozenPixels)return false;
            if(next.copy(activeRect)!=activePixels){liveChanged=true;break;}
            QThread::msleep(5);
        }
        if(!liveChanged||overview_->frozenBytes()!=retained||!overview_->snapshotText(frozenIndex,u"FROZEN_OLD")||
            overview_->snapshotText(frozenIndex,u"FROZEN_NEW"))return false;
        // The whole window is now unexposed. Its overview must not pin
        // inactive visual copies even though Ctrl+Space remains selected.
        setVisualSuspended(true);
        if(overview_->frozenBytes()!=0||overview_->frozenCells()!=0||overview_->isFrozen(frozenIndex))return false;
        if(!inactive->sendInput("printf '\\033[2J\\033[H%s%s' FROZEN_ HIDDEN\n"))return false;
        QCoreApplication::processEvents();overview_->grab();
        if(overview_->frozenBytes()!=0||overview_->frozenCells()!=0)return false;
        setVisualSuspended(false);
        if(surface_->currentWidget()!=overview_||overview_->grab().isNull()||
           !overview_->isFrozen(frozenIndex)||overview_->frozenBytes()==0)return false;
        // Selecting the inactive preview drops all frozen data and shows
        // the current PTY state, including output produced while hidden.
        choosePreview(frozenIndex);
        if(surface_->currentWidget()!=tabs_||overview_->frozenCells()!=0||activeView()!=inactive||
            !waitText(inactive,u"FROZEN_HIDDEN"))return false;
        if(!waitCloseRisk(inactive,MYTERM_CLOSE_SAFE)||!waitCloseRisk(active,MYTERM_CLOSE_SAFE))return false;
        closePane(inactive);if(active&&!active->retired())closePane(active);
        dispatchUi(MYTERM_UI_SELECT_GROUP,originalGroup);
        fprintf(stderr,"Overview compact groups live/frozen PTY, Kitty placeholder, cache release PASS (retained=%zu bytes)\n",retained);
        return totalViews()==before;
    }

    bool verifyHiddenVisualResume(){
        auto*view=activeView();if(!view||!view->ready()||!view->visualCells())return false;
        setVisualSuspended(true);
        if(!view->visualSuspended()||view->visualCells()!=0||view->fontIdentity()!=nullptr||!pendingDamage_.isEmpty()||!pendingRefresh_.isEmpty())return false;
        if(!view->sendInput("printf '\\033[2J\\033[H%s%s' HIDDEN_ MARKER\n"))return false;
        QElapsedTimer wait;wait.start();
        while(wait.elapsed()<160){QCoreApplication::processEvents();QThread::msleep(5);}
        if(view->visualCells()!=0||!pendingDamage_.isEmpty()||!pendingRefresh_.isEmpty())return false;
        setVisualSuspended(false);
        wait.restart();
        while(wait.elapsed()<1800&&!view->visibleText().contains(u"HIDDEN_MARKER")){QCoreApplication::processEvents();view->repaint();QThread::msleep(5);}
        if(view->visualSuspended()||!view->fontIdentity()||!view->visibleText().contains(u"HIDDEN_MARKER"))return false;
        // Also exercise actual QWidget hide/show (not just the admission
        // model). Native Wayland xdg-suspended is qualified separately.
        hide();QCoreApplication::processEvents();
        if(!view->visualSuspended()||view->visualCells()!=0||!view->sendInput("printf '\\033[2J\\033[H%s%s' REMAP_ MARKER\n"))return false;
        wait.restart();while(wait.elapsed()<120){QCoreApplication::processEvents();QThread::msleep(5);}
        if(view->visualCells()!=0)return false;
        show();wait.restart();
        while(wait.elapsed()<1800&&!view->visibleText().contains(u"REMAP_MARKER")){QCoreApplication::processEvents();view->repaint();QThread::msleep(5);}
        const bool ok=!view->visualSuspended()&&view->fontIdentity()!=nullptr&&view->visibleText().contains(u"REMAP_MARKER");
        if(ok)fprintf(stderr,"Unexposed visual release, actual hide/show, hidden PTY continuation, resume current snapshot PASS\n");
        return ok;
    }

    // Test-only: real live application palette/style notifications must
    // repaint native chrome without recoloring terminal content or changing
    // the active pane/selection. No theme polling or private Qt API.
    bool verifyOverviewScrollStyle(){
        // Real QScrollBar input and rendered pixels for both orientations;
        // no terminal PTY/model allocation or simulated slider math.
        for(auto orientation:{Qt::Vertical,Qt::Horizontal}){
            QScrollBar bar(orientation);auto *style=new OverviewScrollStyle;style->setParent(&bar);bar.setStyle(style);
            const bool vertical=orientation==Qt::Vertical;bar.resize(vertical?QSize(6,180):QSize(180,6));bar.setRange(-10,990);bar.setPageStep(100);bar.setValue(-10);bar.show();QCoreApplication::processEvents();
            const auto option=[&]{QStyleOptionSlider o;o.initFrom(&bar);o.rect=bar.rect();o.orientation=orientation;o.minimum=bar.minimum();o.maximum=bar.maximum();o.pageStep=bar.pageStep();o.sliderValue=bar.value();o.sliderPosition=bar.sliderPosition();o.upsideDown=bar.invertedAppearance();o.subControls=QStyle::SC_All;return o;};
            const auto part=[&](QStyle::SubControl sub){auto o=option();return style->subControlRect(QStyle::CC_ScrollBar,&o,sub,&bar);};
            if(style->pixelMetric(QStyle::PM_ScrollBarExtent,nullptr,&bar)!=6||part(QStyle::SC_ScrollBarGroove)!=bar.rect()||
               !part(QStyle::SC_ScrollBarAddLine).isEmpty()||!part(QStyle::SC_ScrollBarSubLine).isEmpty())return false;
            // Extreme dimensions still produce bounded geometry, and a
            // range-free bar has one full-size thumb (painted track only).
            {
                auto tiny=option();tiny.rect=vertical?QRect(0,0,1,5):QRect(0,0,5,1);
                const auto shortThumb=style->subControlRect(QStyle::CC_ScrollBar,&tiny,QStyle::SC_ScrollBarSlider,&bar);
                if(shortThumb!=tiny.rect)return false;
                tiny.rect=QRect();
                if(!style->subControlRect(QStyle::CC_ScrollBar,&tiny,QStyle::SC_ScrollBarSlider,&bar).isEmpty())return false;
                auto empty=option();empty.maximum=empty.minimum;empty.sliderPosition=empty.minimum;
                if(style->subControlRect(QStyle::CC_ScrollBar,&empty,QStyle::SC_ScrollBarSlider,&bar)!=bar.rect())return false;
            }
            const auto begin=part(QStyle::SC_ScrollBarSlider).center(); const auto end=bar.rect().center();
            auto send=[&](QEvent::Type type,QPoint pos,Qt::MouseButton button,Qt::MouseButtons buttons){
                QMouseEvent e(type,QPointF(pos),QPointF(bar.mapToGlobal(pos)),button,buttons,Qt::NoModifier);QApplication::sendEvent(&bar,&e);
            };
            send(QEvent::MouseButtonPress,begin,Qt::LeftButton,Qt::LeftButton);
            if(!bar.isSliderDown())return false;
            send(QEvent::MouseMove,end,Qt::NoButton,Qt::LeftButton);
            send(QEvent::MouseButtonRelease,end,Qt::LeftButton,Qt::NoButton);
            if(bar.isSliderDown()||bar.value()<=bar.minimum())return false;
            bar.setInvertedAppearance(true);bar.setValue(bar.minimum());
            const auto thumb=part(QStyle::SC_ScrollBarSlider);
            if((vertical?thumb.bottom():thumb.right())!=(vertical?bar.rect().bottom():bar.rect().right()))return false;
            bar.setLayoutDirection(Qt::RightToLeft);
            for(bool dark:{false,true}){
                auto o=option();o.state=QStyle::State_Enabled;o.palette.setColor(QPalette::Window,dark?QColor(25,26,27):QColor(245,246,247));o.palette.setColor(QPalette::Text,dark?QColor(245,246,247):QColor(25,26,27));o.palette.setColor(QPalette::Mid,QColor(120,130,140));
                const qreal dpr=bar.devicePixelRatioF();QImage image(bar.size()*dpr,QImage::Format_ARGB32_Premultiplied);image.setDevicePixelRatio(dpr);image.fill(Qt::transparent);
                {QPainter p(&image);style->drawComplexControl(QStyle::CC_ScrollBar,&o,&p,&bar);}
                const auto center=thumb.center();const QPoint c(qBound(0,int((center.x()+.5)*dpr),image.width()-1),qBound(0,int((center.y()+.5)*dpr),image.height()-1));
                const auto a=vertical?image.pixelColor(0,c.y()):image.pixelColor(c.x(),0),b=vertical?image.pixelColor(image.width()-1,c.y()):image.pixelColor(c.x(),image.height()-1);
                if(a==b||a==o.palette.color(QPalette::Window)||b==o.palette.color(QPalette::Window))return false;
            }
        }
        fprintf(stderr,"Overview scrollbar 6px native drag, inverted layout and live-palette glossy pixels PASS\n");return true;
    }
    bool verifyLiveTheme(){
        if(!verifyConfiguredIconTheme()||!verifyOverviewScrollStyle())return false;
        auto *view=activeView();if(!view||!view->ready())return false;
        const auto saved=QApplication::palette();
        const QString initialStyle=QApplication::style()->objectName();
        const QSize terminalSize=view->size();
        auto paletteFor=[&](QColor window,QColor button,QColor highlight){
            auto p=saved;p.setColor(QPalette::Window,window);p.setColor(QPalette::Button,button);
            p.setColor(QPalette::Highlight,highlight);p.setColor(QPalette::WindowText,QColor(240,241,242));
            p.setColor(QPalette::ButtonText,QColor(250,251,252));p.setColor(QPalette::HighlightedText,QColor(17,18,19));
            p.setColor(QPalette::Inactive,QPalette::Window,window.darker(108));
            return p;
        };
        auto sample=[](const QImage &image,QPoint p){
            const auto scale=image.devicePixelRatio();
            return image.pixelColor(qBound(0,qRound(p.x()*scale),image.width()-1),
                                    qBound(0,qRound(p.y()*scale),image.height()-1));
        };
        const auto first=paletteFor(QColor(17,87,111),QColor(50,100,150),QColor(190,55,84));
        const auto second=paletteFor(QColor(190,200,210),QColor(65,115,85),QColor(65,45,190));
        auto settleChrome=[&]{
            for(unsigned i=0;i<4;++i){QCoreApplication::processEvents();if(!chromeRefreshPending_)break;}
        };
        const bool ok=[&]{
            toggleOverview();if(surface_->currentWidget()!=overview_)return false;
            QEvent leave(QEvent::Leave);QApplication::sendEvent(overview_,&leave);
            const auto selected=overview_->selected();
            if(selected<0||selected>=overview_->entries().size())return false;
            overview_->ensureVisible(selected);
            const auto card=overview_->cardRect(selected);
            if(card.isEmpty()||!overview_->rect().contains(card.topLeft()))return false;
            auto check=[&](const QPalette &p){
                QApplication::setPalette(p);settleChrome();
                const auto tooltip=QToolTip::palette();
                for(auto group:{QPalette::Active,QPalette::Inactive,QPalette::Disabled})
                    if(tooltip.color(group,QPalette::ToolTipBase)!=chromeSurface(p,group)||
                       tooltip.color(group,QPalette::ToolTipText)!=p.color(group,QPalette::WindowText))return false;
                overview_->repaint();const auto image=overview_->grab().toImage();
                if(image.isNull()||chromeRefreshPending_)return false;
                const auto title=overview_->groupTitleRect(overview_->entries()[selected].group);
                const bool titleVisible=overview_->rect().contains(title.bottomRight())&&title.top()>=overview_->addRect().bottom()+1;
                const auto raised=chromeSurface(p,overview_->isActiveWindow()?QPalette::Active:QPalette::Inactive);
                return sample(image,QPoint(1,1))==raised
                    &&(!titleVisible||sample(image,title.bottomRight())==raised)
                    && sample(image,overview_->addRect().topLeft()+QPoint(2,2))==raised
                    && sample(image,overview_->cardRect(selected).topLeft())==p.color(QPalette::Highlight)
                    && overview_->cardRect(selected)==card&&activeView()==view;
            };
            if(!check(first)||!check(second)||QApplication::style()->objectName()!=initialStyle)return false;
            // Switch a real Qt style when two installed styles are available.
            // The test restores the original style before exiting.
            const auto styles=QStyleFactory::keys();
            const auto original=std::find_if(styles.begin(),styles.end(),[&](const QString& x){return x.compare(initialStyle,Qt::CaseInsensitive)==0;});
            const auto alternative=std::find_if(styles.begin(),styles.end(),[&](const QString& x){return x.compare(initialStyle,Qt::CaseInsensitive)!=0;});
            if(original!=styles.end()&&alternative!=styles.end()){
                if(QApplication::setStyle(*alternative)==nullptr)return false;
                settleChrome();
                const bool switched=!chromeRefreshPending_&&!newTabAction_->icon().pixmap(16,16).isNull()
                    &&overview_->selected()==selected&&activeView()==view;
                if(QApplication::setStyle(*original)==nullptr)return false;
                settleChrome();if(!switched)return false;
            }
            // Actual Qt geometry with a large system UI font. Restoring the
            // original size/font is mandatory even when an assertion fails.
            const QFont originalFont=QApplication::font();
            const QSize originalSize=size();
            QFont large=originalFont;large.setPixelSize(36);
            QApplication::setFont(large);settleChrome();
            bool scaled=true;
            for(const QSize target:{QSize(240,100),QSize(160,36),originalSize}){
                resize(target);settleChrome();overview_->ensureVisible(selected);
                if(size()!=target||overview_->grab().isNull()||!overview_->verifyAdaptiveChrome()){
                    scaled=false;break;
                }
            }
            resize(originalSize);settleChrome();hideOverview();settleChrome();
            const bool menuRows=scaled&&verifyMenuRowsFit();
            QApplication::setFont(originalFont);resize(originalSize);settleChrome();
            if(!scaled||!menuRows)return false;
            fprintf(stderr,"MyTerm adaptive overview 36px font, short viewport, visible selection and native menu rows PASS\n");
            view->repaint();
            const auto image=view->grab().toImage();
            return activeView()==view&&view->size()==terminalSize&&!image.isNull()
                &&image.pixelColor(image.width()-1,image.height()-1)==Qt::black
                &&verifyLiveMenuSurface(first,second);
        }();
        if(surface_->currentWidget()==overview_)hideOverview();
        QApplication::setPalette(saved);settleChrome();
        if(ok)fprintf(stderr,"MyTerm live palette/style chrome and pure black terminal PASS (style=%s)\n",qPrintable(initialStyle));
        return ok;
    }

    bool verifyMenuRowsFit(){
        auto *view=activeView();if(!view)return false;
        bool checked=false,ok=false;
        QTimer timer;timer.setSingleShot(true);
        connect(&timer,&QTimer::timeout,&timer,[&]{
            auto *menu=findChild<QMenu*>(QStringLiteral("terminalContextMenu"));
            if(!menu)return;
            checked=true;ok=true;QRegion occupied;
            const QFontMetrics metrics(menu->font(),menu);
            const int icon=menu->style()->pixelMetric(QStyle::PM_SmallIconSize,nullptr,menu);
            for(auto *action:menu->actions())if(!action->isSeparator()){
                const auto row=menu->actionGeometry(action);
                ok=ok&&!action->icon().pixmap(16,16).isNull()
                    &&row.height()>=metrics.height()&&row.width()>=metrics.horizontalAdvance(action->text().section('\t',0,0))+icon&&!occupied.intersects(row);
                occupied+=row;
            }
            menu->close();
        });timer.start(0);
        QContextMenuEvent event(QContextMenuEvent::Keyboard,QPoint(4,4),view->mapToGlobal(QPoint(4,4)));
        QApplication::sendEvent(view,&event);
        return checked&&ok;
    }

    bool verifyLiveMenuSurface(const QPalette &first,const QPalette &second){
        auto *view=activeView();if(!view)return false;
        bool checked=false,ok=false;
        QTimer timer;timer.setSingleShot(true);
        connect(&timer,&QTimer::timeout,&timer,[&]{
            auto *menu=findChild<QMenu*>(QStringLiteral("terminalContextMenu"));
            if(!menu)return;
            checked=true;
            auto measure=[&](const QPalette &p)->std::optional<QColor>{
                QApplication::setPalette(p);
                // The popup and real owning Window each coalesce platform
                // palette/style changes. A single nested processEvents call
                // can run a palette event which posts the actual refresh for
                // the following event cycle. Settle only that bounded work;
                // a stale application, owner or popup still fails the gate.
                bool converged=false;
                auto *popup=static_cast<ChromeMenu*>(menu);
                auto group=QPalette::Active;
                QColor expected;
                for(int cycle=1;cycle<=6;++cycle){
                    QCoreApplication::processEvents();
                    if(!menu->isVisible()||menu->actions().isEmpty())return {};
                    group=menu->isActiveWindow()?QPalette::Active:QPalette::Inactive;
                    expected=chromeSurface(p,group);
                    const auto appRole=QApplication::palette().color(group,QPalette::Window);
                    const auto ownerRole=palette().color(group,QPalette::Window);
                    const auto menuRole=menu->palette().color(group,QPalette::Window);
                    fprintf(stderr,"Context menu transition cycle=%d app=%s owner=%s popup=%s expected=%s pending=%d/%d\n",
                        cycle,qPrintable(appRole.name()),qPrintable(ownerRole.name()),qPrintable(menuRole.name()),qPrintable(expected.name()),int(chromeRefreshPending_),int(popup->chromeRefreshPending()));
                    if(appRole==p.color(group,QPalette::Window)&&ownerRole==appRole&&menuRole==expected&&
                        !chromeRefreshPending_&&!popup->chromeRefreshPending()){converged=true;break;}
                }
                if(!converged){fprintf(stderr,"Context menu palette failed bounded event convergence\n");return {};}
                menu->setActiveAction(nullptr);menu->repaint();
                const auto image=menu->grab().toImage();
                const auto action=menu->actionGeometry(menu->actions().front());
                if(image.isNull()||action.width()<20||action.height()<QFontMetrics(menu->font()).height())return {};
                // Count the exact role color over the actual row interior.
                // Text/icons remain unconstrained, but the solid theme
                // background must occupy a strict majority. A stale palette
                // or transparent row cannot pass by a lucky single sample.
                auto majority=[&](const QImage &img,const QColor &color){
                    const auto dpr=img.devicePixelRatio();
                    const QRect interior=action.adjusted(1,1,-1,-1);
                    const QRect pixels(QPoint(qCeil(interior.left()*dpr),qCeil(interior.top()*dpr)),
                        QPoint(qFloor((interior.right()+1)*dpr)-1,qFloor((interior.bottom()+1)*dpr)-1));
                    const QRect area=pixels.intersected(img.rect());
                    int64_t count=0,total=0;
                    for(int y=area.top();y<=area.bottom();++y)for(int x=area.left();x<=area.right();++x){
                        ++total;if(img.pixelColor(x,y)==color)++count;
                    }
                    if(total==0||count*2<=total){
                        const auto actual=area.isEmpty()?QColor():img.pixelColor(area.bottomRight());
                        fprintf(stderr,"Context menu row color mismatch: expected %s, observed edge %s, %lld/%lld matching pixels\n",
                            qPrintable(color.name()),qPrintable(actual.name()),static_cast<long long>(count),static_cast<long long>(total));
                        return false;
                    }
                    return true;
                };
                if(!majority(image,expected))return {};
                const auto current=contextMenuPalette();
                // Verify the real menu's current role values independently
                // from its raster output: neither alone proves refresh.
                if(menu->palette().color(group,QPalette::Window)!=current.color(group,QPalette::Window))return {};
                menu->setActiveAction(menu->actions().front());menu->repaint();
                const auto highlighted=menu->grab().toImage();
                if(highlighted.isNull())return {};
                const auto selected=current.color(group,QPalette::Highlight);
                const auto dpr=highlighted.devicePixelRatio();
                const auto edge=highlighted.pixelColor(qBound(0,qRound((action.left()+1)*dpr),highlighted.width()-1),qBound(0,qRound((action.top()+1)*dpr),highlighted.height()-1));
                if(edge!=selected||!majority(highlighted,selected))return {};
                return expected;
            };
            const auto a=measure(first),b=measure(second);
            ok=a&&b&&(std::abs(a->red()-b->red())+std::abs(a->green()-b->green())+std::abs(a->blue()-b->blue())>100);
            menu->close();
        });timer.start(0);
        QContextMenuEvent event(QContextMenuEvent::Keyboard,QPoint(4,4),view->mapToGlobal(QPoint(4,4)));
        QApplication::sendEvent(view,&event);
        return checked&&ok;
    }

    bool verifyConfiguredIconTheme(){
        // The normal --theme-test is read-only. The package fixture opts in
        // with an exact, freshly created private configuration directory.
        const auto configDir=QStandardPaths::writableLocation(QStandardPaths::GenericConfigLocation);
        const auto privateDir=qEnvironmentVariable("MYTERM_PRIVATE_ICON_CONFIG");
        if(privateDir.isEmpty())return true;
        if(privateDir!=configDir||privateDir!=qEnvironmentVariable("XDG_CONFIG_HOME")||!iconTheme_)return false;
        const auto config=QDir(configDir).filePath("kdeglobals");
        if(QFileInfo::exists(config))return false;
        const auto native=QIcon::themeName();const auto palette=QApplication::palette();
        const auto root=QDir(QStandardPaths::writableLocation(QStandardPaths::GenericDataLocation)).filePath("icons");
        const QString a="myterm-private-icon-a",b="myterm-private-icon-b";
        auto make=[&](const QString &name,const QColor &color){
            const auto base=QDir(root).filePath(name);
            if(!QDir().mkpath(base+"/16x16/actions"))return false;
            QFile index(base+"/index.theme");
            if(!index.open(QIODevice::WriteOnly)||index.write("[Icon Theme]\nName="+name.toUtf8()+"\nDirectories=16x16/actions\n[16x16/actions]\nSize=16\nType=Fixed\nContext=Actions\n")<0)return false;
            index.close();QPixmap glyph(16,16);glyph.fill(color);
            return glyph.save(base+"/16x16/actions/tab-new.png","PNG");
        };
        if(!make(a,Qt::red)||!make(b,Qt::green))return false;
        auto write=[&](const QString &name){
            QSaveFile output(config);
            const auto data="[Icons]\nTheme="+name.toUtf8()+"\n";
            return output.open(QIODevice::WriteOnly)&&output.write(data)==data.size()&&output.commit();
        };
        auto await=[&](const QString &theme,const QColor &expected){
            QElapsedTimer clock;clock.start();
            while(clock.elapsed()<1800){
                QCoreApplication::processEvents();
                if(QIcon::themeName()==theme&&!chromeRefreshPending_){
                    if(!expected.isValid())return true;
                    const auto pm=newTabAction_->icon().pixmap(16,16).toImage();
                    if(!pm.isNull()&&pm.pixelColor(pm.width()/2,pm.height()/2)==expected)return true;
                }
                QThread::msleep(5);
            }
            return false;
        };
        const bool ok=write(a)&&await(a,Qt::red)&&write(b)&&await(b,Qt::green)&&
            write("../invalid-theme")&&await(native,{})&&QIcon::themeSearchPaths().contains(root)&&
            write(a)&&await(a,Qt::red)&&QFile::remove(config)&&await(native,{})&&
            QIcon::themeSearchPaths().contains(root)&&QApplication::palette()==palette;
        // Opt in with generic MyWM environment in this already private
        // fixture; test the same watched system palette transitions.
        if(ok&&SystemPalette::needsKdeFallback()){
            auto scheme=[](bool dark){
        const QByteArray window=dark?"29,32,35":"228,231,233",view=dark?"18,20,22":"246,248,250",button=dark?"37,41,44":"216,220,223",ink=dark?"243,241,239":"26,29,31";
        return QByteArray("[Icons]\nTheme=breeze-dark\n[Colors:Window]\nBackgroundNormal=")+window+"\nForegroundNormal="+ink+
            "\n[Colors:View]\nBackgroundNormal="+view+"\nForegroundNormal="+ink+
            "\n[Colors:Button]\nBackgroundNormal="+button+"\nForegroundNormal="+ink+
            "\n[Colors:Selection]\nBackgroundNormal=42,110,168\nForegroundNormal=251,252,253\n";
    };
            auto setScheme=[&](bool dark){QSaveFile output(config);const auto bytes=scheme(dark);return output.open(QIODevice::WriteOnly)&&output.write(bytes)==bytes.size()&&output.commit();};
            auto awaitPalette=[&](bool dark){
                QElapsedTimer elapsed;elapsed.start();
                const auto expected=dark?QColor(29,32,35):QColor(228,231,233),base=dark?QColor(18,20,22):QColor(246,248,250),ink=dark?QColor(243,241,239):QColor(26,29,31);
                const QString icon=dark?"breeze-dark":"breeze";
                const bool available=QFileInfo("/usr/share/icons/"+icon+"/index.theme").isFile();
                while(elapsed.elapsed()<1800){
                    QCoreApplication::processEvents();
                    const auto p=qApp->palette();
                    if(!chromeRefreshPending_&&p.color(QPalette::Window)==expected&&p.color(QPalette::Base)==base&&p.color(QPalette::WindowText)==ink&&(!available||QIcon::themeName()==icon))return true;
                    QThread::msleep(5);
                }
                return false;
            };
            if(!setScheme(true)||!awaitPalette(true)||!setScheme(false)||!awaitPalette(false)||!QFile::remove(config)||!await(native,{})||qApp->palette()!=palette)return false;
            fprintf(stderr,"SYSTEM_PALETTE PASS MyTerm generic MyWM dark/light and native restoration\n");
        }
        if(ok)fprintf(stderr,"MyTerm live configured icon theme, atomic replace and invalid/delete fallback PASS\n");
        return ok;
    }

    bool verifyMenuIcons(){
        auto *view=activeView();if(!view)return false;
        bool checked=false,ok=false;
        QTimer timer;timer.setSingleShot(true);
        connect(&timer,&QTimer::timeout,&timer,[&]{
            auto *menu=findChild<QMenu*>(QStringLiteral("terminalContextMenu"));
            if(!menu)return;
            checked=true;ok=true;int n=0;
            const auto expectedPalette=contextMenuPalette();
            for(auto group:{QPalette::Active,QPalette::Inactive,QPalette::Disabled})
                for(auto role:{QPalette::Window,QPalette::Base,QPalette::Button})
                    ok&=menu->palette().color(group,role)==expectedPalette.color(group,role);
            const auto expected=qEnvironmentVariable("MYTERM_EXPECT_ICON_THEME");
            const std::array<QString,7> names{"edit-copy","edit-paste","tab-new","view-split-left-right","view-split-top-bottom","view-grid","window-close"};
            for(auto *a:menu->actions())if(!a->isSeparator()){
                ok&=!a->icon().isNull()&&a->isIconVisibleInMenu();
                if(!expected.isEmpty()&&n<int(names.size())){
                    const auto native=QIcon::fromTheme(names[size_t(n)]);
                    const auto size=menu->style()->pixelMetric(QStyle::PM_SmallIconSize,nullptr,menu);
                    const auto dpr=menu->devicePixelRatioF();
                    ok&=!native.isNull()&&a->icon().pixmap(QSize(size,size),dpr).toImage()==native.pixmap(QSize(size,size),dpr).toImage();
                }
                ++n;
            }
            ok&=n==7;if(!expected.isEmpty())ok&=QIcon::themeName()==expected;menu->close();
        });timer.start(0);
        QContextMenuEvent event(QContextMenuEvent::Keyboard,QPoint(4,4),view->mapToGlobal(QPoint(4,4)));
        QApplication::sendEvent(view,&event);
        QCoreApplication::processEvents();
        if(checked&&ok)fprintf(stderr,"Native context menu action icons PASS\n");
        return checked&&ok;
    }

    bool verifyOverviewActions(){
        const int original=tabs_->currentIndex(),before=tabs_->count();
        auto *originalView=activeView(); const unsigned total=totalViews();
        auto click=[&](QPoint pt,Qt::MouseButton button){
            QMouseEvent e(QEvent::MouseButtonPress,pt,overview_->mapToGlobal(pt),button,button,Qt::NoModifier);
            QApplication::sendEvent(overview_,&e);
        };
        auto find=[&](TerminalView *v){for(int i=0;i<overview_->entries().size();++i)if(overview_->entries()[i].view==v)return i;return -1;};
        toggleOverview();
        if(surface_->currentWidget()!=overview_||!overview_->verifyZeroPadding())return false;
        // Hovering a card must not make its separate close hit target hot.
        // The existing damage check confirms this does not require preview renders.
        const auto originalIndex=find(originalView);
        if(originalIndex<0)return false;
        overview_->ensureVisible(originalIndex);
        const auto close=overview_->closeRect(originalIndex);
        if(!close.isEmpty()){
            auto move=[&](QPoint p){QMouseEvent e(QEvent::MouseMove,p,overview_->mapToGlobal(p),Qt::NoButton,Qt::NoButton,Qt::NoModifier);QApplication::sendEvent(overview_,&e);};
            auto sample=[&](){const auto image=overview_->grab().toImage();const qreal dpr=image.devicePixelRatio();return image.pixelColor(qRound((close.left()+1)*dpr),qRound((close.top()+1)*dpr));};
            move(overview_->cardRect(originalIndex).center());
            const auto idle=sample();
            move(close.center());
            const auto hot=sample();
            if(idle==hot)return false;
        }
        click(overview_->addRect().center(),Qt::LeftButton);
        if(surface_->currentWidget()!=tabs_||tabs_->count()!=before+1||totalViews()!=total+1)return false;
        auto *added=activeView();
        split(Qt::Vertical);
        if(totalViews()!=total+2)return false;
        // A headless Wayland kiosk may have no keyboard seat, so
        // QApplication::focusWidget() need not track the newly created pane.
        auto views=currentViews();auto *splitView=views.value(0)==added?views.value(1):views.value(0);
        if(!splitView||splitView==added)return false;
        dispatchUi(MYTERM_UI_SELECT_GROUP,myterm_ui_group_id(model_.get(),uint32_t(original)),0); originalView->setFocus();
        toggleOverview();
        int i=find(splitView);if(i<0)return false;
        if(!waitCloseRisk(splitView,MYTERM_CLOSE_SAFE)||!waitCloseRisk(added,MYTERM_CLOSE_SAFE))return false;
        overview_->ensureVisible(i);click(overview_->cardRect(i).center(),Qt::MiddleButton);
        if(surface_->currentWidget()!=overview_||totalViews()!=total+1||find(splitView)>=0||find(originalView)<0||find(added)<0||!overview_->verifyZeroPadding())return false;
        i=find(added);overview_->ensureVisible(i);click(overview_->closeRect(i).center(),Qt::LeftButton);
        if(surface_->currentWidget()!=overview_||tabs_->count()!=before||totalViews()!=total||find(added)>=0||!overview_->verifyZeroPadding())return false;
        hideOverview();
        return overview_->releasedGeometry()&&surface_->currentWidget()==tabs_&&tabs_->currentIndex()==original&&activeView()==originalView;
    }

    static bool finishTestShell(TerminalView *view,bool history=false) {
        if(!view)return false;
        QByteArray command;
        if(history)command="n=0; while [ \"$n\" -lt 100 ]; do printf 'exit history %s\\n' \"$n\"; n=$((n+1)); done; printf '\\033[?1003h\\033[?1006h'; ";
        command+="printf '%s%s\\n' MYTERM_EXIT_ MARKER; exit 17\n";
        if(!view->sendInput(command))return false;
        QElapsedTimer elapsed;elapsed.start();
        while(!view->exited() && elapsed.elapsed()<2000) {
            QApplication::processEvents();view->repaint();QThread::msleep(5);
        }
        return view->exited() && view->exitCode()==17 && view->visibleText().contains("MYTERM_EXIT_MARKER");
    }

    bool verifyLastExitedSession() {
        if(tabs_->count()!=1 || currentViews().size()!=1)return true;
        auto *view=currentViews().front();
        if(!finishTestShell(view) || !isVisible())return false;
        QKeyEvent enter(QEvent::KeyPress,Qt::Key_Return,Qt::NoModifier);
        QApplication::sendEvent(view,&enter);
        return !isVisible() && tabs_->count()==0;
    }

    static bool verifyNotificationReceiptBounds(){
        NotificationRoutes routes;
        for(uint i=1;i<=300;++i)routes.remember(i,i+1000);
        if(routes.size()!=NotificationRoutes::limit||routes.take(1))return false;
        routes.token(300,QString(4097,'x'));routes.token(299,"trusted-token");
        auto newest=routes.take(300),tokened=routes.take(299);
        if(!newest||newest->pane!=1300||!newest->token.isEmpty()||
           !tokened||tokened->token!="trusted-token"||routes.take(299))return false;
        routes.forget(1298);if(routes.take(298))return false;
        routes.close(297);if(routes.take(297))return false;
        routes.reset();return routes.size()==0&&!routes.take(296);
    }
    bool verifyNotificationActions(TestNotificationSink &sink){
        newTab(1,true);auto *origin=activeView();if(!origin)return false;
        const auto originId=origin->paneId();
        newTab(1,true);auto *other=activeView();if(!other||other==origin)return false;
        const auto wait=[&](auto condition){
            QElapsedTimer timer;timer.start();
            while(timer.elapsed()<1800){
                QCoreApplication::processEvents();
                if(condition())return true;
                QThread::msleep(5);
            }
            return false;
        };
        const auto sendAction=[](uint id,const QDBusConnection &bus=QDBusConnection::sessionBus()){
            auto msg=QDBusMessage::createSignal("/org/freedesktop/Notifications",
                "org.freedesktop.Notifications","ActionInvoked");
            msg.setArguments({QVariant::fromValue(id),QString("default")});
            return bus.send(msg);
        };
        const int before=sink.received;
        // Hidden origin must still deliver text and clicking while overview is
        // visible must select precisely the same pane, not a newly launched tab.
        if(!origin->sendInput("printf '\\033]777;notify;hidden origin;task done\\007'\n")
           ||!wait([&]{return sink.received==before+1;}))return false;
        // The reply and its asynchronous watcher are delivered before click.
        QCoreApplication::processEvents();
        toggleOverview();
        const QString spoofName="myterm-private-untrusted-sender";
        auto spoof=QDBusConnection::connectToBus(QDBusConnection::SessionBus,spoofName);
        const bool spoofSent=spoof.isConnected()&&sendAction(uint(before+1),spoof);
        QElapsedTimer spoofWait;spoofWait.start();while(spoofWait.elapsed()<120){
            QCoreApplication::processEvents();QThread::msleep(5);
        }
        QDBusConnection::disconnectFromBus(spoofName);
        if(!spoofSent||activeView()!=other||!uiState().overview)return false;
        if(!sendAction(uint(before+1))||
           !wait([&]{return activeView()==origin&&!uiState().overview;}))return false;
        if(uiState().pane!=originId)return false;
        // A still-visible notification from a closed pane cannot select a
        // replacement, even if the widget has not processed DeferredDelete.
        if(!origin->sendInput("printf '\\033]777;notify;old origin;close me\\007'\n")
           ||!wait([&]{return sink.received==before+2;}))return false;
        QCoreApplication::processEvents();
        if(!waitCloseRisk(origin,MYTERM_CLOSE_SAFE))return false;
        closePane(origin);
        if(activeView()!=other)return false;
        newTab(1,true);auto *replacement=activeView();
        if(!replacement||replacement==other||replacement->paneId()==originId)return false;
        if(!sendAction(uint(before+2)))return false;
        QElapsedTimer settle;settle.start();while(settle.elapsed()<120){
            QCoreApplication::processEvents();QThread::msleep(5);
        }
        return activeView()==replacement&&sink.correct;
    }
    bool verifyFontTransitionReuse(){
        auto *first=activeView();if(!first||!first->fontIdentity()||visualSuspended_)return false;
        const int before=tabs_->count(),original=tabs_->currentIndex(),points=first->previewFontSize();
        std::weak_ptr<const FontSet> originalFont=first->fontLease();
        newTab(1,true);auto *second=activeView();
        if(!second||second==first||tabs_->count()!=before+1||first->fontIdentity()!=nullptr||
           !second->fontIdentity()||originalFont.lock().get()!=second->fontIdentity())return false;
        // Weak oracle does not pin the resource: only production handoff can
        // preserve this exact object through the hide/show sequence.
        for(int i=0;i<8;++i){
            switchGroup(-1);
            if(activeView()!=first||second->fontIdentity()!=nullptr||!first->fontIdentity()||
               originalFont.lock().get()!=first->fontIdentity())return false;
            switchGroup(1);
            if(activeView()!=second||first->fontIdentity()!=nullptr||!second->fontIdentity()||
               originalFont.lock().get()!=second->fontIdentity())return false;
        }
        const int changed=points==30?29:points+1;
        dispatchUi(MYTERM_UI_FONT_PANE,second->paneId(),changed-points);
        if(!second->fontIdentity()||second->fontIdentity()->normal.pointSize()!=changed||!originalFont.expired())return false;
        std::weak_ptr<const FontSet> changedFont=second->fontLease();
        switchGroup(-1);
        if(activeView()!=first||!first->fontIdentity()||first->fontIdentity()->normal.pointSize()!=points||
           !changedFont.expired()||second->fontIdentity()!=nullptr)return false;
        // Different device metrics must not alias a live cached font. Use a
        // synthetic paint device so the self-test never changes desktop scale.
        {
            QImage scaled(1,1,QImage::Format_RGB32);
            scaled.setDotsPerMeterX(qRound(first->logicalDpiX()*2/0.0254));
            scaled.setDotsPerMeterY(qRound(first->logicalDpiY()*2/0.0254));
            scaled.setDevicePixelRatio(first->devicePixelRatioF()*2);
            auto font=sharedFonts(points,&scaled);
            if(!font||font.get()==first->fontIdentity())return false;
        }
        pruneFontSets();
        switchGroup(1);if(activeView()!=second||!waitCloseRisk(second,MYTERM_CLOSE_SAFE))return false;
        closeTab(tabs_->currentIndex());
        if(activeView()!=first||!first->fontIdentity()||tabs_->count()!=before||tabs_->currentIndex()!=original)return false;
        std::weak_ptr<const FontSet> lastFont=first->fontLease();
        setVisualSuspended(true);
        if(first->fontIdentity()!=nullptr||!lastFont.expired())return false;
        setVisualSuspended(false);
        if(!first->fontIdentity()||first->fontIdentity()->normal.pointSize()!=points)return false;
        fprintf(stderr,"MyTerm same-font tab handoff identity, different point/DPI keys, suspended eviction PASS\n");
        return true;
    }
    bool verifyActiveTitle(){
        const auto before=tabs_->count();newTab(1,true);auto *first=activeView();if(!first)return false;
        const auto wait=[&](auto condition){QElapsedTimer t;t.start();while(t.elapsed()<1500){QCoreApplication::processEvents();if(condition())return true;QThread::msleep(5);}return false;};
        if(!first->sendInput("printf '\\033]2;MyTerm title one\\007'\n")||!wait([&]{return windowTitle()=="MyTerm title one";}))return false;
        newTab(1,true);auto *second=activeView();if(!second||second==first)return false;
        if(!second->sendInput("printf '\\033]2;MyTerm title two\\007'\n")||!wait([&]{return windowTitle()=="MyTerm title two";}))return false;
        if(!first->sendInput("printf '\\033]2;MyTerm title hidden\\007'\n")||!wait([&]{return first->terminalTitle()=="MyTerm title hidden";})||windowTitle()!="MyTerm title two")return false;
        if(!waitCloseRisk(second,MYTERM_CLOSE_SAFE))return false;
        closeTab(tabs_->currentIndex());if(activeView()!=first||windowTitle()!="MyTerm title hidden")return false;
        if(!first->sendInput("printf '\\033c'\n")||!wait([&]{return windowTitle()=="MyTerm";}))return false;
        if(!waitCloseRisk(first,MYTERM_CLOSE_SAFE))return false;
        closeTab(tabs_->currentIndex());return tabs_->count()==before;
    }
    bool verifyAppMouse() {
        const int before=tabs_->count(),original=tabs_->currentIndex();
        newTab(1,true);
        if(tabs_->count()!=before+1)return false;
        auto *view=currentViews().value(0);
        const bool ok=view && view->verifyAppMouseRouting();
        if(!waitCloseRisk(view,MYTERM_CLOSE_SAFE))return false;
        closeTab(tabs_->currentIndex());
        return ok && tabs_->count()==before && tabs_->currentIndex()==original;
    }

    bool verifyNonblockingRetire() {
        const int before=tabs_->count();
        const auto original=activeView();
        if(!original||!original->ready())return false;
        newTab(2,true);
        auto views=currentViews();if(views.size()!=2||tabs_->count()!=before+1)return false;
        std::vector<QPointer<TerminalView>> retired;
        for(auto *view:views){
            if(!view||!view->ready()||!view->sendInput("trap '' HUP; printf '\\033]2;retire-%u\\007' \"$$\"; while :; do sleep 1; done\n"))return false;
            retired.emplace_back(view);
        }
        const auto spin=[](auto predicate,int timeout){
            QElapsedTimer timer;timer.start();
            while(!predicate()&&timer.elapsed()<timeout){QCoreApplication::processEvents();QThread::msleep(2);}
            return predicate();
        };
        std::vector<pid_t> pids;
        if(!spin([&]{
            pids.clear();
            for(const auto &view:retired){
                if(!view||!view->terminalTitle().startsWith("retire-"))return false;
                bool ok=false;const int pid=view->terminalTitle().mid(7).toInt(&ok);
                if(!ok||pid<=1||::kill(pid,0)!=0)return false;
                pids.push_back(pid);
            }
            return pids.size()==2;
        },3000))return false;
        // Both shells have ignored HUP and entered a live loop; a synchronous
        // destructor would wait the 150ms grace twice. Force deferred deletion
        // here, exactly as the Qt event loop would on returning from close.
        QElapsedTimer close;bool confirmed=false;
        QTimer response;response.setSingleShot(true);
        connect(&response,&QTimer::timeout,&response,[&]{
            if(auto *box=findChild<QMessageBox*>(QStringLiteral("mytermRunningClose"))){
                if(auto *button=box->findChild<QPushButton*>(QStringLiteral("mytermConfirmClose"))){
                    confirmed=true;close.start();button->click();
                }else box->reject();
            }
        });response.start(0);
        closeTab(tabs_->currentIndex());
        if(!confirmed)return false;
        QCoreApplication::sendPostedEvents(nullptr,QEvent::DeferredDelete);
        const auto elapsed=close.elapsed();
        if(tabs_->count()!=before||activeView()!=original||retired[0]||retired[1])return false;
        bool tick=false;QTimer tickTimer;tickTimer.setSingleShot(true);
        QObject::connect(&tickTimer,&QTimer::timeout,&tickTimer,[&tick]{tick=true;});
        tickTimer.start(0);
        if(!spin([&]{return tick;},500))return false;
        // Normal interactive close should not reach even one full HUP grace.
        // The real asynchronous reap below is independently asserted, so a
        // fast exit alone must not satisfy the test.
        if(elapsed>=150){fprintf(stderr,"MyTerm retire blocked GUI for %lldms\n",static_cast<long long>(elapsed));return false;}
        if(!spin([&]{
            for(pid_t pid:pids)if(::kill(pid,0)!=-1||errno!=ESRCH)return false;
            return true;
        },2000))return false;
        fprintf(stderr,"MyTerm real two-pane retirement PASS (GUI close %lldms, both shells reaped)\n",static_cast<long long>(elapsed));
        return true;
    }

    bool verifyCloseConfirmation(){
        if(qEnvironmentVariable("MYTERM_PRIVATE_CLOSE_TEST")!="1"||
           qEnvironmentVariable("HOME")!="/fixture/home"||QFileInfo::exists("/home/a"))return false;
        const int before=tabs_->count();
        const unsigned total=totalViews();
        auto respond=[](Window &owner,bool expected,bool accept,auto action){
            bool shown=false,correct=false;
            QTimer timer;timer.setSingleShot(true);
            QObject::connect(&timer,&QTimer::timeout,&timer,[&]{
                auto *box=owner.findChild<QMessageBox*>(QStringLiteral("mytermRunningClose"));
                if(!box){
                    if(auto *other=qobject_cast<QMessageBox*>(QApplication::activeModalWidget()))other->reject();
                    return;
                }
                shown=true;
                auto *cancel=box->button(QMessageBox::Cancel);
                auto *yes=box->findChild<QPushButton*>(QStringLiteral("mytermConfirmClose"));
                correct=cancel&&yes&&box->defaultButton()==cancel&&box->escapeButton()==cancel;
                if(correct){if(accept)yes->click();else cancel->click();}
                else box->reject();
            });
            timer.start(0);action();
            return shown==expected&&(!shown||correct);
        };
        auto busy=[&](TerminalView *view,const QByteArray &command){
            return waitCloseRisk(view,MYTERM_CLOSE_SAFE)&&view->sendInput(command)&&waitCloseRisk(view,MYTERM_CLOSE_RUNNING);
        };
        auto idleClose=[&]{
            newTab(1,true);auto *view=activeView();
            return waitCloseRisk(view,MYTERM_CLOSE_SAFE)&&respond(*this,false,false,[&]{closeTab(tabs_->currentIndex());})&&tabs_->count()==before;
        };
        if(!idleClose())return false;

        newTab(1,true);QPointer<TerminalView> view=activeView();
        if(!view||!busy(view,"sleep 30\n"))return false;
        const auto id=view->paneId();
        if(!respond(*this,true,false,[&]{closeAction_->trigger();})||!view||view->retired()||activeView()!=view||view->closeRisk()!=MYTERM_CLOSE_RUNNING)return false;
        if(!view->sendInput(QByteArray(1,char(3)))||!waitCloseRisk(view,MYTERM_CLOSE_SAFE)||!busy(view,"sleep 30 &\n"))return false;
        // Middle click and X both address the captured overview pane, not
        // whatever currently has keyboard focus. Cancel preserves the job.
        toggleOverview();
        auto index=[&]{for(int i=0;i<overview_->entries().size();++i)if(overview_->entries()[i].view==view)return i;return -1;};
        auto click=[&](QPoint point,Qt::MouseButton button){
            QMouseEvent e(QEvent::MouseButtonPress,point,overview_->mapToGlobal(point),button,button,Qt::NoModifier);
            QApplication::sendEvent(overview_,&e);
        };
        int i=index();if(i<0)return false;overview_->ensureVisible(i);
        if(!respond(*this,true,false,[&]{click(overview_->cardRect(i).center(),Qt::MiddleButton);})||index()<0||!uiState().overview||view->retired())return false;
        i=index();overview_->ensureVisible(i);
        if(!respond(*this,true,false,[&]{click(overview_->closeRect(i).center(),Qt::LeftButton);})||index()<0||!uiState().overview||view->closeRisk()!=MYTERM_CLOSE_RUNNING)return false;
        hideOverview();
        if(!view->sendInput("kill $!; wait $! 2>/dev/null\n")||!waitCloseRisk(view,MYTERM_CLOSE_SAFE))return false;
        if(!respond(*this,false,false,[&]{closeAction_->trigger();})||livePane(id)||totalViews()!=total)return false;

        // One group confirmation protects all panes, with actual Cancel
        // leaving both foreground jobs untouched and Accept retiring them.
        newTab(2,true);auto group=currentViews();
        if(group.size()!=2)return false;
        for(auto *pane:group)if(!busy(pane,"sleep 30\n"))return false;
        QAction *tabClose=nullptr;
        for(auto *action:actions())if(action->shortcut()==QKeySequence("Ctrl+Shift+Q"))tabClose=action;
        if(!tabClose||!respond(*this,true,false,[&]{tabClose->trigger();})||currentViews()!=group)return false;
        for(auto *pane:group)if(pane->retired()||pane->closeRisk()!=MYTERM_CLOSE_RUNNING)return false;
        if(!respond(*this,true,true,[&]{tabClose->trigger();})||tabs_->count()!=before||totalViews()!=total)return false;
        fprintf(stderr,"MYTERM_CLOSE_CONFIRM_PANE_OVERVIEW_TAB_PASS\n");

        // A real separate window's closeEvent has the same aggregate
        // prompt, including the window-manager close route.
        Window separate(QByteArray("/"),QByteArray("/bin/sh"),32,2,false,QSize(640,400),uiState().font);
        separate.show();auto panes=separate.currentViews();
        if(panes.size()!=2)return false;
        for(auto *pane:panes)if(!busy(pane,"sleep 30\n"))return false;
        bool closed=false;
        if(!respond(separate,true,false,[&]{closed=separate.close();})||closed||!separate.isVisible()||separate.totalViews()!=2)return false;
        for(auto *pane:panes)if(pane->retired()||pane->closeRisk()!=MYTERM_CLOSE_RUNNING)return false;
        if(!respond(separate,true,true,[&]{closed=separate.close();})||!closed||separate.isVisible())return false;
        fprintf(stderr,"MYTERM_CLOSE_CONFIRM_WINDOW_AGGREGATE_PASS\n");
        return true;
    }

    bool verifyExitedSession() {
        const auto before=tabs_->count();
        const int original=tabs_->currentIndex();
        const auto sendKey=[](TerminalView *view,int key,Qt::KeyboardModifiers mods=Qt::NoModifier,bool repeat=false) {
            QKeyEvent event(QEvent::KeyPress,key,mods,QString(),repeat);
            QApplication::sendEvent(view,&event);
        };
        newTab(1,true);
        if(tabs_->count()!=before+1)return false;
        auto *tab=currentViews().value(0);
        if(!finishTestShell(tab,true)||!tab->verifyExitedHistory())return false;
        sendKey(tab,Qt::Key_A);
        sendKey(tab,Qt::Key_Return,Qt::ShiftModifier);
        sendKey(tab,Qt::Key_Return,Qt::NoModifier,true);
        if(tabs_->count()!=before+1 || !tab->exited())return false;
        sendKey(tab,Qt::Key_Return);
        if(tabs_->count()!=before || tabs_->currentIndex()!=original)return false;
        // An exited split closes itself, not a neighboring shell or group.
        newTab(2,true);
        auto views=currentViews();
        if(views.size()!=2 || !finishTestShell(views[1]))return false;
        sendKey(views[1],Qt::Key_Escape);
        if(tabs_->count()!=before+1 || currentViews().size()!=1 || currentViews()[0]!=views[0] || views[0]->exited())return false;
        if(!waitCloseRisk(views[0],MYTERM_CLOSE_SAFE))return false;
        closeTab(tabs_->currentIndex());
        if(tabs_->count()!=before||tabs_->currentIndex()!=original)return false;
        // Real interactive shell EOF: the first Ctrl+D belongs to the live
        // PTY. Even if the child exits immediately, that event may not close
        // the pane. Only a subsequent non-repeated press is a local close.
        newTab(1,true);
        if(tabs_->count()!=before+1)return false;
        auto *eof=currentViews().value(0);
        if(!eof||!eof->sendInput("printf '%s%s\\n' MYTERM_EOF_ READY\n"))return false;
        QElapsedTimer wait;wait.start();
        while(!eof->visibleText().contains("MYTERM_EOF_READY")&&wait.elapsed()<2000){
            QApplication::processEvents();eof->repaint();QThread::msleep(5);
        }
        if(eof->exited()||!eof->visibleText().contains("MYTERM_EOF_READY"))return false;
        sendKey(eof,Qt::Key_D,Qt::ControlModifier);
        if(tabs_->count()!=before+1)return false;
        wait.restart();
        while(!eof->exited()&&wait.elapsed()<2000){QApplication::processEvents();eof->repaint();QThread::msleep(5);}
        if(!eof->exited()||tabs_->count()!=before+1)return false;
        sendKey(eof,Qt::Key_D,Qt::ControlModifier,true);
        if(tabs_->count()!=before+1)return false;
        QKeyEvent eofRelease(QEvent::KeyRelease,Qt::Key_D,Qt::ControlModifier);
        QApplication::sendEvent(eof,&eofRelease);
        sendKey(eof,Qt::Key_D,Qt::ControlModifier);
        return tabs_->count()==before && tabs_->currentIndex()==original;
    }

    bool verifyZoom() {
        auto views=currentViews();
        if(views.isEmpty())return false;
        if(zoomRoot_)restoreAllPanes();
        auto *focused=activeView();if(!focused)return false;
        const auto countVisible=[&]{qsizetype n=0;for(auto*v:views)n+=v->isVisible();return n;};
        const FontSet *shared=focused->fontIdentity();
        if(!shared||countVisible()!=views.size())return false;
        for(auto*v:views)if(v->fontIdentity()!=shared)return false;
        focused->setFocus();
        QKeyEvent open(QEvent::KeyPress,Qt::Key_Space,Qt::ControlModifier);
        QApplication::sendEvent(focused,&open);
        if(surface_->currentWidget()!=overview_||overview_->entries().size()!=totalViews()||countVisible()!=0)return false;
        for(auto*v:views)if(v->fontIdentity()!=nullptr)return false;
        auto pixels=overview_->grab().toImage();
        if(pixels.isNull()||overview_->renderedTiles()!=overview_->visibleTiles()||!overview_->verifyPartialPaint())return false;
        QKeyEvent close(QEvent::KeyPress,Qt::Key_Space,Qt::ControlModifier);
        QApplication::sendEvent(overview_,&close);
        if(surface_->currentWidget()!=tabs_||countVisible()!=views.size())return false;
        if(views.size()==1)return true;
        toggleZoom();
        if(countVisible()!=1)return false;
        toggleZoom();
        return countVisible()==views.size();
    }

    bool verifyPreviewContent() {
        toggleOverview();
        if(surface_->currentWidget()!=overview_)return false;
        const QImage image=overview_->grab().toImage().convertToFormat(QImage::Format_RGBA8888);
        bool raw=false,png=false;
        for(int y=0;y<image.height()&&!(raw&&png);++y){
            const uchar *row=image.constScanLine(y);
            for(int x=0;x<image.width();++x){const auto *p=row+x*4;
                raw|=p[0]==17&&p[1]==231&&p[2]==73&&p[3]==255;
                png|=p[0]==111&&p[1]==39&&p[2]==219&&p[3]==255;
            }
        }
        hideOverview();return raw&&png;
    }

protected:
    void closeEvent(QCloseEvent *event)override{
        // The reducer already retired every pane before its final window
        // close. Do not prompt a second time after an admitted pane/group.
        if(projecting_&&uiState().panes==0){QMainWindow::closeEvent(event);return;}
        if(projecting_||confirmingClose_){event->ignore();return;}
        const auto ids=allPaneIds();
        if(ids.size()!=uiState().panes||!confirmClose(ids,CloseScope::Window)||ids!=allPaneIds()){event->ignore();return;}
        QMainWindow::closeEvent(event);
    }
    void showEvent(QShowEvent *event) override {
        QMainWindow::showEvent(event);
        if(windowHandle()){
            windowHandle()->installEventFilter(this);
            if(windowHandle()->isExposed()){hasBeenExposed_=true;setVisualSuspended(false);}
            requestDamageFrame(windowHandle());
        }
    }
    void hideEvent(QHideEvent *event)override{
        setVisualSuspended(true);QMainWindow::hideEvent(event);
    }
    void changeEvent(QEvent *event)override{
        QMainWindow::changeEvent(event);
        const auto type=event->type();
        if(type==QEvent::PaletteChange||type==QEvent::ApplicationPaletteChange||type==QEvent::StyleChange||
           type==QEvent::ThemeChange||type==QEvent::FontChange||type==QEvent::ApplicationFontChange)
            deferChromeRefresh(type!=QEvent::PaletteChange&&type!=QEvent::ApplicationPaletteChange);
        // QWidget palette roles may differ when the surrounding window loses
        // focus, even when no palette-change notification is emitted. Repaint
        // the overview chrome without rebuilding fonts, icons or geometry.
        if(type==QEvent::ActivationChange){
            if(overview_)overview_->refreshChrome(false);
            updateClipboardLease(isActiveWindow());
        }
        if(type==QEvent::WindowStateChange){
            if(isMinimized())setVisualSuspended(true);
            else if(isVisible()&&windowHandle()&&windowHandle()->isExposed())setVisualSuspended(false);
        }
    }
    bool eventFilter(QObject *object,QEvent *event) override {
        if(object==windowHandle()&&event->type()==QEvent::ThemeChange)deferChromeRefresh(true);
        if(object==windowHandle()&&event->type()==QEvent::Expose){
            if(!windowHandle()->isExposed()){
                requestedHandle_.clear();
                if(hasBeenExposed_||isMinimized())setVisualSuspended(true);
            }else{
                hasBeenExposed_=true;
                if(!isMinimized()&&isVisible())setVisualSuspended(false);
                requestDamageFrame(windowHandle());
            }
        }
        if(object==windowHandle()&&event->type()==QEvent::UpdateRequest){
            requestedHandle_.clear();
            if(!visualSuspended_&&(!pendingRefresh_.isEmpty()||!pendingDamage_.isEmpty())){
                frameDispatching_=true;
                // On mapped Wayland surfaces receiving no frame receipt, PTY
                // callbacks only mark one pending snapshot per pane. A real
                // update request admits snapshot conversion and paint work.
                decltype(pendingRefresh_) refreshes;refreshes.swap(pendingRefresh_);
                for(auto &view:refreshes)if(view&&view->isVisible())view->refreshPending();
                decltype(pendingDamage_) damage;damage.swap(pendingDamage_);
                for(auto &entry:damage)if(entry.first&&entry.first->isVisible())entry.first->update(entry.second);
                if(!damage.isEmpty()){
                    QCoreApplication::sendPostedEvents(this,QEvent::UpdateRequest);
                    armTrim();
                }
                frameDispatching_=false;
                requestDamageFrame(windowHandle());
                return true;
            }
        }
        return QMainWindow::eventFilter(object,event);
    }
private:
    QIcon menuIcon(const QString &name,QStyle::StandardPixmap fallback) const {
        // A desktop style can delegate its standard icon to the same
        // incomplete theme. Keep native icons first, then try Qt resources.
        auto icon=QIcon::fromTheme(name,style()->standardIcon(fallback));
        if(!icon.isNull()&&!icon.pixmap(16,16).isNull())return icon;
        return QCommonStyle().standardIcon(fallback);
    }
    void refreshChromeIcons(){
        if(iconTheme_)iconTheme_->apply();
        const auto icon=[this](QAction *action,const QString &theme,QStyle::StandardPixmap fallback){
            if(!action)return;
            action->setIcon(menuIcon(theme,fallback));
            action->setIconVisibleInMenu(true);
        };
        icon(newTabAction_,"tab-new",QStyle::SP_FileIcon);
        icon(hSplitAction_,"view-split-left-right",QStyle::SP_TitleBarShadeButton);
        icon(vSplitAction_,"view-split-top-bottom",QStyle::SP_TitleBarUnshadeButton);
        icon(zoomAction_,"view-grid",QStyle::SP_TitleBarMaxButton);
        icon(closeAction_,"window-close",QStyle::SP_TitleBarCloseButton);
    }
    void deferChromeRefresh(bool geometry){
        chromeGeometryPending_|=geometry;
        if(chromeRefreshPending_)return;
        chromeRefreshPending_=true;
        QTimer::singleShot(0,this,[this]{
            chromeRefreshPending_=false;
            const bool geometry=std::exchange(chromeGeometryPending_,false);
            refreshTooltipPalette(QApplication::palette());
            refreshChromeIcons();
            if(overview_)overview_->refreshChrome(geometry);
        });
    }
    void setVisualSuspended(bool suspended){
        if(visualSuspended_==suspended)return;
        visualSuspended_=suspended;
        if(suspended){
            pendingRefresh_.clear();pendingDamage_.clear();requestedHandle_.clear();
            trimTimer_.stop();trimRetry_=false;
        }
        if(overview_)overview_->setVisualSuspended(suspended);
        for(auto widget:widgets_)if(auto*view=dynamic_cast<TerminalView*>(widget.data()))view->setVisualSuspended(suspended);
        // Only release Qt buffers which the compositor already released;
        // never zero out the active/busy scanout buffer.
        if(suspended&&wayland_)QTimer::singleShot(0,this,[this]{if(visualSuspended_)myterm_shm::trim(this);});
        updateClipboardLease();
    }
    void updateClipboardLease(bool refresh=false){
        if(!clipboardLeaseEnabled_||projecting_||!surface_)return;
        auto *view=activeView();
        // Overview, hidden/unexposed window, other widget/app focus, or an
        // exited root shell must never keep foreground clipboard authority.
        if(visualSuspended_||!isVisible()||!isActiveWindow()||
            surface_->currentWidget()!=tabs_||!view||!view->hasFocus()||!view->isVisible())
            view=nullptr;
        clipboardLease_.select(view,refresh);
    }
    void requestDamageFrame(QWindow* handle){
        if(visualSuspended_||frameDispatching_||!wayland_||!handle||!handle->isExposed()||
            (pendingDamage_.isEmpty()&&pendingRefresh_.isEmpty())||requestedHandle_==handle)return;
        requestedHandle_=handle;handle->requestUpdate();
    }
    void queueRefresh(TerminalView *view){
        if(visualSuspended_||!view||!view->isVisible())return;
        auto*handle=windowHandle();
        if(!wayland_||!handle||!handle->isExposed()){view->deferRefresh();return;}
        if(std::none_of(pendingRefresh_.cbegin(),pendingRefresh_.cend(),[view](const auto&e){return e==view;}))pendingRefresh_.append(QPointer<TerminalView>(view));
        requestDamageFrame(handle);
    }
    void queueDamage(QWidget *view,const QRegion &r) {
        if(visualSuspended_||!view->isVisible()||r.isEmpty())return;
        auto *handle=windowHandle();
        if(!handle || !handle->isExposed() || !wayland_) {view->update(r);return;}
        auto found=std::find_if(pendingDamage_.begin(),pendingDamage_.end(),[view](const auto &entry){return entry.first==view;});
        if(found==pendingDamage_.end())pendingDamage_.push_back({QPointer<QWidget>(view),r});
        else found->second+=r;
        requestDamageFrame(handle);
    }
    void armTrim() {
        if(!wayland_||visualSuspended_)return;
        trimRetry_=true;lastFrameActivity_.start();
        // Do not cancel/re-register a timer for every active frame. The
        // timeout checks the monotonic quiet deadline before reclaiming.
        if(!trimTimer_.isActive())trimTimer_.start(3000);
    }
    const bool wayland_=QGuiApplication::platformName().startsWith("wayland");
    const bool clipboardLeaseEnabled_=wayland_&&qEnvironmentVariable("XDG_CURRENT_DESKTOP").split(':').contains("mywm",Qt::CaseInsensitive);
    QPointer<QWindow> requestedHandle_;
    QElapsedTimer lastFrameActivity_;
    QTimer trimTimer_;
    bool trimRetry_=false,visualSuspended_=false,hasBeenExposed_=false,frameDispatching_=false;
    bool chromeRefreshPending_=false,chromeGeometryPending_=false;
    std::unique_ptr<NativeIconTheme> iconTheme_;
    QList<QPointer<TerminalView>> pendingRefresh_;
    QList<std::pair<QPointer<QWidget>,QRegion>> pendingDamage_;

    template<class F>
    QAction *shortcut(const QString &label, const QKeySequence &keys, F fun) {
        auto *action = new QAction(label, this);
        action->setShortcut(keys);
        action->setShortcutContext(Qt::WidgetWithChildrenShortcut);
        addAction(action);
        connect(action, &QAction::triggered, this, std::move(fun));
        return action;
    }

    MytermUiState uiState()const{MytermUiState state{};myterm_ui_state(model_.get(),&state);return state;}
    QWidget *nodeWidget(uint32_t id)const{return widgets_.value(id).data();}
    TerminalView *paneWidget(uint32_t id)const{return dynamic_cast<TerminalView *>(nodeWidget(id));}
    TerminalView *livePane(uint32_t id)const{
        auto *view=projecting_?nullptr:paneWidget(id);
        return view&&!view->retired()?view:nullptr;
    }
    QSplitter *splitWidget(uint32_t id)const{return qobject_cast<QSplitter*>(nodeWidget(id));}
    static Qt::Orientation orientation(uint32_t o){return o==2?Qt::Vertical:Qt::Horizontal;}

    QList<TerminalView *> currentViews() const {
        const auto count=myterm_ui_group_panes(model_.get(),0,nullptr,0);
        std::vector<uint32_t> ids(count);myterm_ui_group_panes(model_.get(),0,ids.data(),ids.size());
        QList<TerminalView *> result;result.reserve(qsizetype(count));
        for(size_t i=0;i<count;++i)if(auto *view=paneWidget(ids[i]))result.append(view);
        return result;
    }

    TerminalView *makeView(QWidget *parent,uint32_t id,const QByteArray &dir = {}) {
        auto *view=new TerminalView(dir.isEmpty()?cwd_:dir,shell_,history_,myterm_ui_pane_font(model_.get(),id),parent);
        view->setPaneId(id);
        view->setNoticeCallback([this,id](const QString &title,const QString &body){
            if(livePane(id))notices_.send(id,title,body);
        });
        view->setFocusCallback([this,id]{if(livePane(id)){dispatchUi(MYTERM_UI_FOCUS_CHANGED,id,0);updateActiveTitle();}});
        view->setClipboardRetiredCallback([this,id]{if(activeView()==paneWidget(id))updateClipboardLease();});
        view->setTitleCallback([this,id]{if(livePane(id)==activeView())updateActiveTitle();});
        view->setFontCallback([this,id](int delta){if(livePane(id))dispatchUi(MYTERM_UI_FONT_PANE,id,delta);});
        view->setZoomCallback([this,id] {if(livePane(id))toggleOverview();});
        view->setPreviewCallback([this,view]{if(overview_)overview_->outputChanged(view);});
        view->setRefreshCallback([this,view]{queueRefresh(view);});
        view->setVisualSuspended(visualSuspended_);
        view->setGroupCallback([this,id](int delta){if(livePane(id))switchGroup(delta);});
        view->setExitCallback([this,id]{if(livePane(id))dispatchUi(MYTERM_UI_CLOSE_PANE,id);});
        view->setDamageCallback([this,view](const QRegion &r){queueDamage(view,r);});
        view->setContextMenuPolicy(Qt::CustomContextMenu);
        connect(view,&QWidget::customContextMenuRequested,this,[this,id](const QPoint &pos){
            auto *view=livePane(id);if(!view)return;
            view->setFocus();
            ChromeMenu menu(this);menu.setObjectName(QStringLiteral("terminalContextMenu"));menu.setSeparatorsCollapsible(true);
            auto *copy=menu.addAction(menuIcon("edit-copy",QStyle::SP_FileIcon),QStringLiteral("Copy"),view,[view]{view->copy();});
            auto *paste=menu.addAction(menuIcon("edit-paste",QStyle::SP_DialogOpenButton),QStringLiteral("Paste"),view,[view]{view->paste();});
            copy->setIconVisibleInMenu(true);paste->setIconVisibleInMenu(true);
            menu.addSeparator();
            for(auto *action:{newTabAction_,hSplitAction_,vSplitAction_,zoomAction_,closeAction_})menu.addAction(action);
            const QPointer<TerminalView> alive(view);
            view->setOpenContextMenu(&menu);
            menu.exec(view->mapToGlobal(pos));
            if(alive)alive->setOpenContextMenu(nullptr);
        });
        return view;
    }
    void dispatchUi(uint32_t event,uint32_t id=0,int32_t arg=0){
        Q_ASSERT(!projecting_);if(projecting_)return;
        // The stack hides the old page before showing the new one. Keep only
        // the active font configuration alive during that synchronous handoff
        // so the same font/DPI can be reused instead of recalculating hundreds
        // of glyph metrics at every Ctrl+Tab. No hidden pane owns a FontSet.
        const auto beforeState=uiState();
        auto *before=paneWidget(beforeState.pane);
        auto previousFont=before?before->fontLease():std::shared_ptr<const FontSet>{};
        const MytermUiAction *actions=nullptr;
        const size_t count=myterm_ui_event(model_.get(),event,id,arg,&actions);
        if(clipboardLeaseEnabled_){
            const auto afterState=uiState();
            // The Rust reducer determines the next active pane. Revoke before
            // projecting any visibility/focus change, not after the new pane
            // can already accept input from the user.
            if(beforeState.pane!=afterState.pane||beforeState.overview!=afterState.overview)
                clipboardLease_.select(nullptr);
        }
        projecting_=true;
        for(size_t i=0;i<count;++i)project(actions[i]);
        myterm_ui_finish_event(model_.get());projecting_=false;
        updateClipboardLease();
        // If the newly visible configuration differs (or nothing is visible),
        // do not let a dead weak-cache key survive this handoff.
        if(previousFont&&previousFont.use_count()==1){previousFont.reset();pruneFontSets();}
    }
    void project(const MytermUiAction &a){
        // Widget topology is only the rendering projection of the validated
        // Rust reducer. Any missing node here is an internal invariant failure.
        switch(a.kind){
        case MYTERM_UI_ADD_GROUP:{
            auto *root=createTerminalSplitter(orientation(a.d),tabs_);
            widgets_.insert(a.b,root);groupRoots_.insert(a.a,root);tabs_->insertWidget(int(a.c),root);break;}
        case MYTERM_UI_ADD_SPLIT:{
            auto *parent=splitWidget(a.b);Q_ASSERT(parent);
            auto *split=createTerminalSplitter(orientation(a.d));
            widgets_.insert(a.a,split);parent->insertWidget(int(a.c),split);break;}
        case MYTERM_UI_ADD_PANE:{
            auto *parent=splitWidget(a.b);Q_ASSERT(parent);
            auto *source=paneWidget(a.d);auto *view=makeView(parent,a.a,source?source->currentDirectory():QByteArray());
            widgets_.insert(a.a,view);parent->insertWidget(int(a.c),view);break;}
        case MYTERM_UI_WRAP_PANE:{
            auto *parent=splitWidget(a.b);auto *original=paneWidget(a.c);Q_ASSERT(parent&&original);
            auto *nested=createTerminalSplitter(orientation(a.d));
            const auto index=parent->indexOf(original);Q_ASSERT(index>=0);
            QWidget *old=parent->replaceWidget(index,nested);
            if(old!=original)qFatal("MyTerm UI projection failed to wrap pane");
            nested->addWidget(original);widgets_.insert(a.a,nested);break;}
        case MYTERM_UI_ORIENT:{auto *split=splitWidget(a.a);Q_ASSERT(split);split->setOrientation(orientation(a.b));break;}
        case MYTERM_UI_EQUALIZE:{auto *split=splitWidget(a.a);Q_ASSERT(split);split->setSizes(QList<int>(split->count(),1));break;}
        case MYTERM_UI_REMOVE_PANE:{auto *view=paneWidget(a.a);Q_ASSERT(view);view->retire();notices_.forget(a.a);widgets_.remove(a.a);view->hide();view->setParent(this);view->deleteLater();break;}
        case MYTERM_UI_COLLAPSE:{
            auto *split=splitWidget(a.a);auto *grand=splitWidget(a.b);auto *child=nodeWidget(a.c);Q_ASSERT(split&&grand&&child);
            const int index=grand->indexOf(split);Q_ASSERT(index>=0);
            child->setParent(nullptr);auto *old=grand->replaceWidget(index,child);
            if(old!=split)qFatal("MyTerm UI projection failed to collapse splitter");
            widgets_.remove(a.a);delete old;child->show();break;}
        case MYTERM_UI_REMOVE_SPLIT:{auto *split=splitWidget(a.a);Q_ASSERT(split);widgets_.remove(a.a);delete split;break;}
        case MYTERM_UI_FORGET_NODE:if(auto *view=paneWidget(a.a)){view->retire();notices_.forget(a.a);}widgets_.remove(a.a);break;
        case MYTERM_UI_REMOVE_GROUP:{
            auto *page=groupRoots_.value(a.a).data();Q_ASSERT(page);groupRoots_.remove(a.a);
            tabs_->removeWidget(page);page->deleteLater();break;}
        case MYTERM_UI_SET_GROUP:{auto *page=groupRoots_.value(a.a).data();Q_ASSERT(page);tabs_->setCurrentWidget(page);updateActiveTitle();break;}
        case MYTERM_UI_FOCUS:{auto *view=paneWidget(a.a);Q_ASSERT(view);view->setFocus(Qt::ShortcutFocusReason);updateActiveTitle();break;}
        case MYTERM_UI_RESTORE_ZOOM:projectRestoreZoom();break;
        case MYTERM_UI_SET_ZOOM:projectZoom(nodeWidget(a.a),paneWidget(a.b));break;
        case MYTERM_UI_REFRESH_OVERVIEW:projectOverview(a.a);break;
        case MYTERM_UI_SHOW_OVERVIEW:surface_->setCurrentWidget(overview_);overview_->setFocus(Qt::ShortcutFocusReason);break;
        case MYTERM_UI_HIDE_OVERVIEW:surface_->setCurrentWidget(tabs_);overview_->release();break;
        case MYTERM_UI_SELECT_OVERVIEW:overview_->projectSelection(int(a.a));break;
        case MYTERM_UI_SET_FONT:{auto *view=paneWidget(a.a);Q_ASSERT(view);view->setFontPoints(int(a.b));break;}
        case MYTERM_UI_CLOSE_WINDOW:overview_->release();close();break;
        case MYTERM_UI_BEEP:QApplication::beep();break;
        default:qFatal("Unknown MyTerm UI action");
        }
    }
    void newTab(unsigned panes=1,bool inherit=false){dispatchUi(MYTERM_UI_NEW_GROUP,unsigned(inherit),int32_t(panes));}
    void switchGroup(int offset){dispatchUi(MYTERM_UI_SWITCH_GROUP,0,offset);}
    void cyclePane(int offset){dispatchUi(MYTERM_UI_CYCLE_PANE,0,offset);}
    void split(Qt::Orientation value){dispatchUi(MYTERM_UI_SPLIT,0,value==Qt::Vertical?2:1);}
    enum class CloseScope{Pane,Tab,Window};
    std::vector<uint32_t> groupPaneIds(uint32_t group)const{
        if(!group)return {};
        const auto count=myterm_ui_group_panes(model_.get(),group,nullptr,0);
        std::vector<uint32_t> ids(count);
        if(count)myterm_ui_group_panes(model_.get(),group,ids.data(),ids.size());
        return ids;
    }
    std::vector<uint32_t> allPaneIds()const{
        const auto state=uiState();std::vector<uint32_t> ids;ids.reserve(state.panes);
        for(uint32_t i=0;i<state.groups;++i){
            const auto group=groupPaneIds(myterm_ui_group_id(model_.get(),i));
            ids.insert(ids.end(),group.begin(),group.end());
        }
        return ids;
    }
    bool confirmClose(const std::vector<uint32_t> &ids,CloseScope scope){
        if(confirmingClose_)return false;
        uint32_t risk=MYTERM_CLOSE_SAFE;
        for(uint32_t id:ids){
            auto *view=paneWidget(id);
            if(!view)return false;
            const auto current=view->closeRisk();
            if(current==MYTERM_CLOSE_RUNNING){risk=current;break;}
            if(current!=MYTERM_CLOSE_SAFE)risk=MYTERM_CLOSE_UNKNOWN;
        }
        if(risk==MYTERM_CLOSE_SAFE)return true;
        QScopedValueRollback<bool> guard(confirmingClose_,true);
        const QString label=scope==CloseScope::Pane?tr("Close Pane"):
            scope==CloseScope::Tab?tr("Close Tab"):tr("Close Window");
        QMessageBox box(QMessageBox::Warning,label+QStringLiteral("?"),
            risk==MYTERM_CLOSE_RUNNING?
                tr("Commands are still running. Closing this terminal may interrupt them."):
                tr("MyTerm cannot determine whether commands are still running. Closing this terminal may interrupt them."),
            QMessageBox::NoButton,this);
        box.setObjectName(QStringLiteral("mytermRunningClose"));
        box.setTextFormat(Qt::PlainText);
        auto *cancel=box.addButton(QMessageBox::Cancel);
        auto *accept=box.addButton(label,QMessageBox::DestructiveRole);
        accept->setObjectName(QStringLiteral("mytermConfirmClose"));
        box.setDefaultButton(cancel);box.setEscapeButton(cancel);
        box.exec();
        return box.clickedButton()==accept;
    }
    void closeTab(int index){
        if(index<0||confirmingClose_)return;
        const auto id=myterm_ui_group_id(model_.get(),uint32_t(index));
        const auto ids=groupPaneIds(id);
        if(!ids.empty()&&confirmClose(ids,CloseScope::Tab)&&ids==groupPaneIds(id))
            dispatchUi(MYTERM_UI_CLOSE_GROUP,id);
    }
    void closePane(TerminalView *requested=nullptr){
        if(confirmingClose_)return;
        // Freeze the actual target before entering a modal loop. A
        // notification/focus change cannot redirect an accepted close.
        const auto state=uiState();
        const uint32_t id=requested?requested->paneId():(state.overview?state.overview_selected:state.pane);
        if(!livePane(id))return;
        if(confirmClose({id},CloseScope::Pane)&&livePane(id))dispatchUi(MYTERM_UI_CLOSE_PANE,id);
    }
    void changeAllFonts(int step){dispatchUi(MYTERM_UI_FONT_ALL,0,step);}
    unsigned totalViews()const{return uiState().panes;}
    void restoreAllPanes(){dispatchUi(MYTERM_UI_UNZOOM);}
    void toggleOverview(){dispatchUi(MYTERM_UI_TOGGLE_OVERVIEW);}
    void hideOverview(){dispatchUi(MYTERM_UI_CLOSE_OVERVIEW);}
    void choosePreview(int index){
        auto *view=overview_->entries().value(index).view.data();if(view)dispatchUi(MYTERM_UI_CHOOSE_PREVIEW,view->paneId());
    }
    void toggleZoom(){dispatchUi(MYTERM_UI_TOGGLE_ZOOM);}
    void projectOverview(uint32_t selected){
        const auto count=myterm_ui_overview_entries(model_.get(),nullptr,0);
        std::vector<MytermUiEntry> entries(count);myterm_ui_overview_entries(model_.get(),entries.data(),entries.size());
        QList<Overview::Entry> projection;projection.reserve(qsizetype(count));int index=0;
        const auto activeGroup=uiState().group_index;
        QString title;
        for(size_t i=0;i<count;++i){
            const auto &e=entries[i];auto *view=paneWidget(e.pane);Q_ASSERT(view);
            if(e.pane_index==0){
                title=QStringLiteral("Group %1").arg(e.group+1);
                const auto dir=QFileInfo(QString::fromUtf8(view->currentDirectory())).fileName();
                if(!dir.isEmpty())title+=QStringLiteral("  ·  ")+dir;
            }
            projection.append({view,int(e.group),int(e.pane_index),e.group==activeGroup,title});if(e.pane==selected)index=int(i);
        }
        overview_->setEntries(std::move(projection),index);
        if(surface_->currentWidget()==overview_)overview_->setFocus(Qt::ShortcutFocusReason);
    }
    void saveSplitters(QWidget *widget){
        if(auto *splitter=qobject_cast<QSplitter*>(widget)){
            zoomStates_.push_back({splitter,splitter->saveState()});
            for(int i=0;i<splitter->count();++i)saveSplitters(splitter->widget(i));
        }
    }
    static void revealChildren(QWidget *widget){
        if(auto *splitter=qobject_cast<QSplitter*>(widget))
            for(int i=0;i<splitter->count();++i){auto *child=splitter->widget(i);child->show();revealChildren(child);}
    }
    void projectRestoreZoom(){
        if(!zoomRoot_)return;
        QWidget *root=zoomRoot_;zoomRoot_=nullptr;zoomPane_=nullptr;
        revealChildren(root);
        for(auto &state:zoomStates_)if(state.first)state.first->restoreState(state.second);
        zoomStates_.clear();
    }
    void projectZoom(QWidget *root,TerminalView *focus){
        Q_ASSERT(root&&focus);zoomRoot_=root;zoomPane_=focus;saveSplitters(root);
        QWidget *branch=focus;
        while(auto *parent=qobject_cast<QSplitter*>(branch->parentWidget())){
            for(int i=0;i<parent->count();++i)if(parent->widget(i)!=branch)parent->widget(i)->hide();
            if(parent==root)break;
            branch=parent;
        }
    }

    NotificationRouter notices_{this};
    ClipboardPaneLease clipboardLease_{this};
    QMetaObject::Connection clipboardFocusConnection_;
    QPointer<QWidget> zoomRoot_;
    QPointer<TerminalView> zoomPane_;
    QList<std::pair<QPointer<QSplitter>, QByteArray>> zoomStates_;
    QStackedWidget *tabs_ = nullptr;
    QStackedWidget *surface_=nullptr;
    Overview *overview_=nullptr;
    std::unique_ptr<MytermUiModel,UiDeleter> model_;
    QHash<uint32_t,QPointer<QWidget>> widgets_,groupRoots_;
    bool projecting_=false,confirmingClose_=false;
    QAction *newTabAction_ = nullptr, *closeAction_ = nullptr,
            *hSplitAction_ = nullptr, *vSplitAction_ = nullptr, *zoomAction_ = nullptr;
    QByteArray cwd_, shell_;
    unsigned history_;

};

} // namespace

int main(int argc, char **argv) {
#if defined(__GLIBC__)
    // The GUI and bounded PTY workers do not need one 64 MiB glibc arena
    // reservation per helper thread. Keep an explicit user override intact.
    if(!qEnvironmentVariableIsSet("MALLOC_ARENA_MAX")&&!qEnvironmentVariableIsSet("GLIBC_TUNABLES"))mallopt(M_ARENA_MAX,2);
#endif
    if (QByteArray(argv[0]).split('/').last()=="myterm-test") {
        if(argc==1) return myterm_protocol_test(0);
        if(argc==2 && QByteArray(argv[1])=="--visual") return myterm_protocol_test(1);
        fprintf(argc==2 && QByteArray(argv[1])=="--help"?stdout:stderr,"Usage: myterm-test [--visual]\nRun automatic protocol assertions, or print a live terminal gallery.\n");
        return argc==2 && QByteArray(argv[1])=="--help"?0:2;
    }
    if (argc == 2 && QByteArray(argv[1]) == "--protocol-test") return myterm_protocol_test(0);
    if (argc == 2 && QByteArray(argv[1]) == "--emit-test") return myterm_protocol_test(1);
    // Leave the application style/palette to the platform theme and the
    // user's configured overrides, so Qt can apply live changes. Terminal
    // glyph/background colors are explicit Ghostty RGB values.
    // Optional Fusion escape hatch only for isolated test environments.
    const bool minimalTheme=qEnvironmentVariable("MYTERM_DESKTOP_THEME")=="0";
    const bool hadTheme=qEnvironmentVariableIsSet("QT_QPA_PLATFORMTHEME"),hadStyle=qEnvironmentVariableIsSet("QT_STYLE_OVERRIDE");
    const QByteArray originalTheme=qgetenv("QT_QPA_PLATFORMTHEME"),originalStyle=qgetenv("QT_STYLE_OVERRIDE");
    if(minimalTheme){qputenv("QT_QPA_PLATFORMTHEME","generic");qputenv("QT_STYLE_OVERRIDE","Fusion");}
    QApplication app(argc, argv);
    if(minimalTheme){
        app.setStyle("Fusion");
        if(hadTheme)qputenv("QT_QPA_PLATFORMTHEME",originalTheme);else qunsetenv("QT_QPA_PLATFORMTHEME");
        if(hadStyle)qputenv("QT_STYLE_OVERRIDE",originalStyle);else qunsetenv("QT_STYLE_OVERRIDE");
    }
    if(!minimalTheme)SystemPalette::apply();
    refreshTooltipPalette(app.palette());
    QCoreApplication::setApplicationName(QStringLiteral("myterm"));
#ifdef MYTERM_BUILD_VERSION
    QCoreApplication::setApplicationVersion(QStringLiteral(MYTERM_BUILD_VERSION));
#else
    QCoreApplication::setApplicationVersion(QStringLiteral("0.1.0"));
#endif
    QCommandLineParser parser;
    parser.setApplicationDescription(QStringLiteral("Lean native terminal emulator"));
    parser.addHelpOption();
    parser.addVersionOption();
    QCommandLineOption cwd(QStringList{QStringLiteral("d"), QStringLiteral("cwd")},
                           QStringLiteral("Initial shell directory"), QStringLiteral("directory"));
    QCommandLineOption shell(QStringLiteral("shell"), QStringLiteral("Shell executable"), QStringLiteral("path"));
    QCommandLineOption history(QStringLiteral("history"), QStringLiteral("Maximum scrollback lines"), QStringLiteral("lines"), QStringLiteral("2000"));
    QCommandLineOption selfTest(QStringLiteral("self-test"), QStringLiteral("Run isolated graphical/PTY smoke test and exit"));
    QCommandLineOption panes(QStringLiteral("panes"), QStringLiteral("Initial pane count"), QStringLiteral("count"), QStringLiteral("1"));
    QCommandLineOption focused(QStringLiteral("focused"), QStringLiteral("Start with the focused pane expanded"));
    QCommandLineOption allPanes(QStringLiteral("all-panes"), QStringLiteral("Show all panes initially (default)"));
    QCommandLineOption size(QStringLiteral("size"), QStringLiteral("Initial logical window size WIDTHxHEIGHT"), QStringLiteral("size"), QStringLiteral("900x600"));
    QCommandLineOption fontSize(QStringLiteral("font-size"), QStringLiteral("Terminal point size (7..30)"), QStringLiteral("points"), QStringLiteral("12"));
    QCommandLineOption selectionTest("selection-bench","Compare full-window versus damaged-row selection raster work in a fixture");
    QCommandLineOption damageTest("damage-test","Verify partial paint parity and count raster traversal in a fixture");
    QCommandLineOption themeTest("theme-test","Verify real live platform palette and style changes using a private application fixture");
    QCommandLineOption notificationTest("self-test-notifications","Verify actual D-Bus delivery on an expressly private test bus");
    QCommandLineOption retireTest("retire-test","Verify nonblocking pane-group retirement and PTY reaping (private fixture)");
    QCommandLineOption closeTest("close-confirmation-test","Verify native close confirmations on owned synthetic PTYs (private fixture)");
    QCommandLineOption protocolTest("protocol-test","Run deterministic VT and image protocol assertions without a display");
    QCommandLineOption emitTest("emit-test","Display a color/Unicode/Kitty PNG gallery in the current terminal");
    parser.addOptions({cwd, shell, history, selfTest, panes, focused, allPanes, size, fontSize, protocolTest, emitTest, notificationTest, selectionTest, damageTest, themeTest, retireTest, closeTest});
    parser.process(app);
    bool ok = false;
    uint lines = parser.value(history).toUInt(&ok);
    if (!ok || lines > 10000) {
        qCritical("Invalid scrollback budget (0..10000 lines)");
        return 2;
    }
    bool panesOk = false, fontOk = false, widthOk = false, heightOk = false;
    uint paneCount = parser.value(panes).toUInt(&panesOk);
    uint points = parser.value(fontSize).toUInt(&fontOk);
    const auto dimensions = parser.value(size).split(QLatin1Char('x'));
    int width = dimensions.size() == 2 ? dimensions[0].toInt(&widthOk) : 0;
    int height = dimensions.size() == 2 ? dimensions[1].toInt(&heightOk) : 0;
    if (!panesOk || paneCount < 1 || paneCount > INT32_MAX || !fontOk || points < 7 || points > 30
            || !widthOk || !heightOk || width < 160 || height < 100 || width > 8192 || height > 8192
            || (parser.isSet(focused) && parser.isSet(allPanes))) {
        qCritical("Invalid pane count, font size, window size or focus mode");
        return 2;
    }
    const bool notificationTesting=parser.isSet(notificationTest);
    if(notificationTesting && qEnvironmentVariable("MYTERM_PRIVATE_TEST_BUS")!="1") return 2;
    const bool selectionTesting=parser.isSet(selectionTest);
    const bool damageTesting=parser.isSet(damageTest);
    const bool themeTesting=parser.isSet(themeTest);
    const bool retireTesting=parser.isSet(retireTest);
    const bool closeTesting=parser.isSet(closeTest);
    if(closeTesting&&(qEnvironmentVariable("MYTERM_PRIVATE_CLOSE_TEST")!="1"||qEnvironmentVariable("HOME")!="/fixture/home"||QFileInfo::exists("/home/a")))return 2;
    const bool testing = parser.isSet(selfTest) || notificationTesting || selectionTesting || damageTesting || themeTesting || retireTesting || closeTesting;
    // Declared before Window so Qt destroys all widgets/sessions first (also
    // on early return). Only process exit, not a pane close or event, waits
    // for the existing PTY workers to finish their bounded shutdown grace.
    struct WaitWorkersOnExit{~WaitWorkersOnExit(){myterm_wait_workers(1000);}} waitWorkers;
    Window window(parser.value(cwd).toUtf8(),
                  testing ? QByteArray("/bin/sh") : parser.value(shell).toUtf8(), lines,
                  paneCount, parser.isSet(focused), QSize(width, height), points);
    if(!window.activeView()){qCritical("Cannot allocate the requested initial pane topology");return 2;}
    window.show();
    TestNotificationSink sink;
    // Keep the release gate focused on the changed frozen overview lifetime;
    // the ordinary self-test continues to cover the full historical suite.
    if(parser.isSet(selfTest)&&qEnvironmentVariable("MYTERM_TEST_EXITED_PANE_ONLY")=="1"){
        app.processEvents();
        const bool ok=paneCount==1&&window.verifyExitedSession()&&window.verifyLastExitedSession();
        if(ok)fprintf(stderr,"MyTerm real exited-pane EOF/Enter/Escape, selection, scroll and footer PASS\n");
        return ok?0:1;
    }
    if(parser.isSet(selfTest)&&qEnvironmentVariable("MYTERM_TEST_OVERVIEW_RETENTION_ONLY")=="1"){
        app.processEvents();
        return paneCount==1&&window.verifyFrozenOverview()?0:1;
    }
    if(retireTesting){
        return window.verifyNonblockingRetire()?0:1;
    }
    if(closeTesting){
        return paneCount==1&&window.verifyCloseConfirmation()?0:1;
    }
    if(themeTesting){
        const auto requested=qEnvironmentVariable("QT_STYLE_OVERRIDE");
        if(!minimalTheme&&!requested.isEmpty()&&app.style()->objectName().compare(requested,Qt::CaseInsensitive)!=0){
            qCritical("MyTerm did not honor requested native Qt style");return 1;
        }
        QCoreApplication::processEvents();
        const auto iconTheme=qEnvironmentVariable("MYTERM_EXPECT_ICON_THEME");
        if(!iconTheme.isEmpty()&&(QIcon::themeName()!=iconTheme||!window.verifyMenuIcons()))return 1;
        if(!iconTheme.isEmpty())fprintf(stderr,"MyTerm exact native seven menu icon pixmaps PASS (theme=%s)\n",qPrintable(iconTheme));
        return window.verifyLiveTheme()?0:1;
    }
    if(damageTesting) {
        auto *view=window.activeView();if(!view||!view->ready())return 1;
        return view->verifyBrailleGrid()&&view->verifyBlockGrid()&&view->verifyBlockPreview()&&view->verifyDamagePainting()&&view->verifyGraphemeOverflow()&&view->verifyStaticImageDamage()?0:1;
    }
    if(notificationTesting) {
        auto bus=QDBusConnection::sessionBus();
        if(!bus.registerService("org.freedesktop.Notifications") || !bus.registerVirtualObject("/org/freedesktop/Notifications",&sink))return 2;
        auto *view=window.activeView();if(!view||!view->ready())return 1;
        QTimer::singleShot(80,view,[view] {
            view->sendInput("printf '\\033]9;fixture-one\\007\\033]777;notify;Codex <done> & ready;fixture-two\\007\\033]99;;fixture-three\\007\\033]9;4;1;50\\007\\007'\n");
        });
        QTimer::singleShot(700,&window,[&sink,&window] {
            if(sink.correct && sink.received==3 && Window::verifyNotificationReceiptBounds() && window.verifyNotificationActions(sink)){
                fprintf(stderr,"MyTerm real D-Bus notification text and stable hidden pane action PASS\n");QCoreApplication::exit(0);
            }
            else{fprintf(stderr,"MyTerm notification failure count=%d correct=%d\n",sink.received,int(sink.correct));QCoreApplication::exit(1);}
        });
        return app.exec();
    }
    if(selectionTesting) {
        auto *view=window.activeView();if(!view||!view->ready())return 1;
        QTimer::singleShot(50,view,[view] {
            view->sendInput("i=0; while [ $i -lt 130 ]; do printf 'A quick brown fox jumps over a lazy dog - line %03d: 0123456789 abcdefghijklmnopqrstuvwxyz\\n' \"$i\"; i=$((i+1)); done; printf '\\033[31m%s%s\\033[0m\\n' MYTERM_SELECTION_ READY\n");
        });
        auto *timer=new QTimer(&window);timer->setInterval(20);
        QObject::connect(timer,&QTimer::timeout,&window,[view,timer]{
            if(!view->visibleColoredMarker(QStringView(u"MYTERM_SELECTION_READY")))return;
            timer->stop();QCoreApplication::exit(view->verifySelectionPerformance()?0:1);
        });timer->start();
        QTimer::singleShot(5000,&window,[]{QCoreApplication::exit(1);});
        return app.exec();
    }
    if (testing) {
        window.activateWindow();
        QElapsedTimer activation; activation.start();
        while(!window.isActiveWindow() && activation.elapsed()<200) {app.processEvents(); QThread::msleep(5);}
        app.processEvents();
        if (!window.verifyKittyBindings(window.isActiveWindow())) { fprintf(stderr,"MyTerm Kitty tab bindings self-test failed\n"); return 1; }
        if(!window.verifyDamageRequestCoalescing()){fprintf(stderr,"MyTerm damage request coalescing failed\n");return 1;}
        if(!window.verifyOverviewActions()){fprintf(stderr,"MyTerm overview close/new/compact group self-test failed\n");return 1;}
        if(paneCount==1&&(!window.verifyFrozenOverview()||!window.verifyHiddenVisualResume()||!window.verifyMenuIcons())){
            fprintf(stderr,"MyTerm frozen overview/hidden resume/native menu self-test failed\n");return 1;
        }
        if(paneCount==1&&!window.verifyFontTransitionReuse()){fprintf(stderr,"MyTerm font handoff/eviction self-test failed\n");return 1;}
        if(paneCount==1&&!window.verifyActiveTitle()){fprintf(stderr,"MyTerm active title self-test failed\n");return 1;}
        if (!window.verifyAppMouse()) { fprintf(stderr,"MyTerm app mouse routing self-test failed\n"); return 1; }
        if (!window.verifyExitedSession()) { fprintf(stderr,"MyTerm exited session retention/Enter/Escape/Ctrl+D close self-test failed\n"); return 1; }
        if (!window.verifyZoom()) { fprintf(stderr,"MyTerm pane zoom/restore self-test failed\n"); return 1; }
        auto *view = window.activeView();
        if(view)view->reportFont();
        if (!view || !view->ready()) { qCritical("MyTerm self-test could not create shell"); return 1; }
        if(!view->verifyDamagePainting())return 1;
        // Exercise the same input handler and render buffer as interactive use;
        // split the sentinel in the command so PTY echo cannot satisfy it.
        QByteArray pixels;
        for (int n = 0; n < 4; ++n) pixels.append("\x11\xe7\x49\xff", 4);
        QImage fixture(2,2,QImage::Format_RGBA8888); fixture.fill(QColor(111,39,219));
        QByteArray png; QBuffer buffer(&png); buffer.open(QIODevice::WriteOnly);
        if(!fixture.save(&buffer,"PNG")) return 1;
        const QString cmd = QStringLiteral("printf '\\033[31m%s%s\\033[0m\\n' MYTERM_UI_ PASS; printf '\\033_Ga=T,f=32,s=2,v=2,c=1,r=1,q=2;%s\\033\\\\' '%1'; printf '\\033_Ga=T,f=100,c=1,r=1,q=2;%s\\033\\\\' '%2'")
            .arg(QString::fromLatin1(pixels.toBase64()),QString::fromLatin1(png.toBase64()));
        QTimer::singleShot(50, view, [view, cmd] {
            QKeyEvent text(QEvent::KeyPress, 0, Qt::NoModifier, cmd);
            QApplication::sendEvent(view, &text);
            QKeyEvent enter(QEvent::KeyPress, Qt::Key_Return, Qt::NoModifier);
            QApplication::sendEvent(view, &enter);
        });
        auto *timer = new QTimer(&window);
        timer->setInterval(20);
        QObject::connect(timer, &QTimer::timeout, &window, [view, timer, &window] {
            if (view->visibleColoredMarker(QStringView(u"MYTERM_UI_PASS")) && view->visibleGraphicsMarker()) {
                timer->stop();
                if(!view->verifySelectionMarker(QStringView(u"MYTERM_UI_PASS"))){fprintf(stderr,"MyTerm selection marker test failed\n");QCoreApplication::exit(1);return;}
                if(!window.verifyPreviewContent()){fprintf(stderr,"MyTerm overview image pixel test failed\n");QCoreApplication::exit(1);return;}
                if(!view->verifyCrossScrollSelection()){fprintf(stderr,"MyTerm cross-scroll selection test failed\n");QCoreApplication::exit(1);return;}
                if(!view->verifyScrollThumb()){fprintf(stderr,"MyTerm scroll overlay test failed\n");QCoreApplication::exit(1);return;}
                view->repaint();
                if(!window.verifyLastExitedSession()){fprintf(stderr,"MyTerm closing final exited session failed\n");QCoreApplication::exit(1);return;}
                qInfo("MyTerm graphical/PTY smoke test PASS (colored cells, pure black and rendered Kitty RGBA/PNG pixels)");
                QCoreApplication::exit(0);
            }
        });
        timer->start();
        QTimer::singleShot(4000, &window, [] {
            qCritical("MyTerm graphical/PTY smoke test timed out");
            QCoreApplication::exit(1);
        });
    }
    return app.exec();
}
