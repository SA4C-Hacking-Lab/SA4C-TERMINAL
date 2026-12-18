# Bootstrap status

## Implemented in source

- The Android first-run path can use a bundled bootstrap or download a remote ARM64 archive.
- The remote path follows GitHub Release HTTPS redirects and checks the manifest, app package ID, archive size and SHA-256 before staged extraction.
- The app is configured for `com.sa4c.liton`, ARM64, and the public `apt-aarch64` GitHub Release.
- Bootstrap failure details are kept in app-private `bootstrap.log`; the UI displays a short SA4C-branded message.

## Publishing

The existing **Build SA4C native runtime packages** workflow is manual. Leave its `packages` input empty to build the base bootstrap. On success it publishes:
- `bootstrap-aarch64.zip`
- `bootstrap-manifest.json`

The manifest includes the package ID, archive size and SHA-256. GitHub's automatically provided workflow token is used; no manually configured repository secrets or Pages settings are needed.

## Limitations and next verification

- The workflow has not yet been run after this change.
- No new bootstrap archive has been published or tested on a physical Android device.
- SHA-256 from a manifest hosted beside the archive detects corruption but does not provide independent publisher authenticity. Signed manifests can be added later.

Do not call the bootstrap fully operational until the workflow succeeds and first-install/device testing passes.
