#pragma once
#include <QWidget>

// A focused widget can be a native viewport or editor inside either pane,
// not just the top-level filter or text browser. Prefer its pane over stale
// read state when collapsing the wide, three-pane mailbox.
namespace MailDesktopLayout {
inline bool containsFocus(const QWidget *pane, const QWidget *focus) {
    return pane && focus && (pane == focus || pane->isAncestorOf(focus));
}
inline bool compactReading(bool reading, const QWidget *focus,
                           const QWidget *feed, const QWidget *rail,
                           const QWidget *readerPane, bool hasMessage) {
    if (containsFocus(feed, focus) || containsFocus(rail, focus)) return false;
    if (containsFocus(readerPane, focus)) return hasMessage;
    return reading;
}
}
