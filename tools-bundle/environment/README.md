# Environment Compatibility

Tools must inspect the active runtime rather than assume desktop Linux. SA4C-TERMINAL can run in Android app storage and Linux userspace/PRoot environments.

Record, where relevant:
- Android API level and device ABI.
- Shell and userspace implementation.
- Available command dependencies and versions.
- Read/write access to the active workspace.
- Whether networking is available.
- PRoot, libc, storage, and executable-format limitations.

Do not assume root, systemd, Docker, unrestricted external storage, or native Linux kernel features. Environment inspection should be read-only unless a tool explicitly documents and obtains consent for a change.
