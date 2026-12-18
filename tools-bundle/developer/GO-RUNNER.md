# Go Language Runner

## Purpose
`sa4c-go` is a minimal wrapper for running Go source files and package directories in the current terminal environment. It delegates compilation and execution to the Go toolchain already installed there.

## Requirements
- A compatible Go toolchain for the active Android/Linux userspace.
- The `go` executable available on `PATH`.
- Read access to the selected source file or package directory.
- Required Go modules and toolchain already available locally.

The runner does not install Go or download/select a toolchain. Installation is environment-specific and remains the user's choice.

## Installation
The repository stores this script as a portable shell file. Run it with `sh`, or copy it to a user-owned PATH directory, name it `sa4c-go`, and make it executable with `chmod +x sa4c-go`.

## Usage
```sh
sh tools/developer/go-runner.sh help
sh tools/developer/go-runner.sh version
sh tools/developer/go-runner.sh run hello.go
sh tools/developer/go-runner.sh run ./cmd/example
sh tools/developer/go-runner.sh run hello.go --flag value
```
- A `.go` file is passed as one argument to `go run`.
- A directory is passed as a Go package target. Module-based projects must be run in a valid module context.
- Arguments after the target are forwarded unchanged.
- Build errors and program exit status come from the Go toolchain.
- Module proxy, checksum database, and automatic toolchain downloads are disabled for `go run`; dependencies must already be cached or vendored.

## Security
- No `eval`, shell command concatenation, implicit `sudo`, remote source fetching, package installation, or PATH modification.
- The selected Go program runs with the current user's permissions. The wrapper does not sandbox the program; it may itself access the network or files permitted to that user.
- The wrapper validates target type and checks that Go is available.

## Android/Linux compatibility
This is a wrapper, not a compiler or Android runtime. Go must be installed and supported by the active environment. PRoot distributions may have architecture, libc, storage, or network constraints. Native Android API access, root access, and cross-compilation are not guaranteed.

## Tests
Run from the repository root:
```sh
sh tools/tests/test-go-runner.sh
```
The test uses a mock `go` executable to check argument forwarding, offline dependency settings, and error handling; it does not compile a real Go program. A real end-to-end run requires Go installed in the target environment.

## Status
Standalone wrapper implemented. No Android app integration or APK build is included. Do not describe the runner as end-to-end verified until both the automated wrapper tests and a real Go program run have succeeded in the target environment.
