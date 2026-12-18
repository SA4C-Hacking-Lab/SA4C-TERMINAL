package com.example.shell

/** One downloadable file from Alpine's `latest-releases.yaml`. */
data class ReleaseFile(val fileName: String, val sha256: String?)

object ReleaseIndex {

  /**
   * Finds the mini root filesystem tarball in Alpine's latest-releases.yaml. Accepts both the `iso:`
   * and `file:` key names and ignores everything it does not understand.
   */
  fun findMiniRootfs(yaml: String): ReleaseFile? {
    var flavor: String? = null
    var file: String? = null
    var sha: String? = null
    var found: ReleaseFile? = null

    fun flush() {
      val f = file
      if (found == null && f != null && (flavor == "alpine-minirootfs" || f.startsWith("alpine-minirootfs-"))) {
        found = ReleaseFile(f, sha)
      }
      flavor = null
      file = null
      sha = null
    }

    for (raw in yaml.lineSequence()) {
      val line = raw.trim()
      if (line == "-" || line == "---" || line.startsWith("- ")) {
        flush()
        if (line.startsWith("- ")) parseKey(line.removePrefix("- ").trim(), { k, v -> assign(k, v) { fl, fi, sh -> flavor = fl ?: flavor; file = fi ?: file; sha = sh ?: sha } })
        continue
      }
      parseKey(line) { k, v -> assign(k, v) { fl, fi, sh -> flavor = fl ?: flavor; file = fi ?: file; sha = sh ?: sha } }
    }
    flush()
    return found
  }

  private fun parseKey(line: String, sink: (String, String) -> Unit) {
    val idx = line.indexOf(':')
    if (idx <= 0) return
    sink(line.substring(0, idx).trim(), line.substring(idx + 1).trim().trim('"', '\''))
  }

  private fun assign(key: String, value: String, set: (String?, String?, String?) -> Unit) {
    when (key) {
      "flavor" -> set(value, null, null)
      "iso",
      "file" -> set(null, value, null)
      "sha256" -> set(null, null, value.lowercase())
    }
  }
}
