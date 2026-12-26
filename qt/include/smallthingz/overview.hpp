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
#include "scroll_style.hpp"

namespace smallthingz {
class OverviewScrollStyle final : public detail::ScrollStyle<QPalette::Window, false> {
public:
    using ScrollStyle::ScrollStyle;
};

// Card coordinates are relative to the scrolling content. Both top and
// bottom edges must be nondecreasing, including across adjacent rows.
struct OverviewViewport {
    QSize size;
    int toolbarHeight;
    int offset;
    static constexpr int closeSize = 19;

    int scrollWidth() const {
        return std::min(OverviewScrollStyle::extent(), std::max(0, size.width()/6));
    }
    QRect bounds() const {
        return {0, toolbarHeight, std::max(0, size.width()-scrollWidth()),
                std::max(0, size.height()-toolbarHeight)};
    }
    QRect map(QRect card) const {
        return card.translated(0, toolbarHeight-offset);
    }
    static QRect closeRect(QRect card) {
        const int extent = std::min({closeSize, card.width()/3, card.height()/2});
        if (extent < 7) return {};
        return {card.right()-extent+1, card.top(), extent, extent};
    }
    std::pair<int,int> visibleRange(const QList<QRect> &cards) const {
        const qint64 end = qint64(offset)+bounds().height();
        auto first = std::lower_bound(cards.cbegin(), cards.cend(), offset,
            [](const QRect &r, int y){ return r.bottom() < y; });
        auto last = std::lower_bound(first, cards.cend(), end,
            [](const QRect &r, qint64 y){ return r.top() < y; });
        return {int(first-cards.cbegin()), int(last-cards.cbegin())};
    }
    int indexAt(const QList<QRect> &cards, QPoint point) const {
        if (!bounds().contains(point)) return -1;
        const auto [first,last] = visibleRange(cards);
        for (int i=first; i<last; ++i)
            if (map(cards[i]).contains(point)) return i;
        return -1;
    }
};
} // namespace smallthingz
