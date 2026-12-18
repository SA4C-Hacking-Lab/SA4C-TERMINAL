# Read-only Symbolic Link Entry Report

Lists symbolic-link names in one explicitly named directory. It does not resolve links or inspect their targets.

## Usage

```sh
sh tools/files/symlink-entry-report.sh path/to/directory
sh tools/files/symlink-entry-report.sh path/to/directory 25
```

The optional result limit defaults to 100 and cannot exceed 200. Scanning is limited to the first 5,000 directory entries. The report is non-recursive.

## Safety

- Opens one explicit directory read-only and verifies its identity.
- Rejects a symbolic-link directory target.
- Uses no-follow metadata to identify links; target paths and contents are never read.
- No writes, deletes, network access, or privilege elevation.
- A bounded scan may omit entries after the 5,000-entry cap.

## Requirements

Python 3.8+ and POSIX-compatible shell.

## Tests

Run `sh tools/tests/test-symlink-entry-report.sh`.
