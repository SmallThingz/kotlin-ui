# BetterMail native desktop presentation

Shared visual-only module extracted from BetterMail's Qt desktop package 16,
commit 6c30be9476aa019c7a516428d62967908c00a468. Apache-2.0 license and
original notices retained. The host supplies its live presentation settings
to the templated message-row delegate; this module owns no mailbox state,
account or credential storage, attachment I/O, process IPC or network.
It preserves the existing QListWidget stable selection key (UserRole + 5)
and row data/presentation contracts, compact pane focus rules, accessible
row text, native splitter keyboard control, and palette-derived artwork.

Include this directory once with CMake add_subdirectory; link
SmallThingz::BetterMailDesktop. The standalone project includes data-free
offscreen tests and a 2x-scale variant; no app core or accounts required.
