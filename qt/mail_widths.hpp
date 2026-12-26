#pragma once
#include <algorithm>

namespace smallthingz::detail {
struct MailWidths { int sender, subject, trailing; };

// Width includes inter-column padding. Keep the subject visible first.
constexpr MailWidths mailWidths(int width, int em, int preferredTail, bool message)
{
    const int tail = std::min(preferredTail, width / (message ? 4 : 2));
    const int sender = message && width >= 24 * em ? (width - tail) / 3 : 0;
    return {sender, width - sender - tail, tail};
}
}
