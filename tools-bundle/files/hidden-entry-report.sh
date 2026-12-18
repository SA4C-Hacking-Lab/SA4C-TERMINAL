#!/bin/sh
# Read-only wrapper for the hidden-entry report.
set -eu
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
exec python3 "$SCRIPT_DIR/hidden-entry-report.py" "$@"
