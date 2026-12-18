#!/bin/sh
# Read-only wrapper for the empty-file report.
set -eu
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
exec python3 "$SCRIPT_DIR/empty-file-report.py" "$@"
