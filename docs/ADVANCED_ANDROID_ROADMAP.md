# SA4C Advanced Android Edition — Engineering Roadmap

Status: Day 1 baseline audit
Target: Android only
Working branch: `second-edition`
Protected baseline: `main` must not be modified by this work.

## Product direction

SA4C is an Android-first advanced terminal and device-development workspace. The near-term goal is a reliable, modular Android application with a real PTY, managed Linux userlands, explicit permission handling, optional user-authorized ADB integration, root-capability detection/integration on already-rooted devices, defensive network diagnostics, developer toolchains, and system monitoring.

The app must never claim to have Android root when it only has PRoot's simulated root identity. It must not silently bypass Android security controls or attempt privilege escalation exploits. Root operations require an already-rooted device and explicit authorization through the installed root manager.

## Day 1 — verified baseline

Repository: `SA4C-Hacking-Lab/SA4C-TERMINAL`
Branch head audited: `d4da7b7ccc889393b40199d747033ca625368fb0`

### Existing foundation

- Kotlin + Jetpack Compose Android application; application ID `com.sa4c.liton`.
- Minimum SDK 24, compile SDK 36, target SDK 28.
- Terminal emulator and terminal view are separate Gradle modules.
- ShellViewModel owns PTY sessions, tabs, environment setup and background session coordination.
- LinuxInstaller installs a PRoot-based Linux userland and checksum-verifies downloaded components/rootfs when a checksum is available.
- Distro definitions currently include Alpine, Ubuntu, Debian and Kali.
- Kali rootfs choices currently include Minimal, Nano and Full.
- Native bootstrap is currently packaged for ARM64 only.
- RootBridge currently searches common `su` paths and exposes a root-command helper; detection of an `su` binary alone is not sufficient proof that a root request was approved or that a command ran with UID 0.
- Existing tests cover archive extraction/path traversal handling, release-index parsing, and rootfs source resolution.

### Risks and constraints to address

1. **Root capability verification:** distinguish `su` binary presence, root-manager authorization, successful command execution, and actual effective UID. Never label PRoot as device root.
2. **Target SDK trade-off:** target SDK 28 is an intentional legacy execution compatibility choice in the current build. It carries Android compatibility, security and distribution-policy implications. Do not change it casually; first design and test a supported native execution strategy.
3. **ABI coverage:** the native bootstrap asset is ARM64-only even though the PRoot distro resolver has additional ABI mappings. Report unsupported native bootstrap architectures accurately.
4. **Storage permissions:** legacy shared-storage permissions are present. Move toward scoped storage / Storage Access Framework where practical; request only permissions needed for a feature.
5. **Exported components:** audit exported receivers, caller authentication, replay resistance and token storage before enabling external automation.
6. **Long-running work:** verify foreground-service behavior and notification permission handling on current Android versions.
7. **Downloads and extraction:** preserve checksum validation, cancellation, safe archive extraction, atomic installation and clear recovery after interrupted downloads.
8. **Network tooling:** build defensive diagnostics for networks/devices the user owns or is authorized to assess. Do not build stealth, credential theft, exploit automation or unauthorized access features.

## Planned milestones

### M1 — Core reliability and security foundation
- Document app modules, process boundaries and runtime modes.
- Add a capability model: Standard, ADB-authorized, and Root-authorized.
- Add truthful capability reporting and structured diagnostics.
- Audit exported components, storage access, foreground services and command execution.
- Add unit tests for capability-state decisions and failure paths.

### M2 — Linux environment manager
- Stabilize install, update, launch, stop, backup and recovery flows.
- Make distro/variant/ABI support explicit.
- Add install integrity and storage preflight checks.
- Keep PRoot userland root clearly separate from Android device root.

### M3 — Root and ADB integration
- Root: detect candidate `su`, request authorization through the existing root manager, verify effective UID, apply timeouts and capture auditable results.
- ADB: use documented, user-enabled Android debugging routes and explicit pairing/authorization. No hidden ADB activation or permission bypass.
- Keep unsupported operations disabled with an explanation rather than pretending success.

### M4 — Defensive Security Lab
- Add local device diagnostics and safe network inventory/health checks.
- Require clear scope confirmation for scans and conservative rate limits.
- Provide readable findings, evidence and remediation guidance.

### M5 — Developer toolchains
- Improve Python, C/C++, Java and Rust workflows where Android ABI/storage constraints permit.
- Add reproducible package/toolchain installation and version reporting.

