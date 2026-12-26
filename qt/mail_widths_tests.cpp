#include "mail_widths.hpp"

int main()
{
    for (int width = 0; width <= 4096; ++width)
        for (int font = 8; font <= 48; ++font)
            for (int tail : {0, 42, 8000})
                for (bool message : {true, false}) {
                    auto w = smallthingz::detail::mailWidths(width, font, tail, message);
                    if (w.sender + w.subject + w.trailing != width) return 1;
                    if (w.trailing < 0 || w.trailing > tail) return 1;
                    if (w.subject < width / 2) return 1;
                    if ((w.sender > 0) != (message && width >= 24 * font)) return 1;
                }
}
