#!/bin/sh
# Copies the runtime tool assets from a checkout of the tools repository into tools-bundle/.
# usage: scripts/sync-tools.sh /path/to/tools-repo
set -eu
SRC="${1:?usage: sync-tools.sh /path/to/tools-repo}"
DST="$(cd "$(dirname "$0")/.." && pwd)/tools-bundle"
[ -f "$SRC/registry/registry.json" ] || { echo "not a tools repo: $SRC/registry/registry.json missing" >&2; exit 1; }
rm -rf "$DST"; mkdir -p "$DST"
for d in registry core developer environment files network packages system utilities; do
  [ -d "$SRC/$d" ] && cp -r "$SRC/$d" "$DST/"
done
echo "tools-bundle updated from $SRC"
