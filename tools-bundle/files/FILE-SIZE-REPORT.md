# Read-only File Size Analyzer

- **ID:** `sa4c.files.size-report`
- **Version:** `1.0.0`
- **Category:** files
- **Interface:** POSIX shell wrapper (`sh`)
- **Dependency:** `python3`
- **Permissions:** Reads metadata for regular files in one explicitly named directory; no network, elevation, writes, or deletion.

## Usage

```sh
sh tools/files/file-size-report.sh .
sh tools/files/file-size-report.sh ./Downloads
sh tools/files/file-size-report.sh ./Downloads 10
```

Reports the number and combined byte size of regular files in the immediate directory, plus the largest files (20 by default; configurable from 1 to 100). It does not recurse or read file contents. Symbolic links and non-regular entries are excluded.

## Safety and limits

- Rejects symbolic-link directory targets and does not follow symlink entries.
- Opens the target directory read-only and verifies its identity after opening.
- Examines at most 5,000 directory entries.
- Reads only filesystem metadata; does not open regular file contents.
- No network access, privilege elevation, writes, or deletion.

## Limitations

- Requires Python 3.8+.
- Non-recursive: nested directories are not analyzed.
- Sizes are reported in bytes; filesystem metadata may change during a scan.
- Android/PRoot filesystem behavior may differ from conventional Linux.
- Standalone only; not yet integrated with the Android Tool Manager or terminal dispatcher.

## Tests

Run `sh tools/tests/test-file-size-report.sh`. Tests cover size ordering, total byte count, result limits, symlink exclusion, non-recursion, empty directories, and invalid arguments.
