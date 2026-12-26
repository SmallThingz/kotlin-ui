#pragma once
#include <QtWidgets>
#include <QtConcurrent>
#include <QLocalServer>
#include <QLocalSocket>
#include <functional>
#include <algorithm>
#include <chrono>
#include <memory>
#include <cstdlib>
#include <utility>
#include <sys/stat.h>
#include <sys/vfs.h>
#include <linux/magic.h>
#include <sys/socket.h>
#include <fcntl.h>
#include <time.h>
#include <limits>
#include <unistd.h>

// QListView's static icon layout must still support a real native drag.
// Qt retains selection/autoscroll; paint the rubber-band from the press
// rather than Qt's selection state, which may stay idle over empty space.
class FileGrid final : public QListView {
    QPersistentModelIndex anchor, clickIndex, renameCandidate, previousClick;
    QItemSelection previous;
    QPoint origin, clickOrigin;
    QElapsedTimer clickAge;
    bool tracking=false, consumed=false, directArchiveDrop=false, leftPress=false, revoked=false;
    quint64 dragGesture_=1;
    QPoint bandAnchor,bandCursor;
    QRect band;
    bool bandTracking=false,bandMoved=false;
    QPoint bandOffset()const{return {horizontalOffset(),verticalOffset()};}
    void updateBand(){
        const auto old=band;
        band=bandTracking&&bandMoved?QRect(bandAnchor-bandOffset(),bandCursor).normalized().intersected(viewport()->rect()):QRect();
        if(old!=band)viewport()->update(old.united(band));
    }
    void clearBand(){
        bandTracking=bandMoved=false;
        if(!band.isEmpty()){const auto old=band;band={};viewport()->update(old);}
    }
    void advanceDragGesture(){if(++dragGesture_==0)++dragGesture_;}
    bool soleSelected(const QModelIndex&i)const{
        if(!i.isValid()||!selectionModel()->isSelected(i))return false;
        const auto selection=selectionModel()->selection();
        return selection.size()==1&&selection.first().top()==selection.first().bottom();
    }
    void forgetClick(){previousClick=QPersistentModelIndex();renameCandidate=QPersistentModelIndex();clickIndex=QPersistentModelIndex();clickAge.invalidate();}
public:
    std::function<void()> beginFileDrag, cancelPreparation, beginInlineRename;
    std::function<bool(const QModelIndex&,QPoint)> renameLabelHit;
    static constexpr auto localMarker="application/x-myfm-local-drag";
    static constexpr auto archiveMarker="application/x-myfm-archive-copy";
    explicit FileGrid(QWidget *parent=nullptr):QListView(parent){}
    quint64 dragGesture() const{return dragGesture_;}
    bool heldDrag() const { return leftPress && consumed && !revoked && (QApplication::mouseButtons() & Qt::LeftButton); }
    bool heldDrag(quint64 expected)const{return expected==dragGesture_&&heldDrag();}
    // Invalidate only this view's old press. Never let a delayed mouse move
    // or release act on a different folder/model after route replacement.
    // An already-running native QDrag owns its MIME data independently;
    // revocation only prevents a not-yet-admitted asynchronous export.
    void cancelRouteGesture() {
        advanceDragGesture();clearBand();
        if(!leftPress&&!tracking&&!consumed&&state()!=QAbstractItemView::DragSelectingState){forgetClick();return;}
        tracking=false;anchor=QPersistentModelIndex();previous.clear();forgetClick();
        revoked=true;consumed=leftPress||consumed;stopAutoScroll();setState(QAbstractItemView::NoState);
        viewport()->update();
    }
    void archiveCopiedDirectly(){directArchiveDrop=true;}
    bool archiveWasCopiedDirectly()const{return directArchiveDrop;}

