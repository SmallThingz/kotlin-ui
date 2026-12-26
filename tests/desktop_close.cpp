#include "shared.hpp"
#include <QImage>
#include <QPainter>
#include <cassert>

int main() {
    static_assert(smallthingz::CONTROL_GAP_DP == 8);
    static_assert(smallthingz::SECTION_VERTICAL_DP == 12);
    const auto path = smallthingz::closePath();
    assert(path.fillRule() == Qt::WindingFill);
    for (int scale : {1, 2}) {
        QImage image(24 * scale, 24 * scale, QImage::Format_ARGB32_Premultiplied);
        image.setDevicePixelRatio(scale);
        for (QColor tint : {Qt::red, Qt::blue}) {
            image.fill(Qt::transparent);
            QPainter painter(&image);
            painter.setRenderHint(QPainter::Antialiasing);
            painter.fillPath(path, tint);
            painter.end();
            assert(image.pixelColor(12 * scale, 12 * scale) == tint);
            assert(image.pixelColor(17 * scale, 17 * scale).alpha() > 0);
            assert(image.pixelColor(20 * scale, 12 * scale).alpha() == 0);
        }
    }
}
