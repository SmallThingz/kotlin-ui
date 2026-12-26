# Use a verified UI source tree

Copy scripts/stage_ui.py unchanged into the app at the same path. Review and
version this one bootstrap file with the app so a clean build can verify the
archive before running any of its code. Compare the copy with upstream in CI.
Use Python 3.9+ on Linux. The helper never downloads anything.

After publication, review the full commit and the SHA-256 of its exact
SmallThingz/ui codeload tar.gz. Commit ui.lock in the app using these two
lowercase hex values (40 and 64 characters respectively).

```sh
printf '_ui_commit=%s\n_ui_sha256=%s\n' "$reviewed_commit" "$reviewed_sha256" > ui.lock
```

Keep smallthingz-ui-COMMIT.tar.gz next to ui.lock or set
SMALLTHINGZ_UI_ARCHIVE to an existing archive. In the app root run

```sh
SMALLTHINGZ_UI=$(python3 scripts/stage_ui.py) || exit 1
export SMALLTHINGZ_UI
```

Run before every build, including tests. Reconfigure after changing pins.
Keep the archive available even on warm runs. Treat the returned tree as
read-only and build out of tree. Files are source data without executable bits.
Use a private cache without symlink ancestors, parent references or concurrent
untrusted writers. A changed tree fails verification. Inspect it and use a
fresh --cache directory to recover. Limits are 32 MiB compressed, 64 MiB
expanded, 16 MiB per file and 4096 entries. Paths allow up to 32 components,
160 ASCII characters each and 512 total including the archive prefix.

## Arch

For a standalone app repository with PKGBUILD at its root, append to the
existing arrays and run the staging command in each function needing UI.
Keep ui.lock and the bootstrap in the app source distribution. Regenerate
.SRCINFO after pin changes. Prefetch the archive into SRCDEST for offline use.

```bash
source "${startdir:-$PWD}/ui.lock" || return 1
_ui_archive="smallthingz-ui-$_ui_commit.tar.gz"
source+=("$_ui_archive::https://codeload.github.com/SmallThingz/ui/tar.gz/$_ui_commit")
sha256sums+=("$_ui_sha256")
noextract+=("$_ui_archive")
makedepends+=(python)

build() {
    cd "$startdir" || return 1
    SMALLTHINGZ_UI=$(python3 scripts/stage_ui.py --archive "$srcdir/$_ui_archive" \
        --cache "$srcdir/ui-cache") || return 1
    export SMALLTHINGZ_UI
    # Run the application's build here.
}
```

## Build definitions

MyTerm can replace its file list with the shared qmake include. For MyFM
use the second alternative alone and include <chrome_metrics.hpp> instead
of a relative path into build/. MyTed can read SMALLTHINGZ_UI in Cargo
as before. Remove old fetch and extraction paths when switching.

```qmake
UI_ROOT = "$$(SMALLTHINGZ_UI)"
isEmpty(UI_ROOT): error(Stage UI before qmake)
!include("$$UI_ROOT/qt/widgets.pri"): error(Missing UI widgets)
# Header-only alternative to the include above
# INCLUDEPATH += "$$UI_ROOT/native/applications/myfm"
```

For CMake configure with -DSMALLTHINGZ_UI="$SMALLTHINGZ_UI" and use

```cmake
if(NOT SMALLTHINGZ_UI)
    message(FATAL_ERROR "Stage UI before configuring")
endif()
add_subdirectory("${SMALLTHINGZ_UI}/qt" "${CMAKE_CURRENT_BINARY_DIR}/widgets")
target_link_libraries(my_app PRIVATE SmallThingz::Widgets)
```
