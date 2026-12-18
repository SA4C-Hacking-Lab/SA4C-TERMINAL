#!/usr/bin/env python3
"""Count bytes and logical lines in one explicitly named regular file."""
import argparse
import os
import stat
import sys

CHUNK_SIZE = 1024 * 1024


def same_snapshot(left, right):
    return (
        left.st_dev, left.st_ino, left.st_size,
        getattr(left, "st_mtime_ns", int(left.st_mtime * 1e9)),
        getattr(left, "st_ctime_ns", int(left.st_ctime * 1e9)),
    ) == (
        right.st_dev, right.st_ino, right.st_size,
        getattr(right, "st_mtime_ns", int(right.st_mtime * 1e9)),
        getattr(right, "st_ctime_ns", int(right.st_ctime * 1e9)),
    )


def count_file(path):
    try:
        before = os.lstat(path)
        if stat.S_ISLNK(before.st_mode):
            raise ValueError("symbolic links are not accepted")
        if not stat.S_ISREG(before.st_mode):
            raise ValueError("target is not a regular file")

        flags = os.O_RDONLY
        if hasattr(os, "O_NOFOLLOW"):
            flags |= os.O_NOFOLLOW
        if hasattr(os, "O_CLOEXEC"):
            flags |= os.O_CLOEXEC
        fd = os.open(path, flags)
        try:
            opened = os.fstat(fd)
            if not stat.S_ISREG(opened.st_mode) or not same_snapshot(before, opened):
                raise ValueError("file changed before it could be read")

            total_bytes = 0
            newline_count = 0
            last_byte = b""
            while True:
                chunk = os.read(fd, CHUNK_SIZE)
                if not chunk:
                    break
                total_bytes += len(chunk)
                newline_count += chunk.count(bytes([10]))
                last_byte = chunk[-1:]

            after = os.fstat(fd)
            if not same_snapshot(opened, after):
                raise ValueError("file changed while it was being read")
            lines = newline_count + (1 if total_bytes and last_byte != bytes([10]) else 0)
            return total_bytes, lines
        finally:
            os.close(fd)
    except (OSError, ValueError) as exc:
        raise RuntimeError(str(exc)) from exc


def main():
    parser = argparse.ArgumentParser(
        description="Count bytes and logical lines in one regular file (read-only)."
    )
    parser.add_argument("file", help="explicit path to one regular file")
    args = parser.parse_args()
    try:
        size, lines = count_file(args.file)
    except RuntimeError as exc:
        print("ERROR: {}".format(exc), file=sys.stderr)
        return 1
    print("Bytes: {}".format(size))
    print("Lines: {}".format(lines))
    return 0


if __name__ == "__main__":
    sys.exit(main())
