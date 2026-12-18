#!/usr/bin/env python3
"""Bounded, read-only text encoding probe; never prints file contents."""
import codecs
import os
import stat
import sys

SAMPLE_BYTES = 65536
BOMS = (
    (codecs.BOM_UTF32_LE, "UTF-32 LE BOM"),
    (codecs.BOM_UTF32_BE, "UTF-32 BE BOM"),
    (codecs.BOM_UTF8, "UTF-8 BOM"),
    (codecs.BOM_UTF16_LE, "UTF-16 LE BOM"),
    (codecs.BOM_UTF16_BE, "UTF-16 BE BOM"),
)


def open_regular_file(path):
    try:
        before = os.lstat(path)
    except OSError as exc:
        raise ValueError("cannot inspect file: {}".format(exc))
    if stat.S_ISLNK(before.st_mode):
        raise ValueError("symbolic links are not followed")
    if not stat.S_ISREG(before.st_mode):
        raise ValueError("path must refer to a regular file")
    flags = os.O_RDONLY
    if hasattr(os, "O_NOFOLLOW"):
        flags |= os.O_NOFOLLOW
    try:
        fd = os.open(path, flags)
    except OSError as exc:
        raise ValueError("cannot open file safely: {}".format(exc))
    try:
        current = os.fstat(fd)
        if not stat.S_ISREG(current.st_mode):
            raise ValueError("opened path is not a regular file")
        if (before.st_dev, before.st_ino) != (current.st_dev, current.st_ino):
            raise ValueError("file changed while it was being opened; retry")
        return fd, current
    except Exception:
        os.close(fd)
        raise


def classify(sample):
    for marker, label in BOMS:
        if sample.startswith(marker):
            return label, "BOM identifies the byte-order/encoding family; content was not decoded"
    if not sample:
        return "empty file", "no bytes available to inspect"
    decoder = codecs.getincrementaldecoder("utf-8")("strict")
    try:
        decoder.decode(sample, final=False)
        utf8 = "valid UTF-8 sample"
    except UnicodeDecodeError:
        utf8 = "not valid UTF-8 sample"
    controls = sum(1 for byte in sample if byte == 0 or (byte < 32 and byte not in (8, 9, 10, 12, 13)))
    binary_like = b"\x00" in sample or (controls / float(len(sample))) > 0.10
    return utf8, "binary-like sample" if binary_like else "no strong binary marker in sample"


def main(argv):
    if len(argv) != 2:
        print("Usage: text-encoding-probe.sh <regular-file>", file=sys.stderr)
        return 2
    fd = None
    try:
        fd, before = open_regular_file(argv[1])
        with os.fdopen(fd, "rb") as source:
            fd = None
            sample = source.read(SAMPLE_BYTES)
            after = os.fstat(source.fileno())
        if (before.st_dev, before.st_ino, before.st_size, before.st_mtime_ns) != (
            after.st_dev, after.st_ino, after.st_size, after.st_mtime_ns
        ):
            raise ValueError("file changed during inspection; result discarded")
        encoding, note = classify(sample)
        print("Text Encoding Probe (sample only):")
        print("File size: {} bytes".format(before.st_size))
        print("Bytes inspected: {}".format(len(sample)))
        print("Sample complete: {}".format("yes" if before.st_size <= SAMPLE_BYTES else "no"))
        print("Encoding assessment: {}".format(encoding))
        print("Content assessment: {}".format(note))
        print("Note: this is a bounded heuristic, not a definitive encoding detector.")
        return 0
    except (OSError, ValueError) as exc:
        print("Text encoding probe error: {}".format(exc), file=sys.stderr)
        return 1
    finally:
        if fd is not None:
            os.close(fd)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
