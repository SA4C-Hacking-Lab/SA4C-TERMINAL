package com.example.shell

import java.io.File

/** Resolves HTML documents only from SA4C-managed private storage. */
object HtmlPreviewPolicy {
  const val MAX_HTML_BYTES = 2L * 1024L * 1024L

  fun resolve(filesDir: File, requestedPath: String?): File? {
    if (requestedPath.isNullOrBlank() || requestedPath.indexOf('\u0000') >= 0) return null
    val home = File(filesDir, "home").canonicalFile
    val raw = when {
      requestedPath.startsWith("/sa4c-home/") ->
        File(home, requestedPath.removePrefix("/sa4c-home/"))
      requestedPath.startsWith("/home/sa4c/") ->
        File(home, requestedPath.removePrefix("/home/sa4c/"))
      else -> File(requestedPath)
    }
    val file = try { raw.canonicalFile } catch (_: Exception) { return null }
    val distroRoot = try { File(filesDir, "distro").canonicalFile } catch (_: Exception) { return null }
    fun inside(root: File): Boolean = file.path.startsWith(root.path + File.separator)
    if (!file.isFile || (!inside(home) && !inside(distroRoot))) return null
    if (!file.name.endsWith(".html", true) && !file.name.endsWith(".htm", true)) return null
    if (file.length() > MAX_HTML_BYTES) return null
    return file
  }
}
