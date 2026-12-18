#!/usr/bin/env python3
"""Read-only JSON validation and formatting utility."""
import json
import pathlib
import sys

MAX_BYTES = 10 * 1024 * 1024


def read_input(source):
    if source == "-":
        raw = sys.stdin.buffer.read(MAX_BYTES + 1)
        label = "<stdin>"
    else:
        path = pathlib.Path(source)
        # Read at most the configured limit plus one byte; never load an
        # arbitrarily large file into memory before checking its size.
        with path.open("rb") as stream:
            raw = stream.read(MAX_BYTES + 1)
        label = str(path)
    if len(raw) > MAX_BYTES:
        raise ValueError(f"input exceeds {MAX_BYTES} bytes")
    try:
        return raw.decode("utf-8"), label
    except UnicodeDecodeError as exc:
        raise ValueError(f"{label}: input is not valid UTF-8 at byte {exc.start}") from exc


def main(argv):
    if len(argv) != 3 or argv[1] not in {"check", "format"}:
        print("Usage: json-tool.sh <check|format> <file|->", file=sys.stderr)
        return 2
    action, source = argv[1], argv[2]
    try:
        content, label = read_input(source)
        value = json.loads(content)
        if action == "check":
            print(f"Valid JSON: {label}")
        else:
            print(json.dumps(value, ensure_ascii=False, indent=2, sort_keys=True))
        return 0
    except json.JSONDecodeError as exc:
        print(f"Invalid JSON: {label if 'label' in locals() else source}:{exc.lineno}:{exc.colno}: {exc.msg}", file=sys.stderr)
        return 1
    except (OSError, ValueError) as exc:
        print(f"JSON tool error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
