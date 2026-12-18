# Read-only File Name Search

- **ID:** `sa4c.files.name-search`
- **Version:** `1.0.0`
- **Category:** files
- **Interface:** POSIX shell wrapper (`sh`)
- **Dependency:** `python3`
- **Permissions:** Reads one explicitly named directory; no network, elevation, writes, or deletion.

## Usage

```sh
sh tools/files/file-search.sh . report
sh tools/files/file-search.sh ./Documents invoice 25
```

Searches only the immediate directory (not subdirectories) for names containing the supplied substring, case-insensitively. Reports matching entry names and types. Symlinks can be reported as symlinks but are never followed. Default result limit is 50; configurable from 1 to 200.

## Safety and limits

- Rejects a symbolic link as the target directory and rejects non-directories.
- Opens the target directory read-only and verifies its identity after opening.
- Scans at most 5,000 entries and displays at most 200 matches.
- Does not recurse, inspect file contents, or modify entries.
- No network access or privilege elevation.

## Limitations

- Requires Python 3.8+.
- This is a filename substring search, not full-text content search.
- Android/PRoot filesystem behavior may differ from conventional Linux.
- Standalone only; not yet integrated with the Android Tool Manager or terminal dispatcher.

## Tests

Run `sh tools/tests/test-file-search.sh`. Tests cover case-insensitive matching, deterministic output, bounded results, symlink classification, invalid input, and directory validation.
