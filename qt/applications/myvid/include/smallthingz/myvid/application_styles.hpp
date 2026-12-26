// SPDX-License-Identifier: MIT
// Copyright (c) 2026 ItsMeSamey
#pragma once
#include <QString>

namespace smallthingz::myvid {

// Pure Qt presentation strings. The player owns popup placement, focus,
// event-filter wiring, visibility, lifetime and the GL blur behind the chrome.
inline QString applicationStyleSheet(){
 return QString::fromLatin1(R"MYVIDCSS(
QWidget#transport{background:transparent;border:0}
QPushButton#mediaTitle,QPushButton#timeEnd,QPushButton#speedControl{border:1px solid transparent;background:transparent;color:palette(window-text);padding:2px 5px}
QPushButton#mediaTitle{font-weight:600;text-align:center}
QPushButton#mediaTitle:hover,QPushButton#mediaTitle:pressed,QPushButton#mediaTitle:default,QPushButton#speedControl:hover,QPushButton#speedControl:pressed,QPushButton#speedControl:default,QPushButton#timeEnd:hover,QPushButton#timeEnd:pressed,QPushButton#timeEnd:default{background:transparent;color:palette(window-text)}
QPushButton#mediaTitle:focus,QPushButton#speedControl:focus,QPushButton#timeEnd:focus{border:1px solid palette(mid)}
QLabel#status,QLabel#time{color:palette(window-text)}
QPushButton{background:palette(button);color:palette(button-text);border:1px solid palette(mid);border-radius:5px;padding:7px 12px}
QPushButton:hover{background:palette(midlight)} QPushButton:pressed,QPushButton:default{background:palette(highlight);color:palette(highlighted-text)}
QLineEdit,QPlainTextEdit,QListWidget{background:palette(base);color:palette(text);border:1px solid palette(mid);border-radius:5px;padding:6px;selection-background-color:palette(highlight)}
QToolTip{color:palette(window-text);background:palette(window);border:1px solid palette(mid);padding:5px;border-radius:6px;}
QMenu{background:palette(window);color:palette(window-text);border:1px solid palette(mid);padding:5px}
QMenu::item{padding:7px 28px 7px 12px;border-radius:4px} QMenu::item:selected{background:palette(highlight);color:palette(highlighted-text)} QMenu::separator{height:1px;background:palette(mid);margin:5px 8px}
QSlider::groove:horizontal{height:4px;background:palette(mid);border-radius:2px}
QSlider::sub-page:horizontal{background:palette(highlight);border-radius:2px}
QSlider::handle:horizontal{background:palette(window-text);width:10px;margin:-3px 0;border-radius:5px}
)MYVIDCSS");
}
inline QString frostPopupStyleSheet(){
 return QString::fromLatin1(R"MYVIDCSS(QWidget#frostPopup{background:transparent;border:0;}QWidget#frostPopup QFrame,QWidget#frostPopup QScrollArea,QWidget#frostPopup QAbstractItemView,QWidget#frostPopup QLineEdit,QWidget#frostPopup QAbstractSpinBox,QWidget#frostPopup QPlainTextEdit,QWidget#popupViewport,QWidget#popupRows{background:transparent;border:0;}QWidget#frostPopup QPushButton{background:transparent;border:1px solid transparent;padding:5px 9px;border-radius:4px;}QWidget#frostPopup QPushButton[myvidMenuRow=true]{text-align:left;}QWidget#frostPopup QPushButton:focus:enabled{border:1px solid transparent;}QWidget#frostPopup QPushButton:hover:enabled,QWidget#frostPopup QAbstractItemView::item:hover:enabled,QWidget#frostPopup QPushButton:pressed:enabled,QWidget#frostPopup QAbstractItemView::item:selected{background:palette(highlight);color:palette(highlighted-text);}QWidget#frostPopup QLineEdit,QWidget#frostPopup QAbstractSpinBox{border:1px solid palette(mid);border-radius:4px;padding:3px 6px;}QWidget#frostPopup QLineEdit:focus,QWidget#frostPopup QAbstractSpinBox:focus,QWidget#frostPopup QPlainTextEdit:focus{background:palette(base);})MYVIDCSS");
}

} // namespace smallthingz::myvid
