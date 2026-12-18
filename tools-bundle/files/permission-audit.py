#!/usr/bin/env python3
"""Audit permission bits of immediate directory entries; never follows symlinks."""
import os
import pathlib
import stat
import sys

MAX_SCANNED = 5000
MAX_RESULTS = 200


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


def kind(mode):
    if stat.S_ISLNK(mode):
        return "symlink"
    if stat.S_ISDIR(mode):
        return "directory"
    if stat.S_ISREG(mode):
        return "file"
    return "other"


def main(argv):
    if len(argv) != 2:
        print("Usage: permission-audit.sh <directory>", file=sys.stderr)
        return 2
    fd = None
    try:
        fd = open_directory(argv[1])
        records = []
        scanned = 0
        truncated = False
        with os.scandir(fd) as iterator:
            for entry in iterator:
                scanned += 1
                if scanned > MAX_SCANNED:
                    truncated = True
                    break
                try:
                    info = entry.stat(follow_symlinks=False)
                except OSError:
                    continue
                mode = info.st_mode
                bits = stat.S_IMODE(mode)
                flags = []
                # Symlink permission bits are not meaningful on common POSIX
                # filesystems; do not report them as writable risks.
                if not stat.S_ISLNK(mode):
                    if bits & stat.S_IWOTH:
                        flags.append("WORLD-WRITABLE")
                    if bits & stat.S_IWGRP:
                        flags.append("GROUP-WRITABLE")
                records.append((entry.name, kind(mode), bits, ",".join(flags) or "-"))
        records.sort(key=lambda item: (item[0].casefold(), item[0]))
        print(f"Directory: {argv[1]}")
        print(f"Entries audited: {len(records)}")
        print("Mode   Type       Flags                 Name")
        for name, entry_type, bits, flags in records[:MAX_RESULTS]:
            print(f"{bits:04o}  {entry_type:10} {flags:21} {name}")
        if len(records) > MAX_RESULTS:
            print(f"[output limited to {MAX_RESULTS}; {len(records) - MAX_RESULTS} entries omitted]")
        risky = sum(1 for _, _, _, flags in records if flags != "-")
        print(f"Group/world-writable entries: {risky}")
        if truncated:
            print(f"[scan stopped at {MAX_SCANNED} entries; remaining entries were not examined]")
        return 0
    except (OSError, ValueError) as exc:
        print(f"Permission audit error: {exc}", file=sys.stderr)
        return 1
    finally:
        if fd is not None:
            os.close(fd)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
