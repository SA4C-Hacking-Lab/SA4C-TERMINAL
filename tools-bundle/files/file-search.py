#!/usr/bin/env python3
"""Find names by case-insensitive substring in one directory (non-recursive)."""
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


def classify(entry):
    try:
        mode = entry.stat(follow_symlinks=False).st_mode
    except OSError:
        return "unavailable"
    if stat.S_ISLNK(mode):
        return "symlink"
    if stat.S_ISDIR(mode):
        return "directory"
    if stat.S_ISREG(mode):
        return "file"
    return "other"


def main(argv):
    if len(argv) not in (3, 4):
        print("Usage: file-search.sh <directory> <name-substring> [max-results]", file=sys.stderr)
        return 2
    raw_path, query = argv[1], argv[2]
    if not query:
        print("Error: name-substring must not be empty", file=sys.stderr)
        return 2
    limit = 50
    if len(argv) == 4:
        try:
            limit = int(argv[3], 10)
        except ValueError:
            print("Error: max-results must be an integer", file=sys.stderr)
            return 2
    if not 1 <= limit <= MAX_RESULTS:
        print(f"Error: max-results must be between 1 and {MAX_RESULTS}", file=sys.stderr)
        return 2
    fd = None
    try:
        fd = open_directory(raw_path)
        matches = []
        scanned = 0
        truncated_scan = False
        with os.scandir(fd) as iterator:
            for entry in iterator:
                scanned += 1
                if scanned > MAX_SCANNED:
                    truncated_scan = True
                    break
                if query.casefold() in entry.name.casefold():
                    matches.append((entry.name, classify(entry)))
        matches.sort(key=lambda item: (item[0].casefold(), item[0]))
        print(f"Directory: {raw_path}")
        print(f"Name contains: {query}")
        shown = matches[:limit]
        for name, kind in shown:
            print(f"{kind:10} {name}")
        print(f"Matches shown: {len(shown)}")
        if len(matches) > limit:
            print(f"[results truncated; {len(matches) - limit} additional matches omitted]")
        if truncated_scan:
            print(f"[scan stopped at {MAX_SCANNED} entries; additional entries were not examined]")
        if not matches:
            print("No matching names found in the scanned entries.")
        return 0
    except (OSError, ValueError) as exc:
        print(f"File search error: {exc}", file=sys.stderr)
        return 1
    finally:
        if fd is not None:
            os.close(fd)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
