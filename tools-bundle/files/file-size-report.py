#!/usr/bin/env python3
"""Report the largest regular files in one directory without reading contents."""
import os
import pathlib
import stat
import sys

MAX_SCANNED = 5000
MAX_RESULTS = 100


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


def main(argv):
    if len(argv) not in (2, 3):
        print("Usage: file-size-report.sh <directory> [max-results]", file=sys.stderr)
        return 2
    limit = 20
    if len(argv) == 3:
        try:
            limit = int(argv[2], 10)
        except ValueError:
            print("Error: max-results must be an integer", file=sys.stderr)
            return 2
    if not 1 <= limit <= MAX_RESULTS:
        print(f"Error: max-results must be between 1 and {MAX_RESULTS}", file=sys.stderr)
        return 2
    fd = None
    try:
        fd = open_directory(argv[1])
        files = []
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
                if stat.S_ISREG(info.st_mode):
                    files.append((info.st_size, entry.name))
        files.sort(key=lambda item: (-item[0], item[1].casefold(), item[1]))
        shown = files[:limit]
        total_bytes = sum(size for size, _ in files)
        print(f"Directory: {argv[1]}")
        print(f"Regular files analyzed: {len(files)}")
        print(f"Total size of analyzed files: {total_bytes} bytes")
        print("Largest files:")
        for size, name in shown:
            print(f"{size:12} bytes  {name}")
        if not shown:
            print("(no regular files found)")
        if len(files) > limit:
            print(f"[results limited to {limit}; {len(files) - limit} additional files omitted]")
        if truncated:
            print(f"[scan stopped at {MAX_SCANNED} entries; remaining entries were not examined]")
        return 0
    except (OSError, ValueError) as exc:
        print(f"File size report error: {exc}", file=sys.stderr)
        return 1
    finally:
        if fd is not None:
            os.close(fd)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