### M6 — System monitor and quality
- CPU, memory, storage, battery, process and app-session telemetry within Android's permitted APIs.
- Performance, stability, battery and storage testing on representative Android devices.
- Publish only builds that pass CI and documented smoke tests.

## Definition of done

- Build succeeds in GitHub Actions.
- Unit tests and lint checks pass or have explicitly documented, reviewed exceptions.
- Root/ADB capability status is verified, never inferred from a label or PRoot.
- No feature claims access beyond Android's actual permission model.
- Install/update/cancel/recovery flows are tested.
- Main branch remains unchanged; all development changes are isolated to `second-edition`.
- Release notes state device/ABI limitations and whether the APK is debug- or release-signed.

## Working protocol

Work incrementally. At the end of each task, report what changed, files touched, tests/build status, known limitations, and the next planned task. Continue only when the user sends “next”.

## Implementation log

### Day 2 — Root capability foundation
- Added structured Root access states and a non-destructive `su -c "id -u"` probe.
- Root is confirmed only when the authorized process exits successfully and reports effective UID 0.
- Added explicit Standard / ADB / Root availability policy and JVM tests.
- ADB transport and terminal command routing remain future work.

### Day 3 — Permission Center
- Added a Permission Center screen and app navigation destination.
- Root status is refreshed on demand using an IO coroutine; the UI reports the exact probe result.
- Standard mode is identified as the current execution context.
- ADB is reported as not connected because an authorized ADB bridge is not implemented yet.
- Root/ADB mode switching and command routing are intentionally not exposed as working controls until their execution paths are implemented and device-tested.


### Day 4 — Linux installer reliability
- Added a reusable storage preflight check with a clear available/required-space error.
- Require a valid 64-character SHA-256 digest for every downloaded rootfs; reject missing or malformed digests before extraction.
- Extract new rootfs archives into a sibling staging directory instead of deleting the existing distro first.
- Activate the staged environment through same-parent directory renames and preserve/restore a backup if activation fails.
- Remove incomplete download files after cancellation or network/write failures.
- Added JVM tests for storage checks, SHA-256 validation, staged replacement and backup recovery.
- Device-level install/upgrade/cancel tests and live distro mirror verification remain outstanding.

### Day 5 — Linux Environment Manager UI
- Added a dedicated Linux Environment Manager destination with per-distro installed/not-installed status.
- Added install actions, open actions for installed environments, installation progress/status, and a cancel control.
- Added a confirmation step before removing a distro; removal is limited to the app-managed distro rootfs and preserves the shared home directory.
- Connected the screen to the existing ShellViewModel installer state; no new privilege escalation or device-root behavior was introduced.
- Android UI/device smoke tests remain required; GitHub Actions result will be checked after this commit.

### Day 6 — CI regression correction
- Reviewed the Day 5 GitHub Actions failure instead of assuming the build had passed.
- The compiler pinpointed literal escaped newline characters accidentally inserted into the NavHost route declaration in `Sa4cApp.kt`.
- Replaced the malformed single-line text with valid Kotlin route declarations for Permission Center and Environment Manager.
- Kept all changes on `second-edition`; `main` remains protected.
- A fresh CI build is required to verify this correction; UI/device tests and backup/restore work remain pending.


### Day 7 — Environment storage visibility and installer marker correction
- Confirmed the latest Day 6 GitHub Actions workflow completed successfully on the current `second-edition` head.
- Added an IO-thread directory-size calculation for app-managed Linux root filesystems and displayed per-distro storage usage in Environment Manager.
- Corrected the installed-marker writer to store real newline-terminated values. The previous escaped-backslash form could make Kali's variant marker fail its equality check and trigger unnecessary reinstall attempts.
- Added a JVM test for storage-size calculation and missing-directory behavior.
- Backup/restore shell helpers are still not considered safe for general use: the current restore helper deletes the active rootfs before validating the archive. A staged, validated restore workflow remains pending; do not rely on the existing restore command for important data.
- Android device-level storage/performance checks remain outstanding.


