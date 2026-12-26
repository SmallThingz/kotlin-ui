# MyFM Qt frontend

Relocated from ItsMeSamey/myfm a39cc8ab9ca77cb514d41d2477f5baa2a563c1cf
under the accompanying MIT license. Include myfm.pri from the host project.
The host supplies its ui include directory (snapshot ABI, launch, file watch,
MTP transport and usage adapters), GIO and libmyfm_ui. The host package
runs tests/task_panel.cpp and tests/thumbnail_invalidation.cpp against this
same source tree and owns end-to-end tests requiring its binaries.
