# SA4C-TERMINAL (app)

The Android app: terminal UI, proot Linux environments (Alpine, Ubuntu, Debian, Kali) and the `sa` package interface.

## Repository layout (4 repositories)

| Repository | Contents |
|---|---|
| **SA4C-TERMINAL** (this one) | Kotlin app, terminal-emulator, terminal-view, APK build workflow |
| **SA4C-PACKAGES** | package build recipes, bootstrap (`apt-aarch64` release), distro build |
| **SA4C-REPO** | signed package index, keys, repo publishing scripts |
| **SA4C-TOOLS** | your own tools + `registry/registry.json` |

## Tools in the app
`tools-bundle/` is a snapshot of the tools repository's runtime files (registry + entrypoints).
Refresh it with `scripts/sync-tools.sh /path/to/tools-repo` and commit the result.

## Bootstrap
`build-apk.yml` downloads `bootstrap-aarch64.zip` from the packages repository release `apt-aarch64`.
Default source: `SA4C-Hacking-Lab/SA4C-PACKAGES`. Override with the repository variable `PACKAGES_REPO` if the repo is renamed.

## Build
Run the "Build SA4C-TERMINAL APK" workflow (Actions tab) and confirm `confirm_final_build`.
