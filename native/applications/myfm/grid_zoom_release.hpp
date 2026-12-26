#pragma once
#include <QApplication>
#include <QKeyEvent>
#include <QPointer>
#include <QWidget>
#include <QWindow>
#include <functional>
#include <utility>

namespace myfm_grid {
// Hovered grid wheel packets and keyboard focus may belong to different
// widgets. Observe only Control release/deactivation while a fractional
// remainder exists; no application-wide filter is left installed at idle.
class ZoomReleaseObserver final : public QObject {
    QPointer<QWidget> owner;
    std::function<void()> release;
    bool watching=false;
public:
    ZoomReleaseObserver(QWidget*window,std::function<void()> callback)
        :owner(window),release(std::move(callback)){}
    ~ZoomReleaseObserver() override {watch(false);}
    bool isWatching()const{return watching;}
    void watch(bool active){
        if(active==watching)return;
        auto*app=QCoreApplication::instance();
        watching=active&&app;
        if(!app)return;
        if(watching)app->installEventFilter(this);
        else app->removeEventFilter(this);
    }
protected:
    bool eventFilter(QObject*object,QEvent*event)override{
        if(event->type()==QEvent::KeyRelease){
            const auto*key=static_cast<QKeyEvent*>(event);
            if(key->key()==Qt::Key_Control&&!key->isAutoRepeat())release();
        }else if(event->type()==QEvent::WindowDeactivate&&owner&&
                 (object==owner.data()||object==owner->windowHandle()))release();
        return false; // Never consume or redirect the actual keyboard event.
    }
};
}
