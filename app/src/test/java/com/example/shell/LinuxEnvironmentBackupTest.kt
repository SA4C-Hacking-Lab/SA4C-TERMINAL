package com.example.shell

import android.content.ContextWrapper
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class LinuxEnvironmentBackupTest {
  private fun header(name: String, size: Int): ByteArray {
    val h = ByteArray(512)
    fun put(offset: Int, value: String) = value.toByteArray().copyInto(h, offset)
    put(0, name)
    put(100, "0000644\u0000")
    put(124, String.format("%011o\u0000", size))
    h[156] = '0'.code.toByte()
    put(257, "ustar\u000000")
    for (i in 148 until 156) h[i] = ' '.code.toByte()
    val checksum = h.sumOf { it.toInt() and 0xFF }
    put(148, String.format("%06o\u0000 ", checksum))
    return h
  }

  private fun archive(vararg entries: Pair<String, String>): ByteArray {
    val tar = ByteArrayOutputStream()
    entries.forEach { (name, value) ->
      val body = value.toByteArray()
      tar.write(header(name, body.size))
      tar.write(body)
      tar.write(ByteArray((512 - body.size % 512) % 512))
    }
    tar.write(ByteArray(1024))
    val gzip = ByteArrayOutputStream()
    GZIPOutputStream(gzip).use { it.write(tar.toByteArray()) }
    return gzip.toByteArray()
  }

  private fun fixture(): Triple<File, LinuxInstaller, LinuxEnvironmentBackup> {
    val root = Files.createTempDirectory("sa4c-backup-test").toFile()
    val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
      override fun getFilesDir(): File = File(root, "files").apply { mkdirs() }
      override fun getCacheDir(): File = File(root, "cache").apply { mkdirs() }
    }
    val installer = LinuxInstaller(context)
    return Triple(root, installer, LinuxEnvironmentBackup(context, installer))
  }

  private fun createInstalledRoot(installer: LinuxInstaller, content: String = "before-import") {
    val root = installer.rootfsDir(Distro.DEBIAN)
    File(root, "etc").mkdirs()
    File(root, ".sa4c-installed").writeText("default\n")
    File(root, "etc/os-release").writeText("ID=debian\n")
    File(root, "etc/sa4c.conf").writeText(content)
  }

  private fun writeArchive(root: File, distroId: String = "debian"): File {
    val file = File(root, "backup.tar.gz")
    file.writeBytes(
      archive(
        ".sa4c-installed" to "default\n",
        "etc/os-release" to "ID=$distroId\n",
        "etc/sa4c.conf" to "from-import\n",
      ),
    )
    return file
  }

  @Test
  fun `imports a matching distro and preserves the previous rootfs`() {
    val (temp, installer, backup) = fixture()
    try {
      createInstalledRoot(installer)
      val source = writeArchive(temp)
      backup.restore(Distro.DEBIAN, Uri.fromFile(source))

      val active = installer.rootfsDir(Distro.DEBIAN)
      val previous = File(active.parentFile, "debian.pre-restore-backup")
      assertEquals("from-import\n", File(active, "etc/sa4c.conf").readText())
      assertEquals("before-import", File(previous, "etc/sa4c.conf").readText())
      assertTrue(backup.hasPreviousBackup(Distro.DEBIAN))
    } finally {
      temp.deleteRecursively()
    }
  }

  @Test
  fun `preserves an interrupted restore staging directory and its contents`() {
    val (temp, installer, backup) = fixture()
    try {
      createInstalledRoot(installer)
      val staging = File(installer.rootfsDir(Distro.DEBIAN).parentFile, "debian.restore-staging")
      staging.mkdirs()
      File(staging, "recovery-note.txt").writeText("keep-staging-data")

      org.junit.Assert.assertThrows(IOException::class.java) {
        backup.restore(Distro.DEBIAN, Uri.fromFile(writeArchive(temp)))
      }

      assertEquals("keep-staging-data", File(staging, "recovery-note.txt").readText())
      assertEquals("before-import", File(installer.rootfsDir(Distro.DEBIAN), "etc/sa4c.conf").readText())
      assertFalse(File(installer.rootfsDir(Distro.DEBIAN).parentFile, "debian.pre-restore-backup").exists())
    } finally {
      temp.deleteRecursively()
    }
  }

  @Test
  fun `rejects a backup for another distro without changing the active rootfs`() {
    val (temp, installer, backup) = fixture()
    try {
      createInstalledRoot(installer)
      val source = writeArchive(temp, distroId = "ubuntu")

      org.junit.Assert.assertThrows(IOException::class.java) {
        backup.restore(Distro.DEBIAN, Uri.fromFile(source))
      }

      val active = installer.rootfsDir(Distro.DEBIAN)
      assertEquals("before-import", File(active, "etc/sa4c.conf").readText())
      assertFalse(File(active.parentFile, "debian.pre-restore-backup").exists())
      assertFalse(File(active.parentFile, "debian.restore-staging").exists())
    } finally {
      temp.deleteRecursively()
    }
  }

  @Test
  fun `rollback restores the previous rootfs and preserves the imported copy`() {
    val (temp, installer, backup) = fixture()
    try {
      createInstalledRoot(installer)
      val source = writeArchive(temp)
      backup.restore(Distro.DEBIAN, Uri.fromFile(source))
      backup.rollback(Distro.DEBIAN)

      val active = installer.rootfsDir(Distro.DEBIAN)
      val replaced = File(active.parentFile, "debian.replaced-import")
      assertEquals("before-import", File(active, "etc/sa4c.conf").readText())
      assertEquals("from-import\n", File(replaced, "etc/sa4c.conf").readText())
      assertFalse(backup.hasPreviousBackup(Distro.DEBIAN))
    } finally {
      temp.deleteRecursively()
    }
  }
  @Test
  fun `rejects an installed marker redirected through a symlink`() {
    val (temp, installer, backup) = fixture()
    try {
      val root = installer.rootfsDir(Distro.DEBIAN)
      root.mkdirs()
      val outside = File(temp, "outside-marker").apply { writeText("default\\n") }
      Files.createSymbolicLink(File(root, ".sa4c-installed").toPath(), outside.toPath())

      org.junit.Assert.assertThrows(IOException::class.java) {
        backup.restore(Distro.DEBIAN, Uri.fromFile(writeArchive(temp)))
      }
      assertTrue(outside.isFile)
    } finally {
      temp.deleteRecursively()
    }
  }

  @Test
  fun `rejects restore staging redirected outside app data`() {
    val (temp, installer, backup) = fixture()
    try {
      createInstalledRoot(installer)
      val outside = File(temp, "outside-staging").apply { mkdirs() }
      File(outside, "keep.txt").writeText("do-not-delete")
      val distroParent = File(temp, "files/distro")
      Files.createSymbolicLink(File(distroParent, "debian.restore-staging").toPath(), outside.toPath())

      org.junit.Assert.assertThrows(IOException::class.java) {
        backup.restore(Distro.DEBIAN, Uri.fromFile(writeArchive(temp)))
      }
      assertEquals("do-not-delete", File(outside, "keep.txt").readText())
    } finally {
      temp.deleteRecursively()
    }
  }


  @Test
  fun `refuses to import when a previous recovery copy already exists`() {
    val (temp, installer, backup) = fixture()
    try {
      createInstalledRoot(installer)
      val preserved = File(installer.rootfsDir(Distro.DEBIAN).parentFile, "debian.pre-restore-backup")
      File(preserved, "keep.txt").apply { parentFile?.mkdirs(); writeText("important-recovery-data") }

      org.junit.Assert.assertThrows(IOException::class.java) {
        backup.restore(Distro.DEBIAN, Uri.fromFile(writeArchive(temp)))
      }

      assertEquals("before-import", File(installer.rootfsDir(Distro.DEBIAN), "etc/sa4c.conf").readText())
      assertEquals("important-recovery-data", File(preserved, "keep.txt").readText())
    } finally {
      temp.deleteRecursively()
    }
  }

  @Test
  fun `does not advertise recovery for a preserved copy with a symlinked marker`() {
    val (temp, installer, backup) = fixture()
    try {
      createInstalledRoot(installer)
      val preserved = File(installer.rootfsDir(Distro.DEBIAN).parentFile, "debian.pre-restore-backup")
      preserved.mkdirs()
      val outsideMarker = File(temp, "outside-marker").apply { writeText("default\\n") }
      Files.createSymbolicLink(File(preserved, ".sa4c-installed").toPath(), outsideMarker.toPath())

      assertFalse(backup.hasPreviousBackup(Distro.DEBIAN))
    } finally {
      temp.deleteRecursively()
    }
  }

  @Test
  fun `does not advertise recovery for a preserved path redirected outside app data`() {
    val (temp, installer, backup) = fixture()
    try {
      createInstalledRoot(installer)
      val outside = File(temp, "outside-preserved").apply { mkdirs() }
      File(outside, ".sa4c-installed").writeText("default\\n")
      val preserved = File(installer.rootfsDir(Distro.DEBIAN).parentFile, "debian.pre-restore-backup")
      Files.createSymbolicLink(preserved.toPath(), outside.toPath())

      assertFalse(backup.hasPreviousBackup(Distro.DEBIAN))
      assertTrue(File(outside, ".sa4c-installed").isFile)
    } finally {
      temp.deleteRecursively()
    }
  }

  @Test
  fun `rollback rejects a preserved environment redirected to another in-app folder`() {
    val (temp, installer, backup) = fixture()
    try {
      createInstalledRoot(installer)
      val root = installer.rootfsDir(Distro.DEBIAN)
      val sibling = File(root.parentFile, "other-preserved").apply { mkdirs() }
      File(sibling, ".sa4c-installed").writeText("default\\n")
      File(sibling, "etc").mkdirs()
      File(sibling, "etc/os-release").writeText("ID=debian\\n")
      File(sibling, "keep.txt").writeText("do-not-touch")
      val preserved = File(root.parentFile, "debian.pre-restore-backup")
      Files.createSymbolicLink(preserved.toPath(), sibling.toPath())

      org.junit.Assert.assertThrows(IOException::class.java) {
        backup.rollback(Distro.DEBIAN)
      }

      assertEquals("before-import", File(root, "etc/sa4c.conf").readText())
      assertEquals("do-not-touch", File(sibling, "keep.txt").readText())
      assertTrue(sibling.isDirectory)
    } finally {
      temp.deleteRecursively()
    }
  }

  @Test
  fun `rollback rejects a preserved environment with a symlinked install marker`() {
    val (temp, installer, backup) = fixture()
    try {
      createInstalledRoot(installer)
      val root = installer.rootfsDir(Distro.DEBIAN)
      val preserved = File(root.parentFile, "debian.pre-restore-backup").apply { mkdirs() }
      val outsideMarker = File(temp, "outside-recovery-marker").apply { writeText("default\\n") }
      Files.createSymbolicLink(File(preserved, ".sa4c-installed").toPath(), outsideMarker.toPath())
      File(preserved, "etc").mkdirs()
      File(preserved, "etc/os-release").writeText("ID=debian\\n")

      org.junit.Assert.assertThrows(IOException::class.java) {
        backup.rollback(Distro.DEBIAN)
      }

      assertEquals("before-import", File(root, "etc/sa4c.conf").readText())
      assertTrue(outsideMarker.isFile)
      assertFalse(File(root.parentFile, "debian.replaced-import").exists())
    } finally {
      temp.deleteRecursively()
    }
  }

  @Test
  fun `rollback rejects a preserved environment redirected outside app data`() {
    val (temp, installer, backup) = fixture()
    try {
      createInstalledRoot(installer)
      val root = installer.rootfsDir(Distro.DEBIAN)
      val outside = File(temp, "outside-preserved").apply { mkdirs() }
      File(outside, ".sa4c-installed").writeText("default\\n")
      File(outside, "etc").mkdirs()
      File(outside, "etc/os-release").writeText("ID=debian\\n")
      File(outside, "keep.txt").writeText("do-not-touch")
      val preserved = File(root.parentFile, "debian.pre-restore-backup")
      Files.createSymbolicLink(preserved.toPath(), outside.toPath())

      org.junit.Assert.assertThrows(IOException::class.java) {
        backup.rollback(Distro.DEBIAN)
      }

      assertEquals("before-import", File(root, "etc/sa4c.conf").readText())
      assertEquals("do-not-touch", File(outside, "keep.txt").readText())
    } finally {
      temp.deleteRecursively()
    }
  }
}