    Qt::DropAction exportUrls(const QList<QUrl>&urls,bool archive,const QByteArray&archiveItems={}) {
        if(urls.isEmpty()||!heldDrag()) return Qt::IgnoreAction;
        directArchiveDrop=false;
        auto*drag=new QDrag(this);
        auto*mime=new QMimeData;
        mime->setUrls(urls);
        mime->setData(archive?archiveMarker:localMarker,"1");
        if(archive&&!archiveItems.isEmpty())
            mime->setData("application/x-myfm-archive-items+json",archiveItems);
        drag->setMimeData(mime);
        // No deletion based on an external application's reported action.
        // Internal explicit Shift-drop can move an original local file.
        setState(QAbstractItemView::NoState);
        return drag->exec(Qt::CopyAction,Qt::CopyAction);
    }
    Qt::DropAction exportVirtualItems(const char*type,const QByteArray&payload,const QList<QUrl>&urls={},
                                     const char*extraType=nullptr,const QByteArray&extraPayload={}) {
        if(payload.isEmpty()||!heldDrag())return Qt::IgnoreAction;
        auto*drag=new QDrag(this);auto*mime=new QMimeData;
        // A session receipt is not itself a local file URL. Only callers
        // with verified physical paths may also supply URLs; never infer
        // source deletion from an external drop.
        mime->setData(type,payload);if(extraType&&!extraPayload.isEmpty())mime->setData(extraType,extraPayload);
        if(!urls.isEmpty())mime->setUrls(urls);drag->setMimeData(mime);
        setState(QAbstractItemView::NoState);
        return drag->exec(Qt::CopyAction,Qt::CopyAction);
    }
protected:
    void mousePressEvent(QMouseEvent *event) override {
        if(event->button()==Qt::LeftButton){
            advanceDragGesture();clearBand();
            if(cancelPreparation)cancelPreparation();
            consumed=false;tracking=false;revoked=false;leftPress=true;previous.clear();anchor=QPersistentModelIndex();
            const auto hit=indexAt(event->position().toPoint());
            clickIndex=QPersistentModelIndex();renameCandidate=QPersistentModelIndex();clickOrigin=event->position().toPoint();
            if(event->modifiers()==Qt::NoModifier&&hit.isValid()){
                clickIndex=hit;
                const int interval=QApplication::doubleClickInterval();
                const qint64 elapsed=clickAge.isValid()?clickAge.elapsed():-1;
                // A second deliberate click, never the selection click or
                // a fast double-click. Selected icon clicks establish the
                // first click but only an actual filename label may rename.
                if(previousClick==hit&&elapsed>=interval&&elapsed<=qMax<qint64>(1500,qint64(interval)*4)&&
                   soleSelected(hit)&&
                   renameLabelHit&&renameLabelHit(hit,clickOrigin))renameCandidate=hit;
            }else forgetClick();
            // Shift/Ctrl at press belongs to native range/toggle selection,
            // not an outbound drag. Modifiers pressed during an ordinary
            // admitted drag still reach the internal drop receiver.
            if(event->modifiers()==Qt::NoModifier&&hit.isValid() && (model()->flags(hit)&Qt::ItemIsDragEnabled)){
                anchor=hit;origin=event->position().toPoint();tracking=true;
                if(selectionModel()->isSelected(hit)&&event->modifiers()==Qt::NoModifier)
                    previous=selectionModel()->selection();
            }else if(selectionMode()==ExtendedSelection||selectionMode()==MultiSelection||selectionMode()==ContiguousSelection){
                bandTracking=true;bandCursor=event->position().toPoint();bandAnchor=bandCursor+bandOffset();
            }
        }else forgetClick();
        QListView::mousePressEvent(event);
    }
    void mouseDoubleClickEvent(QMouseEvent*event)override{
        clearBand();forgetClick();QListView::mouseDoubleClickEvent(event);
    }
    void mouseMoveEvent(QMouseEvent *event) override {
        if((event->buttons()&Qt::LeftButton)&&clickIndex.isValid()&&
           (event->position().toPoint()-clickOrigin).manhattanLength()>=QApplication::startDragDistance())forgetClick();
        if(consumed){
            if(event->buttons()&Qt::LeftButton){event->accept();return;}
            // Native QDrag may consume the physical release itself. Resume
            // hover immediately on the next unpressed move.
            advanceDragGesture();consumed=false;revoked=false;leftPress=false;
            if(cancelPreparation)cancelPreparation();
        }
        if(!(event->buttons()&Qt::LeftButton)){if(leftPress)advanceDragGesture();leftPress=false;tracking=false;previous.clear();anchor=QPersistentModelIndex();}
        if(tracking && (event->buttons()&Qt::LeftButton)){
            if(!anchor.isValid()){cancelRouteGesture();event->accept();return;}
            if((event->position().toPoint()-origin).manhattanLength()<QApplication::startDragDistance()){
                event->accept();return;
            }
            tracking=false;consumed=true;forgetClick();
            if(!previous.isEmpty())selectionModel()->select(previous,QItemSelectionModel::ClearAndSelect);
            previous.clear();
            if(!selectionModel()->isSelected(anchor))
                selectionModel()->select(anchor,QItemSelectionModel::Select);
            setState(QAbstractItemView::NoState);
            event->accept();
            if(beginFileDrag)beginFileDrag();
            return;
        }
        if(bandTracking){
            if(!(event->buttons()&Qt::LeftButton)){stopAutoScroll();clearBand();}
            else{bandCursor=event->position().toPoint();bandMoved|=(bandCursor-(bandAnchor-bandOffset())).manhattanLength()>=QApplication::startDragDistance();}
        }
        QListView::mouseMoveEvent(event);updateBand();
    }
    void paintEvent(QPaintEvent*event)override{
        QListView::paintEvent(event);
        if(!band.isEmpty()){
            QPainter painter(viewport());auto fill=palette().color(QPalette::Highlight);
            fill.setAlpha(48);painter.fillRect(band,fill);
        }
    }
    void scrollContentsBy(int dx,int dy)override{
        const bool painting=!band.isEmpty();QListView::scrollContentsBy(dx,dy);
        if(bandTracking)updateBand();if(painting)viewport()->update();
    }
    void reset()override{clearBand();QListView::reset();}
    void mouseReleaseEvent(QMouseEvent *event) override {
        if(event->button()==Qt::LeftButton){
            advanceDragGesture();clearBand();leftPress=false;tracking=false;anchor=QPersistentModelIndex();previous.clear();revoked=false;
            if(std::exchange(consumed,false)){
                forgetClick();
                if(cancelPreparation)cancelPreparation();
                stopAutoScroll();setState(QAbstractItemView::NoState);
                event->accept();return;
            }
            const auto point=event->position().toPoint();const QPersistentModelIndex hit(indexAt(point));
            const bool ordinary=event->modifiers()==Qt::NoModifier&&clickIndex.isValid()&&clickIndex==hit&&
                (point-clickOrigin).manhattanLength()<QApplication::startDragDistance();
            const bool rename=ordinary&&renameCandidate==hit&&soleSelected(hit)&&renameLabelHit&&renameLabelHit(hit,point);
            clickIndex=QPersistentModelIndex();renameCandidate=QPersistentModelIndex();
            QListView::mouseReleaseEvent(event);
            if(rename&&hit.isValid()&&soleSelected(hit)&&beginInlineRename){forgetClick();beginInlineRename();return;}
            if(ordinary&&hit.isValid()&&soleSelected(hit)){previousClick=hit;clickAge.start();}else forgetClick();
            return;
        }
        forgetClick();QListView::mouseReleaseEvent(event);
    }
    void focusOutEvent(QFocusEvent*event)override{
        // Native drag-out may legitimately transfer focus; do not revoke an
        // admitted drag or its async preparation merely on focus change.
        if(!consumed)cancelRouteGesture();else forgetClick();
        QListView::focusOutEvent(event);
    }
    bool viewportEvent(QEvent*event)override{
        if(event->type()==QEvent::Hide||((event->type()==QEvent::UngrabMouse||event->type()==QEvent::WindowDeactivate)&&!consumed))cancelRouteGesture();
        return QListView::viewportEvent(event);
    }
    void wheelEvent(QWheelEvent*event)override{forgetClick();QListView::wheelEvent(event);}
    void keyPressEvent(QKeyEvent *event) override {
        forgetClick();
        if(event->key()==Qt::Key_Escape&&bandTracking){cancelRouteGesture();event->accept();return;}
        if(event->key()==Qt::Key_Escape&&consumed){
            advanceDragGesture();revoked=true;
            if(cancelPreparation)cancelPreparation();
            event->accept();return;
        }
        QListView::keyPressEvent(event);
    }
};

