# MyVid transport and status overlay

player_chrome.hpp constructs the transport bar and status overlay with original
widget properties, margins, groups, clock/volume sizes and narrow/normal/wide
reflow. The caller supplies its timeline slider and translated visible labels.
Returned pointers borrow Qt children from its host; no model/controller exists
in this module.

The owner connects typed widget actions and handles model/clock/cache state,
event filters, focus, placement, tooltip/OSD timing and video GL blur. Reflow
moves the same widgets; it never creates duplicate buttons. The public offscreen
fixture checks widget identity, child ownership, button order, exact geometry,
hide/show, responsive transitions and scale 1/2. No real media.

MIT; see LICENSE.txt.
