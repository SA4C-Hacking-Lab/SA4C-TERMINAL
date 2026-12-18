# Read-only File Line Counter

Counts bytes and logical lines in one explicitly named regular file.

## Usage

```sh
sh tools/files/file-line-count.sh path/to/file.txt
```

Output contains the byte count and logical line count. A final non-newline-terminated record counts as one line; an empty file has zero lines. The tool counts raw bytes and does not decode or print file contents.

## Safety and limits

- Opens one explicit file read-only; does not recurse, write, delete, or contact the network.
- Rejects symbolic links and non-regular files.
- Uses no-follow open flags where supported and verifies file identity before reading.
- Checks size and timestamps before and after streaming to detect common concurrent modifications.
- Reads in fixed 1 MiB chunks, so memory use does not grow with file size.
- A metadata check cannot provide an immutable filesystem snapshot on every platform; a file may change immediately after the final check.

## Requirements

- Python 3.8+
- POSIX-compatible shell for the wrapper

## Tests

```sh
sh tools/tests/test-file-line-count.sh
```

Tests cover empty files, newline and non-newline endings, multi-chunk input, symlink/directory/missing-file rejection, and source immutability.
