# Typed MyVid media panels

queue_effects.hpp owns queue/list and effect row widget construction. A typed
row-provider supplies one visible title and exact click token at a time; the
view never parses routes, source URLs, playlist identity or engine data. Reset
and value label wiring is local visual behavior; controller updates belong in
the app.

subtitle_search_panel.hpp owns only the visual retained search form, results,
page controls and button layout. The caller supplies visible initial values and
translated text. The current media identity, hash computation, external search,
account service, request generations and session ownership remain private app
logic. No auth values, network requests, file paths or real media in the
public module/tests. MIT; see LICENSE.txt.

subtitle_appearance_panel.hpp owns the visible appearance form and measured
scroll geometry, local RGB/hex editor and case-insensitive font filter. It
receives typed visible preferences and translated strings by value, without
owning persistence, media styling, source selection, popup placement or accept
callbacks. No account or media I/O. The owner retains the same settings actions.

settings_panels.hpp owns the pure speed/audio/subtitle delay displays and
paste queue editor. Timing hints receive visible values and text as before;
the caller keeps action wiring, exact media/time policy and reset behavior.
The paste editor receives only already formatted visible initial text; actual
clipboard MIME retrieval, strict URI parsing and queue operations remain
private. The fixture uses synthetic example.invalid strings only, never I/O.

menu_panels.hpp owns only the media-information plain-text form and the
cascade menu's visual row/scroll construction and measured geometry.
The app controls QAction trees, click/hover/keyboard event filtering, focus,
popup anchoring/stack lifetime, backend actions and GL. Explicit attachment
before owner polish and fitting afterward preserve the old sizing sequence.
