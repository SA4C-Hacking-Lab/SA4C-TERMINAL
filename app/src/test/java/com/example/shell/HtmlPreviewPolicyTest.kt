package com.example.shell

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HtmlPreviewPolicyTest {
  @Test
  fun resolvesWorkspaceAndDistroHtmlFiles() {
    val root = Files.createTempDirectory("sa4c-preview").toFile()
    try {
      val home = File(root, "home").apply { mkdirs() }
      val html = File(home, "index.html").apply { writeText("<h1>SA4C</h1>") }
      assertEquals(html.canonicalFile, HtmlPreviewPolicy.resolve(root, "/sa4c-home/index.html"))
      assertEquals(html.canonicalFile, HtmlPreviewPolicy.resolve(root, "/home/sa4c/index.html"))
      val distro = File(root, "distro/alpine/home/sa4c").apply { mkdirs() }
      val distroHtml = File(distro, "page.htm").apply { writeText("<p>Preview</p>") }
      assertEquals(distroHtml.canonicalFile, HtmlPreviewPolicy.resolve(root, distroHtml.absolutePath))
    } finally { root.deleteRecursively() }
  }

  @Test
  fun rejectsOutsideFilesAndNonHtmlFiles() {
    val root = Files.createTempDirectory("sa4c-preview").toFile()
    try {
      val home = File(root, "home").apply { mkdirs() }
      val outside = File(root.parentFile, "outside.html").apply { writeText("no") }
      val text = File(home, "readme.txt").apply { writeText("text") }
      assertNull(HtmlPreviewPolicy.resolve(root, outside.absolutePath))
      assertNull(HtmlPreviewPolicy.resolve(root, text.absolutePath))
      outside.delete()
    } finally { root.deleteRecursively() }
  }

  @Test
  fun rejectsOversizedHtml() {
    val root = Files.createTempDirectory("sa4c-preview").toFile()
    try {
      val file = File(root, "home/large.html").apply {
        parentFile?.mkdirs()
        writeBytes(ByteArray((HtmlPreviewPolicy.MAX_HTML_BYTES + 1).toInt()))
      }
      assertNull(HtmlPreviewPolicy.resolve(root, file.absolutePath))
    } finally { root.deleteRecursively() }
  }
}
