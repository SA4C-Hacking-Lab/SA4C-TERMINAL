# Third-party notices

`terminal-emulator/` and `terminal-view/` are vendored from the Termux project
(https://github.com/termux/termux-app), which releases these two libraries under the
Apache License 2.0 (derived from Jack Palevich's Terminal Emulator for Android).
License text: https://www.apache.org/licenses/LICENSE-2.0

Only these two library modules were used. Termux's GPLv3 app code was not copied.

`proot` v5.3.0 static binaries (GPLv2+) are downloaded at runtime from
https://github.com/proot-me/proot and verified against pinned SHA-256 checksums.
Alpine Linux is downloaded at runtime from dl-cdn.alpinelinux.org.

Colour themes in `app/src/main/assets/colors/` are from
https://github.com/termux/termux-styling, released under GPLv3 only
(https://www.gnu.org/licenses/gpl-3.0.html). Distributing an APK that includes them
is subject to that license.

The APK bundles the `proot` (GPL-2.0, https://github.com/termux/proot), `libtalloc` (GPL-3.0,
https://talloc.samba.org) and `libandroid-shmem` packages from https://packages.termux.dev,
downloaded at build time by `.github/fetch-proot.py`.
