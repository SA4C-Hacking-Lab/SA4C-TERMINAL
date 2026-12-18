# Read-only Empty File Report

Lists zero-byte regular files in one explicitly named directory.

## Usage

```sh
sh tools/files/empty-file-report.sh path/to/directory
sh tools/files/empty-file-report.sh path/to/directory 25
```

The optional result limit defaults to 100 and cannot exceed 200. Scanning is limited to the first 5,000 directory entries. The report is non-recursive and does not read file contents.

## Safety

- Opens one explicit directory read-only and verifies its identity.
- Rejects symlink directory targets and never follows symlink entries.
- Reports regular files only; sockets, devices, directories, and symlinks are excluded.
- No writes, deletes, network access, or privilege elevation.
- A bounded scan may omit entries after the 5,000-entry cap.

## Requirements

Python 3.8+ and POSIX-compatible shell.

## Tests

Run `sh tools/tests/test-empty-file-report.sh`.
