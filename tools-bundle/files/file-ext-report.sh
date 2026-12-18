#!/bin/sh
set -eu
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
if ! command -v python3 >/dev/null 2>&1; then
  echo "File extension report requires python3 on PATH" >&2
  exit 127
fi
exec python3 "$SCRIPT_DIR/file-ext-report.py" "$@"
