# JSON Checker and Formatter

- **ID:** `sa4c.utilities.json-tool`
- **Version:** `1.0.0`
- **Category:** utilities
- **Interface:** POSIX shell wrapper (`sh`)
- **Dependency:** `python3`
- **Permissions:** Reads one explicitly named file or standard input; no network access, elevation, or file writes.

## Usage

```sh
sh tools/utilities/json-tool.sh check data.json
sh tools/utilities/json-tool.sh format data.json
cat data.json | sh tools/utilities/json-tool.sh check -
cat data.json | sh tools/utilities/json-tool.sh format -
```

`check` validates JSON and prints a success message. `format` writes indented, key-sorted JSON to stdout. Neither command changes the input file. Input is limited to 10 MiB. Invalid JSON reports a line and column; missing files, invalid UTF-8, oversized input, and missing Python are reported as errors.

## Limitations

- Requires Python 3; no automatic installation.
- Formatting normalizes whitespace and sorts object keys; it does not preserve original key order or formatting.
- Output is sent to stdout. Redirecting it to a file is an explicit shell action by the caller.
- Not yet integrated with the Android Tool Manager or terminal dispatcher.

## Tests

Run `sh tools/tests/test-json-tool.sh`. The tests use temporary files and stdin and verify valid/invalid input, formatting, missing-file handling, and that formatting leaves the source unchanged.
