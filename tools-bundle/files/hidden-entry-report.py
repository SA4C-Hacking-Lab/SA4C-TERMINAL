#!/usr/bin/env python3
"""List hidden regular files and directories in one explicit directory."""
import os
import stat
import sys

MAX_SCANNED = 5000
MAX_RESULTS = 200


def main(argv):
    if len(argv) not in (2, 3):
        print("Usage: hidden-entry-report.sh <directory> [max-results]", file=sys.stderr)
        return 2
    try:
        limit = int(argv[2], 10) if len(argv) == 3 else 100
    except ValueError:
        print("Error: max-results must be an integer", file=sys.stderr)
        return 2
    if not 1 <= limit <= MAX_RESULTS:
        print("Error: max-results must be between 1 and {}".format(MAX_RESULTS), file=sys.stderr)
        return 2

    fd = None
    try:
        before = os.lstat(argv[1])
        if stat.S_ISLNK(before.st_mode):
            raise ValueError("symbolic-link directories are not followed")
        if not stat.S_ISDIR(before.st_mode):
            raise ValueError("path must refer to a directory")
        flags = os.O_RDONLY
        if hasattr(os, "O_DIRECTORY"):
            flags |= os.O_DIRECTORY
        if hasattr(os, "O_NOFOLLOW"):
            flags |= os.O_NOFOLLOW
        fd = os.open(argv[1], flags)
        opened = os.fstat(fd)
        if not stat.S_ISDIR(opened.st_mode) or (before.st_dev, before.st_ino) != (opened.st_dev, opened.st_ino):
            raise ValueError("directory changed while it was being opened; retry")

        matches = []
        scanned = 0
        truncated = False
        with os.scandir(fd) as entries:
            for entry in entries:
                scanned += 1
                if scanned > MAX_SCANNED:
                    truncated = True
                    break
                if not entry.name.startswith(".") or entry.name in (".", ".."):
                    continue
                try:
                    info = entry.stat(follow_symlinks=False)
                except OSError:
                    continue
                if stat.S_ISREG(info.st_mode):
                    kind = "file"
                elif stat.S_ISDIR(info.st_mode):
                    kind = "directory"
                else:
                    continue
                matches.append((entry.name, kind))
        matches.sort(key=lambda item: (item[0].casefold(), item[0]))
        print("Hidden entries: {}".format(len(matches)))
        for name, kind in matches[:limit]:
            print("{} [{}]".format(name, kind))
        if len(matches) > limit:
            print("[{} additional matches omitted]".format(len(matches) - limit))
        if truncated:
            print("[scan stopped at {} entries; remaining entries were not examined]".format(MAX_SCANNED))
        return 0
    except (OSError, ValueError) as exc:
        print("Hidden-entry report error: {}".format(exc), file=sys.stderr)
        return 1
    finally:
        if fd is not None:
            os.close(fd)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
