#!/bin/sh
# SA4C-TERMINAL Go runner: a small wrapper around the installed Go toolchain.
set -eu
usage() {
  cat <<'USAGE'
SA4C Go Runner
Usage:
  sa4c-go help
  sa4c-go version
  sa4c-go run <file.go|package-directory> [program-arguments...]
Examples:
  sa4c-go run hello.go
  sa4c-go run ./cmd/myapp
  sa4c-go run hello.go --name SA4C
Requirements: Go must already be installed and available on PATH.
Module and toolchain auto-downloads are disabled; required dependencies must
already be available locally. The launched program is not network-sandboxed.
USAGE
}
fail() { printf 'sa4c-go: %s\n' "$*" >&2; exit 2; }
[ "$#" -gt 0 ] || { usage; exit 2; }
action=$1
shift
case "$action" in
  help|-h|--help) usage; exit 0 ;;
  version)
    command -v go >/dev/null 2>&1 || fail "Go is not installed or 'go' is not on PATH."
    exec go version
    ;;
  run)
    [ "$#" -ge 1 ] || { usage >&2; fail "missing Go source file or package directory."; }
    target=$1
    shift
    command -v go >/dev/null 2>&1 || fail "Go is not installed or 'go' is not on PATH."
    [ -e "$target" ] || fail "target does not exist: $target"
    if [ -d "$target" ]; then
      [ -r "$target" ] || fail "package directory is not readable: $target"
    else
      [ -f "$target" ] || fail "target is not a regular Go source file or directory: $target"
      case "$target" in
        *.go) [ -r "$target" ] || fail "source file is not readable: $target" ;;
        *) fail "source file must have a .go extension: $target" ;;
      esac
    fi
    # Preserve argument boundaries and prohibit automatic dependency/toolchain downloads.
    GOPROXY=off GOSUMDB=off GOTOOLCHAIN=local exec go run "$target" "$@"
    ;;
  *) usage >&2; fail "unknown command: $action" ;;
esac
