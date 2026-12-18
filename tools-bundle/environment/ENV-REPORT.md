# Environment Report

## Purpose
A read-only snapshot of basic runtime and tool availability for troubleshooting SA4C-TERMINAL environments.

## Usage
Run from the repository root:

    sh tools/environment/env-report.sh

## Output
Reports kernel/userspace name and architecture, active shell name, current working directory, Android API/release when getprop is available, and presence of selected development/runtime commands.

## Permissions and safety
- No root or elevation.
- No network access.
- No files created or modified.
- Does not print environment variables, usernames, tokens, HOME, or private key material.
- Does not install or update dependencies.

## Compatibility
Uses POSIX shell constructs and optional commands. Missing commands are reported as unavailable. Android properties are only queried when getprop exists.

## Tests
Run:

    sh tools/tests/test-env-report.sh

The test checks shell syntax and stable report headings. It does not certify every Android/PRoot distribution.