// Archive URLs are real temporary exports, never imaginary file://archive
// paths. Keep accepted exports for asynchronous consumers without eviction
// while in use. No periodic timer, permanent cache, or unbounded extraction.
struct DragLease {
    // A private runtime tmpfs avoids SSD staging for the bounded formats
    // which cannot stream. Fall back to the system temp directory only
    // when a suitable runtime filesystem is unavailable.
    static QString runtimeRam(){
        // The core's cleanup admission must recognize this exact parent.
        // Do not let QStandardPaths invent a runtime fallback not owned by
        // the explicit XDG_RUNTIME_DIR contract.
        const auto raw=qgetenv("XDG_RUNTIME_DIR");const auto path=QFile::decodeName(raw);
        if(QFile::encodeName(path)!=raw||path.isEmpty()||!QDir::isAbsolutePath(path)||QDir::cleanPath(path)!=path||
           QFileInfo(path).canonicalFilePath()!=path)return {};
        const auto native=QFile::encodeName(path);
        const int fd=::open(native.constData(),O_PATH|O_DIRECTORY|O_NOFOLLOW|O_CLOEXEC);
        if(fd<0)return {};
        struct stat st{};struct statfs fs{};
        const bool safe=::fstat(fd,&st)==0&&S_ISDIR(st.st_mode)&&st.st_uid==::geteuid()&&(st.st_mode&07777)==0700&&
                        ::fstatfs(fd,&fs)==0&&fs.f_type==TMPFS_MAGIC;
        ::close(fd);return safe?path:QString();
    }
    // Match the Linux native helper's std::env::temp_dir contract exactly.
    // Do not let Qt normalize an unadmitted environment path into a new
    // spelling that the eventual native cleanup would refuse.
    static QString systemTempRoot(){
        if(!qEnvironmentVariableIsSet("TMPDIR"))return QStringLiteral("/tmp");
        const auto raw=qgetenv("TMPDIR");const auto path=QFile::decodeName(raw);
        return QFile::encodeName(path)==raw?path:QString();
    }
    QString ramRoot=runtimeRam();
    QString baseRoot=ramRoot.isEmpty()?systemTempRoot():ramRoot;
    // Pin the parent before even creating the private export directory.
    int parentRoot=::open(QFile::encodeName(baseRoot).constData(),O_PATH|O_DIRECTORY|O_NOFOLLOW|O_CLOEXEC);
    QString stagePath;
    QByteArray stageLeaf;
    QString core;
    int root=-1;
    struct stat createdMeta{};
    bool haveCreatedMeta=false,preAdmissionResidual=false;
    bool cleanupAttempted=false, preserveOnDestroy=false;
    qint64 retireDeadline=0;
    static constexpr qint64 retentionMs=30*60*1000;
    static qint64 monotonicMs(){
        timespec now{};
        if(::clock_gettime(CLOCK_MONOTONIC,&now)!=0||now.tv_sec<0||
           now.tv_sec>(std::numeric_limits<qint64>::max()-retentionMs-999)/1000)return -1;
        return qint64(now.tv_sec)*1000+qint64(now.tv_nsec)/1000000;
    }
    quint64 budget=0, used=0;
    int nodeBudget=0, nodes=0;
    explicit DragLease(QString program):core(std::move(program)){initialize();}
    DragLease(const DragLease&)=delete;
    DragLease&operator=(const DragLease&)=delete;
    DragLease(DragLease&&)=delete;
    DragLease&operator=(DragLease&&)=delete;
#ifdef MYFM_DRAG_LEASE_FIXTURE
    // Compiled only by the synthetic standalone owner fixture.
    DragLease(QString program,const std::function<bool(const QString&)>&beforeCreate)
        :core(std::move(program)){initialize(beforeCreate);}
#endif
    QString path()const{return stagePath;}
    QString filePath(const QString&name)const{return stagePath.isEmpty()?QString():QDir(stagePath).filePath(name);}
    bool sameCreated(const struct stat&named)const{
        return haveCreatedMeta&&S_ISDIR(named.st_mode)&&named.st_uid==::geteuid()&&!(named.st_mode&077)&&
            named.st_dev==createdMeta.st_dev&&named.st_ino==createdMeta.st_ino&&named.st_mode==createdMeta.st_mode&&
            named.st_ctim.tv_sec==createdMeta.st_ctim.tv_sec&&named.st_ctim.tv_nsec==createdMeta.st_ctim.tv_nsec&&
            named.st_size==createdMeta.st_size;
    }
    void rejectUnexported(){
        // No recipient was given this root. Retire only the exact still
        // empty leaf through the original parent; no recursive traversal
        // or cleanup of a replacement. An uncertain residual consumes a
        // bounded admission slot for this process.
        cleanupAttempted=true;
        if(preAdmissionResidual&&!stageLeaf.isEmpty()){
            struct stat named{},held{};
            if(::fstatat(parentRoot,stageLeaf.constData(),&named,AT_SYMLINK_NOFOLLOW)==0&&sameCreated(named)&&
               (root<0||(::fstat(root,&held)==0&&sameCreated(held)))&&
               ::unlinkat(parentRoot,stageLeaf.constData(),AT_REMOVEDIR)==0)preAdmissionResidual=false;
        }
        if(root>=0){::close(root);root=-1;}
        stagePath.clear();stageLeaf.clear();
    }
    void initialize(const std::function<bool(const QString&)>&beforeCreate={}){
        if(!originalParentKnown()||(beforeCreate&&!beforeCreate(baseRoot)))return;
        // mkdtemp atomically creates mode 0700. Use the pinned directory
        // descriptor, never the mutable spelling, even if its parent was
        // renamed after admission. Export only the actual canonical path.
        QByteArray pattern="/proc/self/fd/"+QByteArray::number(parentRoot)+"/myfm-drag-XXXXXX";
        if(!::mkdtemp(pattern.data()))return;
        preAdmissionResidual=true;
        stageLeaf=pattern.mid(pattern.lastIndexOf('/')+1);
        stagePath=QDir(baseRoot).filePath(QString::fromLatin1(stageLeaf));
        haveCreatedMeta=::fstatat(parentRoot,stageLeaf.constData(),&createdMeta,AT_SYMLINK_NOFOLLOW)==0;
        root=::openat(parentRoot,stageLeaf.constData(),O_PATH|O_DIRECTORY|O_NOFOLLOW|O_CLOEXEC);
        struct stat named{},base{},held{};
        if(root<0||::fstat(root,&held)!=0||!sameCreated(held)||!namedPrivate(named,base))rejectUnexported();
    }
    bool admitExport(){
        struct stat named{},base{},held{};
        if(!namedPrivate(named,base)||!sameCreated(named)||::fstat(root,&held)!=0||!sameCreated(held)){
            if(preAdmissionResidual&&!cleanupAttempted)rejectUnexported();
            return false;
        }
        preAdmissionResidual=false;return true;
    }
    bool basePrivacy(const struct stat&base)const{
        return S_ISDIR(base.st_mode)&&
            ((base.st_uid==::geteuid()&&(base.st_mode&07777)==0700)||
             (ramRoot.isEmpty()&&base.st_uid==0&&(base.st_mode&07777)==01777));
    }
    bool originalParentKnown()const{
        if(parentRoot<0||!QDir::isAbsolutePath(baseRoot)||QFileInfo(baseRoot).canonicalFilePath()!=baseRoot)return false;
        const auto native=QFile::encodeName(baseRoot);struct stat held{},named{};struct statfs fs{};
        return QFile::decodeName(native)==baseRoot&&::fstat(parentRoot,&held)==0&&::lstat(native.constData(),&named)==0&&
            basePrivacy(held)&&basePrivacy(named)&&held.st_dev==named.st_dev&&held.st_ino==named.st_ino&&
            (ramRoot.isEmpty()||(::fstatfs(parentRoot,&fs)==0&&fs.f_type==TMPFS_MAGIC));
    }
    // Use the same original held parent/root identity for export and all
    // retirement routes. A root moved into a replacement parent with the
    // original path is not authority to clean the replacement namespace.
    bool namedPrivate(struct stat&named,struct stat&base)const{
        if(stagePath.isEmpty()||root<0||parentRoot<0)return false;
        const QFileInfo info(stagePath);
        const auto leaf=QFile::encodeName(info.fileName()),parentPath=QFile::encodeName(info.absolutePath());
        if(!info.isAbsolute()||leaf!=stageLeaf||QFile::decodeName(leaf)!=info.fileName()||
           QFile::decodeName(parentPath)!=info.absolutePath()||info.canonicalFilePath()!=stagePath||
           info.absolutePath()!=QDir::cleanPath(baseRoot))return false;
        const int parent=::open(parentPath.constData(),O_PATH|O_DIRECTORY|O_NOFOLLOW|O_CLOEXEC);
        if(parent<0)return false;
        struct stat held{},originalParent{};struct statfs fs{};
        const bool baseKnown=::fstat(parent,&base)==0&&::fstat(parentRoot,&originalParent)==0&&
            base.st_dev==originalParent.st_dev&&base.st_ino==originalParent.st_ino&&basePrivacy(base);
        const bool valid=baseKnown&&::fstat(root,&held)==0&&
            ::fstatat(parent,leaf.constData(),&named,AT_SYMLINK_NOFOLLOW)==0&&S_ISDIR(named.st_mode)&&
            named.st_uid==::geteuid()&&(named.st_mode&07777)==0700&&held.st_dev==named.st_dev&&
            held.st_ino==named.st_ino&&base.st_dev==named.st_dev&&
            (ramRoot.isEmpty()||(::fstatfs(root,&fs)==0&&fs.f_type==TMPFS_MAGIC));
        ::close(parent);
        return valid;
    }
    QString exportIdentity()const{
        struct stat named{},base{};
        if(!namedPrivate(named,base))return {};
        return QString("%1:%2").arg(qulonglong(named.st_dev)).arg(qulonglong(named.st_ino));
    }
    // Every cleanup (live timer, rejected/failed export, or source exit)
    // delegates the bounded checked traversal to the same native helper.
    QJsonObject retirementRecord(qint64 deadline=0)const{
        if(deadline==0)deadline=retireDeadline;
        struct stat named{},base{};
        if(deadline<=0||!namedPrivate(named,base))return {};
        const auto identity=QString("%1:%2:%3:%4:%5:%6").arg(qulonglong(named.st_dev)).arg(qulonglong(named.st_ino))
            .arg(qlonglong(named.st_ctim.tv_sec)).arg(qlonglong(named.st_ctim.tv_nsec)).arg(qulonglong(named.st_size)).arg(qulonglong(named.st_mode));
        const auto parentIdentity=QString("%1:%2").arg(qulonglong(base.st_dev)).arg(qulonglong(base.st_ino));
        return {{"path",stagePath},{"identity",identity},{"parent",parentIdentity},{"deadline",QString::number(deadline)}};
    }
    QStringList cleanupArgs() const {
        const auto deadline=retireDeadline>0?retireDeadline:monotonicMs();
        const auto record=retirementRecord(deadline);if(record.isEmpty())return {};
        return {"archive-retire-leases",QString::fromUtf8(QJsonDocument(QJsonArray{record}).toJson(QJsonDocument::Compact))};
    }
    bool cleanup(){
        cleanupAttempted=true;
        const auto args=cleanupArgs();if(args.isEmpty())return false;
        QProcess process;process.setWorkingDirectory(QStringLiteral("/"));
        process.setStandardOutputFile(QProcess::nullDevice());process.setStandardErrorFile(QProcess::nullDevice());
        process.start(core,args);
        if(!process.waitForFinished(30000)){process.kill();process.waitForFinished(2000);return false;}
        return process.exitStatus()==QProcess::NormalExit&&process.exitCode()==0;
    }
    ~DragLease(){
        // Unaccepted/incomplete exports still retire promptly. Accepted
        // leases are transferred by DragLeases; if admission failed they
        // are deliberately preserved rather than breaking a recipient.
        // Never retry a failed identity-checked cleanup.
        if(!cleanupAttempted&&!preserveOnDestroy){const auto args=cleanupArgs();if(!args.isEmpty()){
            QProcess process;process.setProgram(core);process.setArguments(args);process.setWorkingDirectory(QStringLiteral("/"));
            process.setStandardOutputFile(QProcess::nullDevice());process.setStandardErrorFile(QProcess::nullDevice());
            process.startDetached();
        }}
        if(root>=0)::close(root);
        if(parentRoot>=0)::close(parentRoot);
    }
};
class DragLeases final : public QObject {
    QList<std::shared_ptr<DragLease>> retained;
    bool preparing=false;
    quint64 cleaningBytes=0;
    int cleaningNodes=0, cleaningCount=0;
    void clean(std::shared_ptr<DragLease> lease,quint64 bytes,int nodes){
        // After a cancel the backend may have written part of its remaining
        // reservation. Charge it until removal really finishes. Recursive
        // cleanup runs off the GUI thread.
        cleaningBytes+=bytes;cleaningNodes+=nodes;++cleaningCount;
        auto* watcher=new QFutureWatcher<bool>(this);
        connect(watcher,&QFutureWatcherBase::finished,this,[this,watcher,bytes,nodes]{
            const bool removed=watcher->result();watcher->deleteLater();
            // A failed removal must not free quota for more temp files.
            if(removed){cleaningBytes-=bytes;cleaningNodes-=nodes;--cleaningCount;}
        });
        watcher->setFuture(QtConcurrent::run([lease=std::move(lease)]()mutable{
            const bool removed=lease->cleanup();lease.reset();return removed;
        }));
    }
public:
    static constexpr quint64 quota=512ull*1024*1024;
    static constexpr int nodeQuota=10000;
    static DragLeases* instance(){
        static QPointer<DragLeases> manager;
        if(!manager)manager=new DragLeases(qApp);
        return manager;
    }
    explicit DragLeases(QObject*parent):QObject(parent){}
    ~DragLeases()override{
        // QDrag acceptance does not mean the other app has opened the URI.
        // Retire the original deadline even if the source app exits.
        // There is one bounded cleanup-only helper, no manifest file,
        // periodic wake, or persistent server. Failed transfer preserves.
        QJsonArray records;QString program;
        for(const auto&lease:retained){
            lease->preserveOnDestroy=true;
            if(program.isEmpty())program=lease->core;
            if(lease->core!=program||records.size()>=8)continue;
            const auto record=lease->retirementRecord();if(!record.isEmpty())records.append(record);
        }
        if(program.isEmpty()||records.isEmpty())return;
        QProcess process;process.setProgram(program);
        process.setArguments({"archive-retire-leases",QString::fromUtf8(QJsonDocument(records).toJson(QJsonDocument::Compact))});
        process.setWorkingDirectory(QStringLiteral("/"));
        process.setStandardOutputFile(QProcess::nullDevice());process.setStandardErrorFile(QProcess::nullDevice());
        (void)process.startDetached();
    }
    std::shared_ptr<DragLease> begin(const QString&core){
        if(preparing||retained.size()+cleaningCount>=8)return {};
        quint64 used=cleaningBytes;int nodes=cleaningNodes;
        for(const auto&lease:retained){used+=lease->used;nodes+=lease->nodes;}
        if(used>=quota||nodes>=nodeQuota)return {};
        auto lease=std::make_shared<DragLease>(core);
        if(!lease->admitExport()){
            if(lease->preAdmissionResidual)++cleaningCount;
            return {};
        }
        lease->budget=quota-used;lease->nodeBudget=nodeQuota-nodes;
        preparing=true;return lease;
    }
    void finish(std::shared_ptr<DragLease> lease,bool accepted){
        preparing=false;
        if(!accepted){const auto bytes=lease->budget;const auto nodes=lease->nodeBudget;clean(std::move(lease),bytes,nodes);return;}
        const auto now=DragLease::monotonicMs();
        lease->retireDeadline=now<0?0:now+DragLease::retentionMs;
        retained.append(lease);
        // Temporary directories stay private and reachable beyond QDrag::exec.
        // Do not evict a successful export just to admit the next drag.
        QTimer::singleShot(std::chrono::milliseconds(DragLease::retentionMs),Qt::PreciseTimer,this,[this,lease]()mutable{const auto bytes=lease->used;const auto nodes=lease->nodes;retained.removeOne(lease);clean(std::move(lease),bytes,nodes);});
    }
};
struct ArchiveDragItem { QString uri,name; bool directory=false; QString identity; };
// A private FUSE helper advertises ordinary file paths only after its mount
// is ready. It owns the mounted directory until the last consumer is done.
// No disk staging, global mount, persistent daemon, or GUI-thread waiting.
class ArchiveStreamLease final : public QObject {
    inline static int live=0;
    QTemporaryDir root;
    QLocalServer server;
    QPointer<QLocalSocket> peer;
    qint64 helperPid=0;
    QByteArray incoming;
    bool ready=false, decided=false, disconnected=false, counted=false;
    struct stat rootIdentity{},mountIdentity{};
    bool rootPinned=false,mountPinned=false;
    std::function<void(QString)> mounted;
    std::function<void()> unavailable;
    QString mountPath()const{return root.filePath("files");}
    QString controlPath()const{return root.filePath("control");}
    void removeEmpty() {
        // Only the helper removes a connected lease. While connected, this
        // pathname may be a live mount and must never be recursively removed.
        if((peer&&!disconnected)||ready||!root.isValid())return;
        server.close();
        auto cleanup=[mount=mountPath(),parent=root.path(),mountExpected=mountIdentity,
                      parentExpected=rootIdentity,hasMount=mountPinned,hasParent=rootPinned]{
            auto remove=[](const QString&path,const struct stat&expected){
                const auto bytes=QFile::encodeName(path);struct stat current{};
                if(::lstat(bytes.constData(),&current)==0&&S_ISDIR(current.st_mode)&&
                   current.st_dev==expected.st_dev&&current.st_ino==expected.st_ino)::rmdir(bytes.constData());
            };
            if(hasMount)remove(mount,mountExpected);
            if(hasParent)remove(parent,parentExpected);
        };
        // A helper may have died during FUSE initialization, so even a
        // pathname stat can transiently enter the kernel's disconnected
        // mount path. Keep that cleanup off the GUI thread.
        if(peer&&disconnected) (void)QtConcurrent::run(std::move(cleanup));
        else cleanup();
    }
    void fail(){
        if(decided)return;
        decided=true;
        auto cb=std::move(unavailable);mounted={};
        if(peer){peer->write("C",1);peer->flush();}
        else{removeEmpty();deleteLater();}
        if(cb)cb();
    }
    void readReady(){
        if(!peer)return;
        if(decided||ready){peer->readAll();return;}
        incoming+=peer->readAll();
        if(incoming.size()>6||!QByteArray("READY\n").startsWith(incoming)){fail();return;}
        if(incoming=="READY\n"){
            ready=true;
            auto cb=std::move(mounted);unavailable={};
            if(cb)cb(mountPath());
        }
    }
public:
    explicit ArchiveStreamLease(const QString&runtime):QObject(qApp),
        root(QDir(runtime).filePath("myfm-stream-XXXXXX")){
        root.setAutoRemove(false);
        rootPinned=root.isValid()&&::lstat(QFile::encodeName(root.path()).constData(),&rootIdentity)==0;
    }
    ~ArchiveStreamLease() override {
        // QLocalSocket destruction may emit disconnected. Teardown has
        // already handed accepted mounts to their own expiry watchdog.
        if(peer)peer->disconnect(this);
        server.disconnect(this);
        if(counted)--live;
        if(!ready&&(!peer||disconnected))removeEmpty();
    }
    static ArchiveStreamLease* begin(const QString&core,const QByteArray&payload,
            std::function<void(QString)> mounted,std::function<void()> unavailable){
        // Linux file receivers need real local paths, not imaginary archive
        // URLs. Unsupported installations keep the bounded export fallback.
        const auto runtime=QStandardPaths::writableLocation(QStandardPaths::RuntimeLocation);
        if(qEnvironmentVariableIsSet("MYFM_PRIVATE_DRAG_TEST")&&
           qEnvironmentVariableIsSet("MYFM_TEST_DISABLE_STREAM_DRAG"))return nullptr;
        if(live>=4||runtime.isEmpty()||!QFileInfo("/dev/fuse").exists()||
           QStandardPaths::findExecutable("fusermount3").isEmpty())return nullptr;
        auto*lease=new ArchiveStreamLease(runtime);
        if(!lease->rootPinned||::mkdir(QFile::encodeName(lease->mountPath()).constData(),0700)!=0){lease->deleteLater();return nullptr;}
        lease->mountPinned=::lstat(QFile::encodeName(lease->mountPath()).constData(),&lease->mountIdentity)==0;
        if(!lease->mountPinned||QFile::encodeName(lease->controlPath()).size()>=100){lease->deleteLater();return nullptr;}
        lease->mounted=std::move(mounted);lease->unavailable=std::move(unavailable);
        lease->server.setSocketOptions(QLocalServer::UserAccessOption);
        if(!lease->server.listen(lease->controlPath())){lease->deleteLater();return nullptr;}
        connect(&lease->server,&QLocalServer::newConnection,lease,[lease]{
            while(auto*socket=lease->server.nextPendingConnection()){
                struct ucred credential{};socklen_t size=sizeof(credential);
                if(lease->peer||::getsockopt(socket->socketDescriptor(),SOL_SOCKET,SO_PEERCRED,&credential,&size)!=0||
                   credential.uid!=::geteuid()||credential.pid!=lease->helperPid){socket->abort();socket->deleteLater();continue;}
                lease->peer=socket;socket->setParent(lease);
                lease->server.close();
                connect(socket,&QLocalSocket::readyRead,lease,[lease]{lease->readReady();});
                connect(socket,&QLocalSocket::disconnected,lease,[lease]{
                    lease->disconnected=true;
                    // A ready callback may currently be inside QDrag::exec.
                    // That callback will decide/delete the lease on return.
                    if(!lease->ready&&!lease->decided){lease->fail();}
                    if(lease->decided)lease->deleteLater();
                });
                lease->readReady();
                if(socket->state()==QLocalSocket::UnconnectedState&&!lease->disconnected){
                    lease->disconnected=true;
                    if(!lease->ready&&!lease->decided)lease->fail();
                    if(lease->decided)lease->deleteLater();
                }
            }
        });
        QProcess process;
        process.setProgram(core);
        process.setArguments({"archive-vfs",lease->mountPath(),QString::fromUtf8(payload),lease->controlPath()});
        process.setStandardOutputFile(QProcess::nullDevice());
        process.setStandardErrorFile(QProcess::nullDevice());
        if(!process.startDetached(&lease->helperPid)){lease->deleteLater();return nullptr;}
        ++live;lease->counted=true;
        // Missing optional build support or a helper that cannot connect
        // should not leave the drag spinning. Once connected, cancellation
        // is cooperative and the index can finish without a timeout race.
        QTimer::singleShot(2000,lease,[lease]{if(!lease->peer&&!lease->ready)lease->fail();});
        return lease;
    }
    void finish(bool accepted){
        if(decided)return;
        decided=true;mounted={};unavailable={};
        if(peer&&!disconnected){
            peer->write(accepted?"A":"C",1);peer->flush();
            // The helper's own watchdog handles accepted leases even after
            // MyFM exits; keep the control channel only to track quota.
        }else{
            if(!peer)removeEmpty();
            deleteLater();
        }
    }
};
class ArchiveDragJob final : public QObject {
    QString core;
    QList<ArchiveDragItem> items;
    QList<QUrl> urls;
    std::shared_ptr<DragLease> lease;
    QPointer<ArchiveStreamLease> stream;
    QByteArray payload;
    QProcess worker;
    bool cancelled=false,done=false;
    QString destinationIdentity;
    std::function<bool()> stillHeld;
    std::function<Qt::DropAction(const QList<QUrl>&)> deliver;
    std::function<void(QString)> failed;
    void finish(QString error={}){
        if(std::exchange(done,true))return;
        if(!error.isEmpty()&&!cancelled&&failed)failed(error);
        const bool accepted=!cancelled&&error.isEmpty()&&stillHeld&&stillHeld()
            &&deliver&&deliver(urls)!=Qt::IgnoreAction;
        if(stream){stream->finish(accepted);stream.clear();}
        if(lease)DragLeases::instance()->finish(std::move(lease),accepted);
        deleteLater();
    }
    void runGroup(){
        if(cancelled||!stillHeld||!stillHeld()){cancelled=true;finish();return;}
        destinationIdentity=lease->exportIdentity();
        const auto rows=QJsonDocument::fromJson(payload).array();
        if(destinationIdentity.isEmpty()||rows.size()!=items.size()){finish("Archive export selection or directory changed");return;}
        QStringList args{"archive-export-group",lease->path(),QString::number(lease->budget),
            QString::number(lease->nodeBudget),destinationIdentity};
        for(const auto&row:rows)args<<QString::fromUtf8(QJsonDocument(row.toObject()).toJson(QJsonDocument::Compact));
        worker.start(core,args);
    }
    void fallback(){
        stream.clear();
        if(cancelled||!stillHeld||!stillHeld()){cancelled=true;finish();return;}
        lease=DragLeases::instance()->begin(core);
        if(!lease){finish("Archive drag storage is busy or full; use Extract for large transfers");return;}
        runGroup();
    }
public:
    ArchiveDragJob(QString program,QList<ArchiveDragItem> exports,QByteArray metadata,
        std::function<bool()> held,std::function<Qt::DropAction(const QList<QUrl>&)> drop,
        std::function<void(QString)> error)
        :QObject(qApp),core(std::move(program)),items(std::move(exports)),payload(std::move(metadata)),
         stillHeld(std::move(held)),deliver(std::move(drop)),failed(std::move(error)){
        connect(&worker,&QProcess::finished,this,[this](int code,QProcess::ExitStatus status){
            auto output=worker.readAllStandardOutput().simplified().split(' ');
            auto error=QString::fromUtf8(worker.readAllStandardError()).trimmed();
            if(cancelled){finish();return;}
            if(code||status!=QProcess::NormalExit){finish(error.isEmpty()?QStringLiteral("Archive drag export failed"):error);return;}
            bool bytesOk=false,nodesOk=false;
            const auto bytes=output.value(0).toULongLong(&bytesOk);
            const auto nodes=output.value(1).toInt(&nodesOk);
            if(!lease||output.size()!=2||!bytesOk||!nodesOk||nodes<=0||bytes>lease->budget||nodes>lease->nodeBudget||
               lease->exportIdentity()!=destinationIdentity){
                finish("Invalid archive export result");return;
            }
            // All paths must be real, exact-type exports below the pinned
            // root. No partial selection is ever supplied to native DnD.
            QSet<QString> expectedNames;
            for(const auto&item:items){
                const auto native=QFile::encodeName(item.name);struct stat st{};
                if(item.name.isEmpty()||item.name=="."||item.name==".."||item.name.contains('/')||
                   item.name.contains(QChar(0))||QFile::decodeName(native)!=item.name||
                   ::fstatat(lease->root,native.constData(),&st,AT_SYMLINK_NOFOLLOW)!=0||st.st_uid!=::geteuid()||
                   (item.directory?!S_ISDIR(st.st_mode):!S_ISREG(st.st_mode))){
                    finish("Archive export changed before drag");return;
                }
                expectedNames.insert(item.name);urls.append(QUrl::fromLocalFile(lease->filePath(item.name)));
            }
            const auto entries=QDir(lease->path()).entryList(QDir::AllEntries|QDir::NoDotAndDotDot|QDir::Hidden|QDir::System);
            const QSet<QString> actualNames(entries.cbegin(),entries.cend());
            if(actualNames!=expectedNames||lease->exportIdentity()!=destinationIdentity){finish("Archive export directory changed before drag");return;}
            lease->used=bytes;lease->nodes=nodes;finish();
        });
        connect(&worker,&QProcess::errorOccurred,this,[this](QProcess::ProcessError error){
            if(error==QProcess::FailedToStart)finish(worker.errorString());
        });
    }
    ~ArchiveDragJob() override {
        // QProcess destruction may synchronously finish a still-running
        // child. Its captured callbacks are members destroyed before the
        // worker, so disconnect while every member is still alive. The
        // worker destructor still retires the process before lease cleanup.
        worker.disconnect(this);
        if(stream)stream->finish(false);
    }
    void start(){
        const auto owner=QPointer<ArchiveDragJob>(this);
        // The optional native index explicitly rejects nested archives.
        // Do not spawn a streaming helper or create an empty mount for a
        // format already known to require bounded export.
        if(std::any_of(items.cbegin(),items.cend(),[](const ArchiveDragItem&item){return item.uri.count(QStringLiteral("!/"))>1;})){
            fallback();return;
        }
        stream=ArchiveStreamLease::begin(core,payload,
            [owner](QString mount){if(!owner)return;for(const auto&item:owner->items)
                owner->urls.append(QUrl::fromLocalFile(QDir(mount).filePath(item.name)));
                owner->finish();},
            [owner]{if(owner)owner->fallback();});
        if(!stream)fallback();
    }
    void cancel(){
        if(done)return;
        cancelled=true;
        if(worker.state()!=QProcess::NotRunning){
            // Let libarchive unwind its staged tree on cooperative
            // SIGTERM; a stuck private child is still bounded.
            worker.terminate();
            QTimer::singleShot(5000,this,[this]{if(cancelled&&worker.state()!=QProcess::NotRunning)worker.kill();});
        }else finish();
    }
};
