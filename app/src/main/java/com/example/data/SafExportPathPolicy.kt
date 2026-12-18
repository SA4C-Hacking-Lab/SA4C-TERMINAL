package com.example.data

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Resolves an export source without allowing it to escape the app-managed home directory. */
internal object SafExportPathPolicy {
  fun source(homeDir: File, relativePath: String): File? {
    if (relativePath.isBlank()) return null
    val base = homeDir.canonicalFile
    val candidate = File(base, relativePath).canonicalFile
    if (!CanonicalPathPolicy.isWithin(base, candidate)) return null
    if (!candidate.isFile || !candidate.canRead()) return null
    return candidate
  }
}

/**
 * Exports a source file to a newly-created SAF document. If the provider cannot
 * open or finish the output stream, the incomplete document is deleted best-effort.
 */
internal object SafExportFileWriter {
  fun copy(
    source: File,
    openOutput: () -> java.io.OutputStream?,
    deleteDestination: () -> Unit,
  ): Boolean {
    return try {
      val expectedLength = source.length()
      val expectedModified = source.lastModified()
      val expectedDigest = source.inputStream().use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
          val count = input.read(buffer)
          if (count < 0) break
          digest.update(buffer, 0, count)
        }
        digest.digest()
      }
      val output = openOutput() ?: throw IOException("Unable to open SAF export output stream.")
      output.use { out ->
        source.inputStream().use { input ->
          val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
          var copied = 0L
          val copiedDigest = MessageDigest.getInstance("SHA-256")
          while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            copiedDigest.update(buffer, 0, count)
            copied += count
            if (copied > expectedLength) {
              throw IOException("SAF export source grew while it was being copied.")
            }
            out.write(buffer, 0, count)
          }
          if (copied != expectedLength ||
            source.length() != expectedLength ||
            source.lastModified() != expectedModified ||
            !copiedDigest.digest().contentEquals(expectedDigest)
          ) {
            throw IOException("SAF export source changed while it was being copied.")
          }
        }
        out.flush()
      }
      true
    } catch (_: Exception) {
      runCatching { deleteDestination() }
      false
    }
  }
}
