#!/usr/bin/env python3
"""Stream a SHA-256 digest for one explicitly named regular file."""
import hashlib
import os
import stat
import sys

CHUNK_SIZE = 1024 * 1024


def fail(message, code=2):
    print("ERROR: " + message, file=sys.stderr)
    return code


def hash_file(path):
    try:
        before = os.lstat(path)
    except OSError as exc:
        raise OSError("cannot inspect input: " + str(exc))
    if stat.S_ISLNK(before.st_mode):
        raise ValueError("symbolic links are not accepted")
    if not stat.S_ISREG(before.st_mode):
        raise ValueError("input must be a regular file")

    flags = os.O_RDONLY
    if hasattr(os, "O_CLOEXEC"):
        flags |= os.O_CLOEXEC
    if hasattr(os, "O_NOFOLLOW"):
        flags |= os.O_NOFOLLOW
    fd = os.open(path, flags)
    try:
        opened = os.fstat(fd)
        if not stat.S_ISREG(opened.st_mode):
            raise ValueError("opened input is not a regular file")
        if (opened.st_dev, opened.st_ino) != (before.st_dev, before.st_ino):
            raise ValueError("input changed while it was being opened")

        digest = hashlib.sha256()
        while True:
            chunk = os.read(fd, CHUNK_SIZE)
            if not chunk:
                break
            digest.update(chunk)

        after = os.fstat(fd)
        stable_before = (opened.st_dev, opened.st_ino, opened.st_size,
                         opened.st_mtime_ns, opened.st_ctime_ns)
        stable_after = (after.st_dev, after.st_ino, after.st_size,
                        after.st_mtime_ns, after.st_ctime_ns)
        if stable_before != stable_after:
            raise ValueError("input changed while it was being hashed")
        return digest.hexdigest()
    finally:
        os.close(fd)


def main(argv):
    if len(argv) != 2 or argv[1] in ("-h", "--help"):
        print("Usage: file-hash.sh <regular-file>")
        return 0 if len(argv) == 2 and argv[1] in ("-h", "--help") else 2
    path = argv[1]
    try:
        digest = hash_file(path)
    except (OSError, ValueError) as exc:
        return fail(str(exc))
    print("{}  {}".format(digest, os.path.basename(path)))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
