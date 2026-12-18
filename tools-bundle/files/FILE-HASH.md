# Read-only SHA-256 File Hasher

## Purpose

Computes a SHA-256 digest for one explicitly named regular file. It streams the file in fixed-size chunks, so memory use does not grow with file size.

## Usage

```sh
sh tools/files/file-hash.sh <regular-file>
sh tools/files/file-hash.sh --help
```

The output contains the lowercase SHA-256 digest and the supplied file's basename.

## Safety and permissions

- Reads exactly one explicitly named regular file.
- Rejects symbolic links, directories, and other non-regular files.
- Opens read-only and uses `O_NOFOLLOW` when the platform provides it.
- Verifies the opened file identity and checks for common concurrent modifications while hashing.
- Uses constant-size 1 MiB input chunks.
- Does not recurse, write files, access the network, or request elevated privileges.
- Hashing a very large file can take time; there is no artificial size limit.

## Dependencies

- Python 3.8 or newer
- POSIX-compatible shell wrapper

## Limitations

The before/after metadata check detects common concurrent modifications but cannot prove an immutable snapshot on every filesystem. A file can also change immediately after the final check. The digest describes the bytes read during this invocation.

## Tests

Run:

```sh
sh tools/tests/test-file-hash.sh
```
