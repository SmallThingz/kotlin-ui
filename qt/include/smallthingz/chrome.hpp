/*
MIT License

Copyright (c) 2026 ItsMeSamey

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

*/
#pragma once
#include <smallthingz/widgets.hpp>
#include <QApplication>
#include <QEvent>
#include "tooltip.hpp"
#include <algorithm>
#include <optional>

namespace smallthingz {
inline QColor chromeSurface(QPalette palette, QPalette::ColorGroup group)
{
    palette.setCurrentColorGroup(group);
    return surface(palette, Surface::Chrome).toRgb();
}
inline QColor chromeSurface(const QPalette &palette)
{
    return surface(palette, Surface::Chrome).toRgb();
}

inline QPalette contextMenuPalette(){
    auto palette=QApplication::palette("QMenu");
    const auto base=QApplication::palette();
    for(auto group:{QPalette::Active,QPalette::Inactive,QPalette::Disabled}){
        const auto surface=chromeSurface(base,group);
        for(auto role:{QPalette::Window,QPalette::Base,QPalette::Button})palette.setColor(group,role,surface);
    }
    return palette;
}
class ChromeMenu final:public QMenu{
public:
    explicit ChromeMenu(QWidget *parent):QMenu(parent){
        // A popup has an explicitly adjusted palette. Qt may not propagate
        // application palette changes to it as to an ordinary child widget.
        // Its owner still receives the platform/application notification;
        // watch only that owner for this short-lived popup's lifetime.
        if(parent)parent->installEventFilter(this);
        refreshChrome();
    }
    bool chromeRefreshPending() const{return refreshPending_||refreshing_;}
protected:
    bool event(QEvent *event)override{
        const bool result=QMenu::event(event);
        if(chromeEvent(event->type()))queueChromeRefresh();
        return result;
    }
    bool eventFilter(QObject *watched,QEvent *event)override{
        if(watched==parentWidget()&&chromeEvent(event->type()))queueChromeRefresh();
        return QMenu::eventFilter(watched,event);
    }
private:
    static bool chromeEvent(QEvent::Type type){
        switch(type){
        case QEvent::ApplicationPaletteChange:case QEvent::PaletteChange:
        case QEvent::ThemeChange:case QEvent::StyleChange:
        case QEvent::FontChange:case QEvent::ApplicationFontChange:
        case QEvent::ActivationChange:case QEvent::Show:return true;
        default:return false;
        }
    }
    void queueChromeRefresh(){
        // Apply after Qt has propagated the new palette/style. Coalesce a
        // burst of related events and ignore our own synchronous repolish.
        if(refreshing_||refreshPending_)return;
        refreshPending_=true;
        QMetaObject::invokeMethod(this,[this]{refreshPending_=false;refreshChrome();},Qt::QueuedConnection);
    }
    void refreshChrome(){
        if(refreshing_)return;
        refreshing_=true;
        const auto next=contextMenuPalette();
        const auto group=isActiveWindow()?QPalette::Active:QPalette::Inactive;
        const auto effective=palette();
        bool matching=true;
        for(auto g:{QPalette::Active,QPalette::Inactive,QPalette::Disabled})
            for(auto role:{QPalette::Window,QPalette::Base,QPalette::Button})
                matching&=effective.color(g,role)==next.color(g,role);
        if(!applied_||*applied_!=next||!matching){applied_=next;setPalette(next);}

        // Resolve the live theme roles when the popup's chrome changes.
        // Qt's stylesheet cache can retain a palette(window) brush across a
        // palette transition. Explicit current role values are regenerated
        // only on actual events, not at paint time or on an idle timer.
        // Keep native QMenu action/shortcut geometry and keyboard handling.
        const int iconGutter=std::max(24,QApplication::style()->pixelMetric(QStyle::PM_SmallIconSize,nullptr,this)+8);
        const auto surface=next.color(group,QPalette::Window).name();
        const auto edge=next.color(group,QPalette::Mid).name();
        const auto selected=next.color(group,QPalette::Highlight).name();
        const auto selectedText=next.color(group,QPalette::HighlightedText).name();
        const auto rules=QStringLiteral(
            "QMenu{background:%2;border:1px solid %3;border-radius:0;padding:0;}"
            "QMenu::item{border:0;border-radius:0;padding:4px 14px 4px %1px;background:%2;}"
            "QMenu::item:selected:enabled{background:%4;color:%5;}"
            "QMenu::icon{padding-left:4px;}"
            "QMenu::separator{height:1px;background:%3;margin:3px 8px;}")
            .arg(iconGutter).arg(surface,edge,selected,selectedText);
        const bool changed=styleSheet()!=rules;
        if(changed)setStyleSheet(rules);
        if(!matching||changed)update();
        refreshing_=false;
    }
    std::optional<QPalette> applied_;
    bool refreshing_=false,refreshPending_=false;
};

} // namespace smallthingz
