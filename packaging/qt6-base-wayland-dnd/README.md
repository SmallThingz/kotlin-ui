# Qt 6.12.1 Wayland document-portal drag-and-drop fix (Arch Linux)

This directory maintains the source-only local fix for an upstream Qt bug.
It is separate from application UI and must not be built into MyFM, MyWM or
other user applications. No Qt package binaries, signing keys, trust database
or user files are committed. This is not an official Arch package release.

## Problem and fix

Qt's Wayland URL receiving code re-requests the portal transfer key instead
of the directly advertised URI type when the document portal is unavailable
or fails. The sender also returns keys for partial/failed exports, and the
10 ms synchronous deadline is too short for a legitimate portal response.
The patch retains the original advertised URI/Firefox URL MIME for fallback,
requires every descriptor to be valid before submitting the export, publishes
only a completely successful nonempty transfer key, stops unsuccessful keys
asynchronously, and bounds synchronous calls to 250 ms with a shared 750 ms
export budget. Direct fallback does not confer access to sandboxed files.
No application workaround, dummy MIME, LD_PRELOAD or signature bypass.

## Exact source and packaging provenance

Use the original Arch package recipe at tag `6.12.1-2` from
<https://gitlab.archlinux.org/archlinux/packaging/packages/qt6-base/-/tree/6.12.1-2>.
Its `PKGBUILD` SHA-256 matches the official signed binary's BUILDINFO.
The baseline release installs Qt ABI 6.12.1; the local patched package uses
pkgrel 2.1 and retains the same ABI version, all original package dependencies,
compiler flags, stripping and LTO. Unrelated to this local fix, the original Arch recipe also applies
the exact Qt upstream commit `11155d6187f823c091e67d388bf049401069aef0`.
The exact upstream Qt tag is v6.12.1, tag object
`7ab0efbe11ba1c3cb6fb28d22742042d71b7c728`, commit
`5af1a37e31a869cd6eb8a73d82e2c71a450e6634`.
Do not substitute a moving branch or reapply this patch blindly to a new release.

Original public Arch files and the signed baseline package are available from
the URLs in SOURCES.sha256. Validate all exact SHA-256 values and verify the
official package's detached signature with the normal trusted Arch keyring.
The three Arch files stay at their original source, to avoid duplicating
third-party packaging across repositories. The `PKGBUILD.patch` delta only
adds the local patch as a checksummed source and increases pkgrel to 2.1.

## Reproduce the build off the user's PC

1. Obtain the exact original Arch recipe and both existing Arch patches from
   the URLs in SOURCES.sha256; verify them before applying any changes.
2. Copy `rebased.patch` beside the original PKGBUILD. Apply the checked delta:
   `patch -p1 < PKGBUILD.patch`. Confirm the derivative PKGBUILD SHA-256
   `b805f449e62c378a0bc7216c83c83cd99ca6c140332468e8630129f8dc2f045f`.
   The generated .SRCINFO hash is
   `e9a4a1ea86ca6344dad7eb5fb373255ee3624168ed218a71fc68572e3d5b4c63`.
3. Use an isolated Arch x86_64 build environment with the exact 319 package
   closure in the signed baseline .BUILDINFO and the dated official archive
   repository `https://archive.archlinux.org/repos/2026/12/12/`. Preserve the
   official makepkg/devtools x86_64 flags and options. Build the complete
   package using standard Arch packaging; do not selectively overwrite shared
   libraries in an installed system. Apply no signing-policy overrides.
4. Before deploying any derivative, compare package membership/ownership/modes
   and ABI (exports, symbol versions, SONAME, NEEDED, dynamic relocations),
   retain the official signed rollback package, and test real Wayland copies
   into a separate Qt application with no portal, failed portal, and working
   portal. For new versions revalidate the original bug and patch applicability.

The accepted local candidate was a full build with the exact 319 dependency
closure and the original devtools configuration; its final packaging tool was
makepkg 7.1.0, not the official devtools metadata. Its package SHA-256 is
`3c0f78dd4895cb0da373af3175a0d5fa8ef85bab1a191ddd87d8d36e5c662d60`.
This is a provenance pin, not an assertion that unrelated environments produce
byte-identical archives. All 5162 payload paths matched the signed baseline
except the two rebuilt libraries and regenerated SPDX inventory. The SPDX
inventory is generated before stripping/excluding intermediate static data,
as in the original recipe. ABI checks and 24 cloud synthetic tests passed.
An independent actual private native MyFM 0.1.0-54 / MyWM 0.1.0-54 test verified
32 exact bytes through each independent Qt receiver: absent service and
AddFiles error used the original URI fallback, successful 100 ms portal
retrieval preserved the granted path without fallback. Neither test accessed
real user documents or the active user's portal.

For broader portability or a newer Qt release, use the official upstream fix
when available and retire this local patch instead of maintaining duplicate
versions. No automatic installation or upgrade script is supplied.

## Attribution and licenses

The original Arch recipe maintains its existing maintainer and contributor
credits; the recipe delta retains those lines. The two Qt source files carry
existing copyrights of The Qt Company Ltd. (2016) and David Redondo (2026).
Their original SPDX expression is
`LicenseRef-Qt-Commercial OR LGPL-3.0-only OR GPL-2.0-only OR GPL-3.0-only`.
The local Qt patch is distributed under the applicable original Qt source
license terms, not the enclosing project's default application license.
See Qt's exact upstream source and LICENSES at
<https://github.com/qt/qtbase/tree/5af1a37e31a869cd6eb8a73d82e2c71a450e6634/LICENSES>.
Original notices remain unchanged when applying the patch.
