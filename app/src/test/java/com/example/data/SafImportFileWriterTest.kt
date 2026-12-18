package com.example.data

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafImportFileWriterTest {
  @Test
  fun commitsCompletedImportAndReplacesExistingFile() {
    val root = Files.createTempDirectory("sa4c-import-commit").toFile()
    try {
      val destination = File(root, "notes.txt").apply { writeText("old") }
      SafImportFileWriter.copy(ByteArrayInputStream("new content".toByteArray()), destination)
      assertEquals("new content", destination.readText())
      assertEquals(listOf("notes.txt"), root.list()?.toList())
    } finally {
      root.deleteRecursively()
    }
  }

  @Test
  fun failedCopyPreservesExistingDestinationAndCleansStagingFiles() {
    val root = Files.createTempDirectory("sa4c-import-preserve").toFile()
    try {
      val destination = File(root, "notes.txt").apply { writeText("original") }
      val broken = object : InputStream() {
        private var sent = false
        override fun read(): Int {
          if (!sent) {
            sent = true
            return 'x'.code
          }
          throw IOException("simulated provider read failure")
        }
      }
      assertTrue(runCatching { SafImportFileWriter.copy(broken, destination) }.isFailure)
      assertEquals("original", destination.readText())
      assertEquals(listOf("notes.txt"), root.list()?.toList())
    } finally {
      root.deleteRecursively()
    }
  }

  @Test
  fun failedCopyDoesNotPublishPartialDestination() {
    val root = Files.createTempDirectory("sa4c-import-no-partial").toFile()
    try {
      val destination = File(root, "new.txt")
      val broken = object : InputStream() {
        override fun read(): Int = throw IOException("simulated provider read failure")
      }
      assertTrue(runCatching { SafImportFileWriter.copy(broken, destination) }.isFailure)
      assertFalse(destination.exists())
      assertEquals(emptyList<String>(), root.list()?.toList())
    } finally {
      root.deleteRecursively()
    }
  }
}
