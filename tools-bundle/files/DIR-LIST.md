# Read-only Directory Listing

- **ID:** `sa4c.files.directory-list`
- **Version:** `1.0.0`
- **Category:** files
- **Interface:** POSIX shell wrapper (`sh`)
- **Dependency:** `python3`
- **Permissions:** Reads one explicitly named directory; no network, elevation, writes, deletion, or recursion.

## Usage

```sh
sh tools/files/dir-list.sh .
sh tools/files/dir-list.sh ./Documents
sh tools/files/dir-list.sh ./Documents 50
```

Lists names and basic entry types (file, directory, symlink, other). Symbolic links are identified but never followed. The default output limit is 100 entries; an optional limit from 1 to 500 can be supplied. Entries are sorted by name.

## Safety behavior

- Rejects a symbolic link as the target directory and rejects non-directories.
- Opens the directory read-only; uses no-follow and directory flags where supported and verifies file identity after opening.
- Does not recurse, read file contents, or modify entries.
- Scans at most 5,000 entries and displays at most 500. If the scan limit is reached, the report explicitly says the remaining entries were not examined.

## Limitations

- Requires Python 3.8+.
- Names are printed as provided by the host; unusual control characters in filenames may affect terminal display.
- Android/PRoot filesystem behavior may differ from conventional Linux.
- Standalone only; not yet integrated with the Android Tool Manager or terminal dispatcher.

## Tests

Run `sh tools/tests/test-dir-list.sh`. Tests cover sorted listing, entry classification, output and scan bounds, symlink target rejection, file target rejection, and invalid limits.
