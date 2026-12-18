package com.example.terminal

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class BuiltInCliToolsTest {

  @Test
  fun `accepts a relative download path inside working directory`() {
    val root = Files.createTempDirectory("curl-output-safe").toFile()

    val target = BuiltInCliTools.resolveDownloadTarget(root, "downloads/archive.zip")

    assertNotNull(target)
    assertEquals(File(root, "downloads/archive.zip").canonicalFile, target)
  }

  @Test
  fun `rejects parent traversal and absolute paths outside working directory`() {
    val root = Files.createTempDirectory("curl-output-traversal").toFile()
    val outside = File(root.parentFile, "curl-outside.txt")

    assertNull(BuiltInCliTools.resolveDownloadTarget(root, "../curl-outside.txt"))
    assertNull(BuiltInCliTools.resolveDownloadTarget(root, outside.absolutePath))
    assertNull(BuiltInCliTools.resolveDownloadTarget(root, "."))
  }

  @Test
  fun `rejects a symlink that points outside working directory`() {
    val root = Files.createTempDirectory("curl-output-symlink").toFile()
    val outside = Files.createTempDirectory("curl-output-external").toFile()
    val link = File(root, "redirect")
    Files.createSymbolicLink(link.toPath(), outside.toPath())

    assertNull(BuiltInCliTools.resolveDownloadTarget(root, "redirect/payload.bin"))
  }
  @Test
  fun `HTTP server accepts files under the selected root`() {
    val root = Files.createTempDirectory("http-root-safe").toFile()

    assertEquals(root.canonicalFile, BuiltInCliTools.resolveHttpTarget(root, "/"))
    assertEquals(
      File(root, "docs/readme.txt").canonicalFile,
      BuiltInCliTools.resolveHttpTarget(root, "/docs/readme.txt?download=1"),
    )
  }

  @Test
  fun `HTTP server rejects sibling paths sharing the root name prefix`() {
    val parent = Files.createTempDirectory("http-root-prefix").toFile()
    val root = File(parent, "public").apply { mkdirs() }
    File(parent, "public-private").mkdirs()

    assertNull(BuiltInCliTools.resolveHttpTarget(root, "/../public-private/secret.txt"))
  }

  @Test
  fun `HTTP server rejects encoded traversal and external symlinks`() {
    val root = Files.createTempDirectory("http-root-symlink").toFile()
    val outside = Files.createTempDirectory("http-root-external").toFile()
    Files.createSymbolicLink(File(root, "redirect").toPath(), outside.toPath())

    assertNull(BuiltInCliTools.resolveHttpTarget(root, "/%2e%2e/http-root-external/secret.txt"))
    assertNull(BuiltInCliTools.resolveHttpTarget(root, "/redirect/secret.txt"))
  }

  @Test
  fun `HTTP server preserves literal plus signs in file names`() {
    val root = Files.createTempDirectory("http-root-plus").toFile()

    assertEquals(
      File(root, "a+b.txt").canonicalFile,
      BuiltInCliTools.resolveHttpTarget(root, "/a+b.txt"),
    )
  }

}