### Day 8 — Safer Linux backup and staged restore scripts
- Reworked the backup helper to accept only the four supported distro IDs, write to a temporary partial file, validate gzip integrity, and publish the destination only after success.
- Documented that the backup contains the selected distro rootfs only; shared home files are intentionally excluded.
- Reworked restore to validate gzip integrity, reject absolute/parent-traversal archive entries, require the SA4C install marker, and extract into a separate staging directory before touching the active rootfs.
- The active rootfs is renamed to a recovery backup before activation; it is retained after success rather than automatically deleted. Failed activation attempts restore the previous directory when possible.
- Added JVM coverage for archive entry path validation.
- The shell helpers still depend on the distro shell having compatible `tar`, `gzip`, `awk`, and filesystem rename behavior. They have not yet been exercised on physical Android devices or with hostile archive fixtures; SAF picker integration and automated end-to-end restore tests remain future work.

### Day 9 — Protect the Actions-minute budget
- Audited the existing APK workflow and found that every push to `second-edition` triggered the full Android SDK/Gradle APK pipeline.
- Removed automatic push and pull-request triggers from the APK workflow. It is now manual-only through `workflow_dispatch`.
- Added a required `confirm_final_build` boolean gate, defaulting to false. The build job is skipped unless the user explicitly confirms an intentional APK build.
- Disabled cancel-in-progress for this workflow so an intentional final build is not cancelled by another queued run.
- This change prevents routine source commits from consuming the Actions runner budget. It does not itself validate Android compilation; the next intentional build remains deferred to the agreed final-build milestone.
- SAF backup/restore picker and a fully tested archive writer remain pending; no backup/restore feature is claimed complete by this workflow change.


### Day 10 — Tar archive extraction hardening
- Hardened the shared tar.gz extractor before it writes archive entries: every non-empty header must pass POSIX tar checksum verification, and archive paths are rejected if absolute, parent-traversing, NUL-containing, or backslash-confusing.
- Added configurable defensive ceilings for entry count, individual entry size, total expanded bytes, and tar metadata size. Defaults are sized for large Linux rootfs images rather than disabling substantial distro support.
- Tightened hard-link handling: link targets must be safe relative archive paths, remain canonically inside the extraction root, and must not resolve through an existing symbolic link.
- Added unit coverage for checksum validation, tampered/malformed headers, and path edge cases.
- This is a security prerequisite, not a claim that SAF backup/restore is finished. The existing shell restore helper still uses the system tar command and has not yet been replaced by a fully integrated SAF-driven transaction. Device testing and hostile archive fixture testing remain required.


### User-reported Android startup / branding correction
- Switched shell private-storage resolution to Android's canonical `Context.filesDir`, avoiding hand-built paths into any other package sandbox.
- Added the branded `sa` / `SA` command wrapper for managed Linux package operations; distro-specific package managers remain the implementation underneath (apt for Debian/Ubuntu, apk for Alpine).
- Updated command suggestions, startup aliases and quick help to present SA4C commands rather than `pkg`.
- Made the Linux environment install panel explicitly dismissible; closing it does not trigger installation. Installation still starts only when the user taps a distro's Install action.
- The screenshot's exact `/data/data/com.termux` failure indicates a stale/incompatible native bootstrap asset or a bundled runtime component still carrying the upstream package path. The source now uses this app's own private files directory, but the bootstrap release asset must also be rebuilt and validated for `com.sa4c.liton`; this code change alone cannot rewrite a prebuilt binary/archive. Build-time validation is added separately before a new APK is accepted.
- No physical-device verification has been performed in this change.


### Native bootstrap hardening follow-up
- Replaced unbounded SYMLINKS.txt extraction with a bounded reader (16 MiB maximum), compatible with the app's minimum Android API level.
- Added rejection of absolute, NUL-containing, blank and duplicate symlink records, and use the filesystem abstraction when checking link collisions.
- Expanded NativeBootstrapTest fixtures to include the required second-stage script and a valid relative symlink; added a malicious absolute-target case.
- Strengthened APK packaging gates: ZIP CRC/integrity is checked, executable Bash and sh, second-stage setup script and symlink metadata must exist before packaging. The app still installs the bundled archive automatically on first launch when the asset is present, then starts the interactive Bash PTY.
- Important architecture note: the native package builder still derives packages from the pinned upstream Termux package build system with the SA4C application ID substituted. This provides a mature Android-compatible package ecosystem, but it is not yet an independently maintained SA4C package source/fork. Internal upstream path names and library identifiers remain in the runtime; they must not appear as SA4C user-facing branding. A truly independent SA4C package source requires a maintained fork and reproducible source migration, not a cosmetic rename.
- Validation status: source and tests were updated, but Gradle unit tests, bootstrap package build, Android device installation and interactive PTY execution have not yet been run. Do not mark the native bootstrap as production-verified or claim superiority over Termux until these gates pass.
