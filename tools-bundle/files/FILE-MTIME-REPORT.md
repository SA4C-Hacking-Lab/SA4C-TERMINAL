# Read-only File Modification-Time Report

- **ID:** `sa4c.files.mtime-report`
- **Version:** `1.0.0`
- **Category:** files
- **Interface:** POSIX shell wrapper (`sh`)
- **Dependency:** `python3`
- **Permissions:** Reads metadata for regular files in one explicitly named directory; no network, elevation, writes, or deletion.

## Usage

```sh
sh tools/files/file-mtime-report.sh .
sh tools/files/file-mtime-report.sh ./Downloads
sh tools/files/file-mtime-report.sh ./Downloads 10
```

Lists regular files in the immediate directory, newest modification time first. Timestamps are displayed in UTC using ISO 8601 format. The default output limit is 20; choose 1–100 explicitly. It does not recurse or read file contents. Symbolic links and non-regular entries are excluded.

## Safety and limits

- Rejects symbolic-link directory targets and does not follow symlink entries.
- Opens the target directory read-only and verifies its identity after opening.
- Examines at most 5,000 directory entries.
- Reads filesystem metadata only; file contents are never opened.
- No network access, privilege elevation, writes, or deletion.

## Limitations

- Requires Python 3.8+.
- Non-recursive: nested directories are not analyzed.
- Modification timestamps depend on filesystem clock and metadata behavior.
- Android/PRoot filesystem behavior may differ from conventional Linux.
- Standalone only; not yet integrated with the Android Tool Manager or terminal dispatcher.

## Tests

Run `sh tools/tests/test-file-mtime-report.sh`. Tests cover UTC timestamp formatting and ordering, result limits, symlink exclusion, non-recursion, empty directories, and invalid arguments.
