# Read-only File Inspector

- **ID:** `sa4c.files.inspect`
- **Version:** `1.0.0`
- **Category:** files
- **Interface:** POSIX shell wrapper (`sh`)
- **Dependency:** `python3`
- **Permissions:** Reads one explicitly named regular file; no network, elevation, writes, deletion, or recursive traversal.

## Usage

```sh
sh tools/files/file-inspect.sh info ./notes.txt
sh tools/files/file-inspect.sh preview ./notes.txt
sh tools/files/file-inspect.sh preview ./notes.txt 2048
```

`info` reports the path, regular-file type, byte size, UTC modification time, and permission bits. `preview` prints a bounded UTF-8 text preview (1–4096 bytes; default 1024). NUL-containing content is treated as binary and preview is refused. Invalid UTF-8 bytes are replaced for display.

## Safety behavior

- Symbolic links and non-regular files (directories, devices, FIFOs, sockets) are rejected.
- The file is opened read-only; where supported, the OS no-follow flag is used. File identity is checked between metadata inspection and open.
- Preview is bounded and does not modify the source.
- No recursive listing, network access, package installation, or privilege elevation.

## Limitations

- Requires Python 3.8+.
- File permissions and timestamps are reported as exposed by the host OS; Android/PRoot behavior may differ.
- This tool is standalone and is not yet connected to the Android Tool Manager or terminal dispatcher.

## Tests

Run `sh tools/tests/test-file-inspect.sh`. Tests use temporary files and verify metadata, bounded preview, binary rejection, symlink and directory rejection, invalid arguments, and missing-file handling.
