#!/bin/sh
# Read-only wrapper for the file line counter.
set -eu
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
exec python3 "$SCRIPT_DIR/file-line-count.py" "$@"
