#!/usr/bin/env python3
"""Read-only metadata and bounded text preview for one regular file."""
import datetime
import os
import pathlib
import stat
import sys

DEFAULT_PREVIEW = 1024
MAX_PREVIEW = 4096


def open_regular_file(raw_path):
    path = pathlib.Path(raw_path)
    try:
        before = path.lstat()
    except OSError as exc:
        raise ValueError(f"cannot inspect path: {exc}") from exc
    if stat.S_ISLNK(before.st_mode):
        raise ValueError("symbolic links are not followed")
    if not stat.S_ISREG(before.st_mode):
        raise ValueError("path must refer to a regular file")
    flags = os.O_RDONLY
    if hasattr(os, "O_NOFOLLOW"):
        flags |= os.O_NOFOLLOW
    try:
        fd = os.open(str(path), flags)
    except OSError as exc:
        raise ValueError(f"cannot open file safely: {exc}") from exc
    try:
        current = os.fstat(fd)
        if not stat.S_ISREG(current.st_mode):
            raise ValueError("opened path is not a regular file")
        if (before.st_dev, before.st_ino) != (current.st_dev, current.st_ino):
            raise ValueError("file changed while it was being opened; retry")
        return fd, path, current
    except Exception:
        os.close(fd)
        raise


def show_info(path, metadata):
    modified = datetime.datetime.fromtimestamp(
        metadata.st_mtime, datetime.timezone.utc
    ).isoformat()
    print(f"Path: {path}")
    print("Type: regular file")
    print(f"Size: {metadata.st_size} bytes")
    print(f"Modified (UTC): {modified}")
    print(f"Permissions: {stat.filemode(metadata.st_mode)}")


def show_preview(fd, limit):
    with os.fdopen(fd, "rb", closefd=True) as stream:
        sample = stream.read(limit + 1)
    clipped = len(sample) > limit
    sample = sample[:limit]
    if b"\x00" in sample:
        raise ValueError("preview refused: file appears to contain binary data")
    text = sample.decode("utf-8", errors="replace")
    sys.stdout.write(text)
    if text and not text.endswith("\n"):
        sys.stdout.write("\n")
    if clipped:
        print(f"[preview truncated at {limit} bytes]")


def main(argv):
    if len(argv) not in (3, 4):
        print("Usage: file-inspect.sh <info|preview> <file> [preview-bytes]", file=sys.stderr)
        return 2
    action, raw_path = argv[1], argv[2]
    if action not in {"info", "preview"}:
        print("Error: action must be info or preview", file=sys.stderr)
        return 2
    limit = DEFAULT_PREVIEW
    if action == "info" and len(argv) == 4:
        print("Error: info does not accept a preview size", file=sys.stderr)
        return 2
    if action == "preview":
        if len(argv) == 4:
            try:
                limit = int(argv[3], 10)
            except ValueError:
                print("Error: preview size must be an integer", file=sys.stderr)
                return 2
        if not 1 <= limit <= MAX_PREVIEW:
            print(f"Error: preview size must be between 1 and {MAX_PREVIEW}", file=sys.stderr)
            return 2
    try:
        fd, path, metadata = open_regular_file(raw_path)
        if action == "info":
            os.close(fd)
            show_info(path, metadata)
        else:
            show_preview(fd, limit)
        return 0
    except (OSError, ValueError) as exc:
        print(f"File inspection error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
