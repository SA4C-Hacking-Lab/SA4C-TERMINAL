package com.example.shell

import java.io.File
import java.io.IOException

/** Pure preflight and checksum rules shared by the installer and JVM tests. */
object InstallSafety {
  private const val BYTES_PER_MB = 1024L * 1024L

  fun storageError(usableBytes: Long, requiredMb: Long): String? {
    if (requiredMb <= 0L || requiredMb > Long.MAX_VALUE / BYTES_PER_MB) {
      return "Invalid storage requirement."
    }
    val requiredBytes = requiredMb * BYTES_PER_MB
    if (usableBytes < requiredBytes) {
      val availableMb = usableBytes.coerceAtLeast(0L) / BYTES_PER_MB
      return "Not enough free storage: need about $requiredMb MB, available about $availableMb MB."
    }
    return null
  }

  fun isValidSha256(value: String?): Boolean =
    value != null && Regex("^[0-9a-fA-F]{64}$").matches(value)

  /**
   * Replace a rootfs only after staging extraction and configuration have succeeded.
   * The staging and target directories must share a parent/filesystem for rename to be atomic.
   */
  @Throws(IOException::class)
  fun replaceDirectoryAtomically(staging: File, target: File, backup: File) {
    val parent = target.parentFile ?: throw IOException("Rootfs target has no parent directory.")
    if (staging.parentFile?.canonicalFile != parent.canonicalFile ||
      backup.parentFile?.canonicalFile != parent.canonicalFile
    ) {
      throw IOException("Rootfs staging and backup must be beside the target.")
    }

    if (backup.exists() && !target.exists()) {
      if (!backup.renameTo(target)) throw IOException("Could not restore the previous Linux environment.")
    } else if (backup.exists()) {
      backup.deleteRecursively()
    }

    if (target.exists() && !target.renameTo(backup)) {
      throw IOException("Could not preserve the previous Linux environment.")
    }

    if (!staging.renameTo(target)) {
      if (backup.exists()) backup.renameTo(target)
      throw IOException("Could not activate the new Linux environment; previous data was restored when possible.")
    }

    backup.deleteRecursively()
  }

  /** Restore a preserved environment after an interrupted/failed replacement. */
  fun restoreBackupIfNeeded(target: File, backup: File) {
    if (!target.exists() && backup.exists()) backup.renameTo(target)
  }

  /** Rejects absolute paths, platform-confusing separators and parent-directory traversal. */
  fun isSafeArchiveEntry(name: String): Boolean {
    if (name.isEmpty() || name.indexOf('\u0000') >= 0 || name.startsWith("/")) return false
    var normalized = name.trimEnd('/')
    while (normalized.startsWith("./")) normalized = normalized.removePrefix("./")
    if (normalized.isEmpty() || normalized == ".") return true
    // A backslash is an ordinary character in Linux file names (systemd units use "\x2d"), so it is
    // accepted; ".." is still refused between either kind of separator.
    return normalized.split('/', '\\').none { it == ".." }
  }

  /** Verifies the POSIX tar header checksum (checksum bytes are treated as ASCII spaces). */
  fun isValidTarHeaderChecksum(header: ByteArray): Boolean {
    if (header.size != 512) return false
    val raw = String(header, 148, 8, Charsets.US_ASCII).trim(' ', '\u0000')
    if (raw.isEmpty() || raw.any { it !in '0'..'7' }) return false
    val expected = raw.toLongOrNull(8) ?: return false
    var actual = 0L
    for (i in header.indices) {
      actual += if (i in 148..155) 32L else (header[i].toInt() and 0xFF).toLong()
    }
    return actual == expected
  }

  /** Adds non-negative byte counts without allowing signed Long overflow. */
  internal fun saturatingAddBytes(totalBytes: Long, additionalBytes: Long): Long {
    val total = totalBytes.coerceAtLeast(0L)
    val additional = additionalBytes.coerceAtLeast(0L)
    return if (additional > Long.MAX_VALUE - total) Long.MAX_VALUE else total + additional
  }

  /** Returns the size of regular files below an app-managed environment directory. */
  fun directorySizeBytes(root: File): Long {
    if (!root.exists() || !root.isDirectory) return 0L
    var totalBytes = 0L
    root.walkTopDown().filter { it.isFile }.forEach { file ->
      val fileBytes = file.length().coerceAtLeast(0L)
      totalBytes = saturatingAddBytes(totalBytes, fileBytes)
    }
    return totalBytes
  }
}
