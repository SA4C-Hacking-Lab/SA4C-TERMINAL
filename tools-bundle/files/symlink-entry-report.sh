#!/bin/sh
# Read-only wrapper for the symbolic-link entry report.
set -eu
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
exec python3 "$SCRIPT_DIR/symlink-entry-report.py" "$@"
