#!/bin/sh
# Read-only SHA-256 hashing wrapper.
set -eu
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
exec python3 "$SCRIPT_DIR/file-hash.py" "$@"
