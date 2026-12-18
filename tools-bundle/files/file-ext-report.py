#!/usr/bin/env python3
"""Summarize regular-file extensions in one directory, without recursion."""
import os
import pathlib
import stat
import sys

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


def extension_for(name):
    # Treat dotfiles such as .env as extensionless; .config.json is .json.
    if name.startswith(".") and name.count(".") == 1:
        return "[no extension]"
    suffix = os.path.splitext(name)[1]
    return suffix.casefold() if suffix else "[no extension]"


def main(argv):
    if len(argv) != 2:
        print("Usage: file-ext-report.sh <directory>", file=sys.stderr)
        return 2
    fd = None
    try:
        fd = open_directory(argv[1])
        counts = {}
        files = 0
        scanned = 0
        truncated = False
        with os.scandir(fd) as iterator:
            for entry in iterator:
                scanned += 1
                if scanned > MAX_SCANNED:
                    truncated = True
                    break
                try:
                    mode = entry.stat(follow_symlinks=False).st_mode
                except OSError:
                    continue
                if stat.S_ISREG(mode):
                    files += 1
                    ext = extension_for(entry.name)
                    counts[ext] = counts.get(ext, 0) + 1
        print(f"Directory: {argv[1]}")
        print(f"Regular files analyzed: {files}")
        print("Extension counts:")
        for ext, count in sorted(counts.items(), key=lambda item: (-item[1], item[0])):
            print(f"{ext:20} {count}")
        if not counts:
            print("(no regular files found)")
        if truncated:
            print(f"[scan stopped at {MAX_SCANNED} entries; remaining entries were not examined]")
        return 0
    except (OSError, ValueError) as exc:
        print(f"File extension report error: {exc}", file=sys.stderr)
        return 1
    finally:
        if fd is not None:
            os.close(fd)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
