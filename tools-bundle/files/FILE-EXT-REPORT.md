# Read-only File Extension Analyzer

- **ID:** `sa4c.files.extension-report`
- **Version:** `1.0.0`
- **Category:** files
- **Interface:** POSIX shell wrapper (`sh`)
- **Dependency:** `python3`
- **Permissions:** Reads one explicitly named directory; no network, elevation, writes, or deletion.

## Usage

```sh
sh tools/files/file-ext-report.sh .
sh tools/files/file-ext-report.sh ./Documents
```

Counts regular files by lowercase extension in the immediate directory. It does not recurse. Files with no extension (including simple dotfiles such as `.env`) are grouped as `[no extension]`. It reports counts, not file contents or file names.

## Safety and limits

- Rejects symbolic-link directory targets and does not follow symlink entries.
- Opens the directory read-only and verifies its identity after opening.
- Examines at most 5,000 directory entries.
- Counts regular files only; directories, symlinks, and special files are excluded.
- No network access, privilege elevation, file writes, or content reads.

## Limitations

- Requires Python 3.8+.
- Non-recursive: nested directories are not analyzed.
- Android/PRoot filesystem behavior may differ from conventional Linux.
- Standalone only; not yet integrated with the Android Tool Manager or terminal dispatcher.

## Tests

Run `sh tools/tests/test-file-ext-report.sh`. Tests cover extension grouping, case normalization, dotfiles, symlink exclusion, non-recursion, invalid targets, and empty directories.
