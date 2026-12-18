# Read-only Permission Auditor

- **ID:** `sa4c.files.permission-audit`
- **Version:** `1.0.0`
- **Category:** files
- **Interface:** POSIX shell wrapper (`sh`)
- **Dependency:** `python3`
- **Permissions:** Reads metadata for entries in one explicitly named directory; no network, elevation, writes, or deletion.

## Usage

```sh
sh tools/files/permission-audit.sh .
sh tools/files/permission-audit.sh ./Documents
```

Displays permission mode, entry type, and whether each entry is group-writable or world-writable. It reports metadata only and does not change permissions. It scans only the immediate directory, never follows symlinks, examines at most 5,000 entries, and prints at most 200 rows.

## Safety and interpretation

- Symbolic-link targets are never followed; symlink mode is reported as metadata.
- Target directory symlinks and non-directories are rejected.
- No content reads, writes, chmod, ownership changes, network, or elevation.
- A writable permission bit is a review indicator, not proof of exploitability. Interpret results in the context of ownership, mount options, ACLs, and Android/PRoot behavior.

## Limitations

- Requires Python 3.8+.
- Non-recursive; nested directory contents are not audited.
- ACLs and effective access rights are not evaluated.
- Standalone only; not yet integrated with the Android Tool Manager or terminal dispatcher.

## Tests

Run `sh tools/tests/test-permission-audit.sh`. Tests cover permission reporting, writable-bit detection, symlink handling, non-recursion, and invalid targets.


## Symlink interpretation
Symlink entries are listed, but their displayed mode bits are informational
only. Symlink permission bits are not treated as group/world-writable risks;
the auditor does not follow the link to inspect its target.
