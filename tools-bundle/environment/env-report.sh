#!/bin/sh
# Read-only, privacy-conscious runtime diagnostics for SA4C-TERMINAL.
set -u

printf '%s\n' 'SA4C Environment Report'
printf '%s\n' '-----------------------'

if command -v uname >/dev/null 2>&1; then
  printf 'Kernel / userspace: %s\n' "$(uname -srm 2>/dev/null || printf 'unavailable')"
else
  printf '%s\n' 'Kernel / userspace: uname unavailable'
fi

SHELL_VALUE=${SHELL:-unknown}
SHELL_NAME=${SHELL_VALUE##*/}
[ -n "$SHELL_NAME" ] || SHELL_NAME=unknown
printf 'Shell: %s\n' "$SHELL_NAME"
printf '%s\n' 'Current directory: not disclosed'

if command -v getprop >/dev/null 2>&1; then
  api="$(getprop ro.build.version.sdk 2>/dev/null || true)"
  release="$(getprop ro.build.version.release 2>/dev/null || true)"
  [ -n "$api" ] && printf 'Android API: %s\n' "$api" || printf '%s\n' 'Android API: unavailable'
  [ -n "$release" ] && printf 'Android release: %s\n' "$release" || printf '%s\n' 'Android release: unavailable'
else
  printf '%s\n' 'Android properties: getprop unavailable'
fi

for tool in go python3 node git pkg apt proot; do
  if command -v "$tool" >/dev/null 2>&1; then
    printf 'Dependency %-8s available\n' "$tool"
  else
    printf 'Dependency %-8s missing\n' "$tool"
  fi
done

printf '%s\n' 'Note: this report is read-only and intentionally omits environment variables, usernames, tokens, and private paths.'
