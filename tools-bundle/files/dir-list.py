#!/usr/bin/env python3
"""List one directory with bounded scanning and without following symlinks."""
import os
import pathlib
import stat
import sys

DEFAULT_LIMIT = 100
MAX_LIMIT = 500
MAX_SCANNED = 5000


def open_directory(raw_path):
    path = pathlib.Path(raw_path)
    try:
        before = path.lstat()
    except OSError as exc:
        raise ValueError(f"cannot inspect directory: {exc}") from exc
    if stat.S_ISLNK(before.st_mode):
        raise ValueError("symbolic-link directories are not followed")
    if not stat.S_ISDIR(before.st_mode):
        raise ValueError("path must refer to a directory")
    flags = os.O_RDONLY
    if hasattr(os, "O_DIRECTORY"):
        flags |= os.O_DIRECTORY
    if hasattr(os, "O_NOFOLLOW"):
        flags |= os.O_NOFOLLOW
    try:
        fd = os.open(str(path), flags)
    except OSError as exc:
        raise ValueError(f"cannot open directory safely: {exc}") from exc
    try:
        current = os.fstat(fd)
        if not stat.S_ISDIR(current.st_mode):
            raise ValueError("opened path is not a directory")
        if (before.st_dev, before.st_ino) != (current.st_dev, current.st_ino):
            raise ValueError("directory changed while it was being opened; retry")
        return fd
    except Exception:
        os.close(fd)
        raise


def entry_kind(entry):
    try:
        info = entry.stat(follow_symlinks=False)
    except OSError:
        return "unavailable"
    mode = info.st_mode
    if stat.S_ISLNK(mode):
        return "symlink"
    if stat.S_ISDIR(mode):
        return "directory"
    if stat.S_ISREG(mode):
        return "file"
    return "other"


def main(argv):
    if len(argv) not in (2, 3):
        print("Usage: dir-list.sh <directory> [max-entries]", file=sys.stderr)
        return 2
    raw_path = argv[1]
    limit = DEFAULT_LIMIT
    if len(argv) == 3:
        try:
            limit = int(argv[2], 10)
        except ValueError:
            print("Error: max-entries must be an integer", file=sys.stderr)
            return 2
    if not 1 <= limit <= MAX_LIMIT:
        print(f"Error: max-entries must be between 1 and {MAX_LIMIT}", file=sys.stderr)
        return 2
    fd = None
    try:
        fd = open_directory(raw_path)
        entries = []
        scanned = 0
        scan_truncated = False
        with os.scandir(fd) as iterator:
            for entry in iterator:
                scanned += 1
                if scanned > MAX_SCANNED:
                    scan_truncated = True
                    break
                entries.append(entry)
        entries.sort(key=lambda item: (item.name.casefold(), item.name))
        print(f"Directory: {raw_path}")
        shown = entries[:limit]
        for entry in shown:
            print(f"{entry_kind(entry):10} {entry.name}")
        print(f"Entries shown: {len(shown)}")
        if len(entries) > limit:
            print(f"[listing truncated; {len(entries) - limit} scanned entries omitted]")
        if scan_truncated:
            print(f"[scan stopped at {MAX_SCANNED} entries; additional entries were not examined]")
        return 0
    except (OSError, ValueError) as exc:
        print(f"Directory listing error: {exc}", file=sys.stderr)
        return 1
    finally:
        if fd is not None:
            os.close(fd)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
