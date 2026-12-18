# Read-only Directory Entry Counter

Counts immediate entries in one explicitly named directory and classifies them as regular files, directories, symbolic links, or other filesystem entries.

## Usage

```sh
sh tools/files/dir-entry-count.sh <directory>
```

## Behavior and limits

- Non-recursive; does not inspect child directory contents.
- Uses no-follow metadata checks, so symbolic links are counted as links and their targets are not inspected.
- Rejects a symbolic-link directory argument and non-directory paths.
- Opens the directory and verifies its device/inode identity before scanning.
- Scans at most 5,000 entries; reports when the scan is truncated.
- Does not read file contents, modify files, use the network, or elevate privileges.
- Requires Python 3.8 or newer.
