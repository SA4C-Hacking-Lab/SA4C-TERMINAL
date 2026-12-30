package com.example.shell

import android.content.Context
import android.net.Uri
import com.example.data.OneShotShellProcessRunner
import java.io.File
import java.io.IOException

/**
 * Imports and exports only the selected app-managed Linux rootfs.
 * Shared home files are deliberately excluded from these archives.
 */
class LinuxEnvironmentBackup(
  private val context: Context,
  private val installer: LinuxInstaller,
) {
  fun export(distro: Distro, destination: Uri) {
    val root = checkedRootfs(distro)
    val requiredSpace = InstallSafety.directorySizeBytes(root) + 32L * 1024L * 1024L
    if (context.cacheDir.usableSpace < requiredSpace) {
      throw IOException("Not enough temporary storage to safely create this backup.")
    }

    val script = File(installer.binDir, "sa4c-backup")
    if (!script.isFile) throw IOException("SA4C backup helper is not installed yet.")
    val archive = File(context.cacheDir, "sa4c-${distro.id}-backup.tar.gz")
    if (archive.exists() && !archive.delete()) throw IOException("Could not prepare a temporary backup file.")

    try {
      val result = OneShotShellProcessRunner.run(
        command = listOf("/system/bin/sh", script.absolutePath, distro.id, archive.absolutePath),
        workDir = context.filesDir,
        environment = mapOf(
          "SA4C_PREFIX" to installer.prefixDir.absolutePath,
          "HOME" to installer.homeDir.absolutePath,
          "PATH" to "/system/bin:/system/xbin:/vendor/bin",
        ),
        timeoutMillis = LinuxBackupProcessPolicy.TIMEOUT_MILLIS,
        maxOutputBytes = LinuxBackupProcessPolicy.MAX_OUTPUT_BYTES,
      )
      if (result.timedOut || result.exitCode != 0 || !archive.isFile || archive.length() == 0L) {
        throw IOException(LinuxBackupProcessPolicy.errorMessage(result))
      }

      val target = context.contentResolver.openOutputStream(destination, "w")
        ?: throw IOException("Could not open the selected backup destination.")
      target.use { out -> archive.inputStream().use { input -> input.copyTo(out, 64 * 1024) } }
    } finally {
      archive.delete()
    }
  }

  fun restore(distro: Distro, source: Uri) {
    val parent = File(context.filesDir, "distro").canonicalFile
    val root = checkedRootfs(distro)
    val staging = checkedChild(parent, "${distro.id}.restore-staging")
    val preserved = checkedChild(parent, "${distro.id}.pre-restore-backup")
    if (preserved.exists()) {
      throw IOException("A previous recovery backup already exists. Preserve it before importing another backup.")
    }

    if (staging.exists()) {
      throw IOException("A previous restore staging directory already exists. Inspect or move it before importing another backup.")
    }
    // mkdir() is atomic for this path: only clean up a directory created by this invocation.
    if (!staging.mkdir()) {
      throw IOException("Could not create the restore staging directory; it may already exist.")
    }
    val ownsStaging = true

    try {
      val input = context.contentResolver.openInputStream(source)
        ?: throw IOException("Could not open the selected backup file.")
      input.use {
        TarGz.extract(
          input = it,
          destDir = staging,
          fs = AndroidFs,
          maxEntries = 500_000,
          maxEntryBytes = 16L * 1024L * 1024L * 1024L,
          maxExpandedBytes = 64L * 1024L * 1024L * 1024L,
        )
      }
      val marker = File(staging, ".sa4c-installed")
      if (AndroidFs.readlink(marker) != null || !marker.isFile ||
        !marker.canonicalFile.toPath().startsWith(staging.canonicalFile.toPath())
      ) {
        throw IOException("The selected archive is not a valid SA4C environment backup.")
      }
      validateDistroIdentity(distro, staging)

      if (root.exists() && !root.renameTo(preserved)) {
        throw IOException("Could not preserve the current Linux environment; import was cancelled.")
      }
      if (!staging.renameTo(root)) {
        if (preserved.exists() && !preserved.renameTo(root)) {
          throw IOException("Could not activate the imported environment or recover the previous one.")
        }
        throw IOException("Could not activate the imported environment; the previous environment was restored.")
      }
    } catch (e: Exception) {
      if (ownsStaging) staging.deleteRecursively()
      throw e
    }
  }


  fun hasPreviousBackup(distro: Distro): Boolean {
    return try {
      val parent = File(context.filesDir, "distro").canonicalFile
      val preserved = checkedChild(parent, "${distro.id}.pre-restore-backup")
      val canonicalPreserved = preserved.canonicalFile
      val marker = File(canonicalPreserved, ".sa4c-installed")
      canonicalPreserved.parentFile == parent && canonicalPreserved.isDirectory &&
        AndroidFs.readlink(marker) == null && marker.isFile &&
        marker.canonicalFile.toPath().startsWith(canonicalPreserved.toPath())
    } catch (_: IOException) {
      // This is a UI visibility check: an unsafe or unreadable recovery path
      // should hide the rollback action rather than crash composition.
      false
    }
  }

  /**
   * Roll back the most recent import. The currently active rootfs is retained beside the
   * restored one so neither copy is silently discarded.
   */
  fun rollback(distro: Distro) {
    val parent = File(context.filesDir, "distro").canonicalFile
    val root = checkedRootfs(distro)
    val preserved = checkedChild(parent, "${distro.id}.pre-restore-backup")
    val replaced = checkedChild(parent, "${distro.id}.replaced-import")
    val canonicalPreserved = preserved.canonicalFile
    if (canonicalPreserved.parentFile != parent || !canonicalPreserved.isDirectory) {
      throw IOException("No preserved environment backup is available.")
    }
    if (replaced.exists()) {
      throw IOException("A previous imported environment is already preserved at ${replaced.name}. Move it elsewhere before another rollback.")
    }
    validateDistroIdentity(distro, canonicalPreserved)
    val marker = File(canonicalPreserved, ".sa4c-installed")
    if (AndroidFs.readlink(marker) != null || !marker.isFile ||
      !marker.canonicalFile.toPath().startsWith(canonicalPreserved.toPath())
    ) {
      throw IOException("The preserved environment backup is not valid.")
    }
    if (!root.renameTo(replaced)) {
      throw IOException("Could not preserve the currently active environment; rollback was cancelled.")
    }
    if (!canonicalPreserved.renameTo(root)) {
      if (!replaced.renameTo(root)) {
        throw IOException("Rollback failed and the active environment could not be put back. The preserved folders were left untouched.")
      }
      throw IOException("Rollback failed; the active environment was restored.")
    }
  }

  private fun validateDistroIdentity(distro: Distro, staging: File) {
    val release = File(staging, "etc/os-release")
    if (!release.isFile ||
      !release.canonicalFile.toPath().startsWith(staging.canonicalFile.toPath())
    ) {
      throw IOException("Backup is missing a safe Linux distribution identity file.")
    }
    val values = release.readLines().mapNotNull { line ->
      val key = line.substringBefore('=', "")
      if (key == "ID") key to line.substringAfter('=', "").trim().trim('"', '\'') else null
    }.toMap()
    val id = values["ID"]?.lowercase()
    val expected = when (distro) {
      Distro.ALPINE -> setOf("alpine")
      Distro.UBUNTU -> setOf("ubuntu")
      Distro.DEBIAN -> setOf("debian")
      Distro.KALI -> setOf("kali")
      Distro.FEDORA -> setOf("fedora")
      Distro.PARROT -> setOf("parrot", "debian")
      Distro.ARCH -> setOf("arch", "archarm")
    }
    if (id !in expected) {
      throw IOException("This archive is not a ${distro.title} backup (detected: ${id ?: "unknown"}).")
    }
  }

  private fun checkedChild(parent: File, name: String): File {
    val child = File(parent, name)
    if (child.canonicalFile.parentFile != parent || child.absoluteFile.toPath().normalize() != child.canonicalFile.toPath()) {
      throw IOException("Refusing to use a backup path redirected outside the app data directory.")
    }
    return child
  }

  private fun checkedRootfs(distro: Distro): File {
    val parent = File(context.filesDir, "distro").canonicalFile
    val expected = File(parent, distro.id)
    val root = expected.canonicalFile
    val marker = File(root, ".sa4c-installed")
    if (root.parentFile != parent || expected.absoluteFile.toPath().normalize() != root.toPath() ||
      AndroidFs.readlink(marker) != null || !marker.isFile ||
      !marker.canonicalFile.toPath().startsWith(root.toPath())
    ) {
      throw IOException("${distro.title} is not installed as a safe app-managed SA4C environment.")
    }
    return root
  }
}

/** Bounded execution and diagnostic policy for rootfs backup helper processes. */
internal object LinuxBackupProcessPolicy {
  const val TIMEOUT_MILLIS = 30L * 60L * 1000L
  const val MAX_OUTPUT_BYTES = 64 * 1024

  fun timeoutMessage(): String = "Backup creation timed out after 30 minutes."

  fun errorMessage(result: OneShotShellProcessRunner.Result): String =
    if (result.timedOut) timeoutMessage() else failureMessage(result)

  fun failureMessage(result: OneShotShellProcessRunner.Result): String {
    return result.output.lineSequence().lastOrNull { it.isNotBlank() }
      ?: if (result.outputTruncated) {
        "Backup creation failed; diagnostic output was truncated."
      } else {
        "Backup creation failed."
      }
  }
}

