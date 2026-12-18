# Read-only Text Encoding Probe

Inspects at most the first 64 KiB of one explicitly named regular file and reports a cautious encoding/content assessment. It never prints the file's contents.

## Usage

```sh
sh tools/files/text-encoding-probe.sh <regular-file>
```

## Behavior and limitations

- Reads at most 65,536 bytes; large files are explicitly reported as sampled.
- Recognizes common UTF-8, UTF-16, and UTF-32 byte-order marks.
- For samples without a BOM, checks whether the inspected prefix is valid UTF-8 and applies a simple binary-like heuristic.
- Does not claim to identify every encoding; a valid UTF-8 sample does not prove the entire file is UTF-8.
- Rejects symbolic links and non-regular files; checks file identity and metadata before and after reading.
- Read-only, no network, no recursion, and no privilege elevation.
- Requires Python 3.8 or newer.
