#!/usr/bin/env python3
"""Count immediate directory entries by type without following symlinks."""
import os
import stat
import sys

MAX_SCANNED = 5000


def open_directory(raw_path):
    try:
        before = os.lstat(raw_path)
    except OSError as exc:
        raise ValueError("cannot inspect directory: {}".format(exc))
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
        fd = os.open(raw_path, flags)
    except OSError as exc:
        raise ValueError("cannot open directory safely: {}".format(exc))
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


def main(argv):
    if len(argv) != 2:
        print("Usage: dir-entry-count.sh <directory>", file=sys.stderr)
        return 2
    fd = None
    counts = {"regular files": 0, "directories": 0, "symbolic links": 0, "other entries": 0}
    scanned = 0
    skipped = 0
    truncated = False
    try:
        fd = open_directory(argv[1])
        with os.scandir(fd) as entries:
            for entry in entries:
                scanned += 1
                if scanned > MAX_SCANNED:
                    truncated = True
                    break
                try:
                    info = entry.stat(follow_symlinks=False)
                except OSError:
                    skipped += 1
                    continue
                if stat.S_ISREG(info.st_mode):
                    counts["regular files"] += 1
                elif stat.S_ISDIR(info.st_mode):
                    counts["directories"] += 1
                elif stat.S_ISLNK(info.st_mode):
                    counts["symbolic links"] += 1
                else:
                    counts["other entries"] += 1
        print("Directory entry count (non-recursive):")
        for label in ("regular files", "directories", "symbolic links", "other entries"):
            print("{}: {}".format(label.capitalize(), counts[label]))
        total = sum(counts.values())
        print("Classified total: {}".format(total))
        print("Entries scanned: {}".format(min(scanned, MAX_SCANNED)))
        if skipped:
            print("Entries skipped (metadata unavailable): {}".format(skipped))
        if truncated:
            print("[scan stopped at {} entries; remaining entries were not examined]".format(MAX_SCANNED))
        return 0
    except (OSError, ValueError) as exc:
        print("Directory entry count error: {}".format(exc), file=sys.stderr)
        return 1
    finally:
        if fd is not None:
            os.close(fd)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
