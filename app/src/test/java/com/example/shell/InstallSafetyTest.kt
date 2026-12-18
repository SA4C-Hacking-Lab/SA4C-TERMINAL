package com.example.shell

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallSafetyTest {
  @Test
  fun `storage preflight reports insufficient space and accepts enough space`() {
    assertNull(InstallSafety.storageError(3L * 1024L * 1024L, 2L))
    assertTrue(InstallSafety.storageError(1L * 1024L * 1024L, 2L)!!.contains("Not enough free storage"))
    assertEquals("Invalid storage requirement.", InstallSafety.storageError(100L, 0L))
    assertEquals(
      "Invalid storage requirement.",
      InstallSafety.storageError(Long.MAX_VALUE, Long.MAX_VALUE),
    )
    assertTrue(InstallSafety.storageError(Long.MAX_VALUE, Long.MAX_VALUE / (1024L * 1024L)) == null)
  }

  @Test
  fun `only a full sha256 digest is accepted`() {
    assertTrue(InstallSafety.isValidSha256("a".repeat(64)))
    assertTrue(InstallSafety.isValidSha256("A".repeat(64)))
    assertFalse(InstallSafety.isValidSha256("abcd"))
    assertFalse(InstallSafety.isValidSha256(null))
  }

  @Test
  fun `staged rootfs replaces target and removes backup after success`() {
    val parent = Files.createTempDirectory("sa4c-install").toFile()
    val target = File(parent, "ubuntu").apply { mkdirs(); File(this, "old").writeText("old") }
    val staging = File(parent, "ubuntu.staging").apply { mkdirs(); File(this, "new").writeText("new") }
    val backup = File(parent, "ubuntu.backup")

    InstallSafety.replaceDirectoryAtomically(staging, target, backup)

    assertFalse(File(target, "old").exists())
    assertEquals("new", File(target, "new").readText())
    assertFalse(backup.exists())
    assertFalse(staging.exists())
    parent.deleteRecursively()
  }

  @Test
  fun `stale backup is restored when target is missing`() {
    val parent = Files.createTempDirectory("sa4c-recovery").toFile()
    val target = File(parent, "debian")
    val backup = File(parent, "debian.backup").apply { mkdirs(); File(this, "preserved").writeText("safe") }

    InstallSafety.restoreBackupIfNeeded(target, backup)

    assertEquals("safe", File(target, "preserved").readText())
    assertFalse(backup.exists())
    parent.deleteRecursively()
  }
  @Test
  fun `archive entry validation rejects absolute and parent traversal paths`() {
    assertTrue(InstallSafety.isSafeArchiveEntry("./etc/hosts"))
    assertTrue(InstallSafety.isSafeArchiveEntry(".sa4c-installed"))
    assertFalse(InstallSafety.isSafeArchiveEntry("/data/outside"))
    assertFalse(InstallSafety.isSafeArchiveEntry("../outside"))
    assertFalse(InstallSafety.isSafeArchiveEntry("etc/../../outside"))
    assertFalse(InstallSafety.isSafeArchiveEntry(""))
    assertFalse(InstallSafety.isSafeArchiveEntry("folder\\..\\outside"))
    assertTrue(InstallSafety.isSafeArchiveEntry("./"))
    assertTrue(InstallSafety.isSafeArchiveEntry("usr/lib/"))
  }

  @Test
  fun `tar header checksum accepts valid header and rejects tampering`() {
    val header = ByteArray(512)
    "file.txt".toByteArray().copyInto(header, 0)
    "0000644\u0000".toByteArray().copyInto(header, 100)
    "00000000000\u0000".toByteArray().copyInto(header, 124)
    "0".toByteArray().copyInto(header, 156)
    "ustar".toByteArray().copyInto(header, 257)
    for (i in 148..155) header[i] = 32
    val checksum = header.sumOf { (it.toInt() and 0xFF).toLong() }
    val encoded = checksum.toString(8).padStart(6, '0') + "\u0000 "
    encoded.toByteArray().copyInto(header, 148)

    assertTrue(InstallSafety.isValidTarHeaderChecksum(header))
    header[0] = 'X'.code.toByte()
    assertFalse(InstallSafety.isValidTarHeaderChecksum(header))
  }

  @Test
  fun `tar header checksum rejects wrong-sized and malformed headers`() {
    assertFalse(InstallSafety.isValidTarHeaderChecksum(ByteArray(511)))
    val header = ByteArray(512)
    "not-octal".toByteArray().copyInto(header, 148)
    assertFalse(InstallSafety.isValidTarHeaderChecksum(header))
  }

  @Test
  fun `directory byte accumulation saturates instead of overflowing`() {
    assertEquals(Long.MAX_VALUE, InstallSafety.saturatingAddBytes(Long.MAX_VALUE - 5L, 10L))
    assertEquals(15L, InstallSafety.saturatingAddBytes(10L, 5L))
    assertEquals(10L, InstallSafety.saturatingAddBytes(-1L, 10L))
  }

  @Test
  fun `directory usage counts files and returns zero for missing folders`() {
    val parent = Files.createTempDirectory("sa4c-usage").toFile()
    val root = File(parent, "ubuntu").apply { mkdirs() }
    File(root, "one.bin").writeBytes(ByteArray(12))
    File(root, "nested").mkdirs()
    File(root, "nested/two.bin").writeBytes(ByteArray(7))

    assertEquals(19L, InstallSafety.directorySizeBytes(root))
    assertEquals(0L, InstallSafety.directorySizeBytes(File(parent, "missing")))
    parent.deleteRecursively()
  }

}
