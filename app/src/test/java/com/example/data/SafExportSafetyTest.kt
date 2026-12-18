package com.example.data

import java.io.File
import java.nio.file.Files
import java.io.IOException
import java.io.OutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafExportSafetyTest {
  @Test
  fun acceptsReadableFileInsideHome() {
    val root = Files.createTempDirectory("sa4c-saf-export-home").toFile()
    try {
      val home = File(root, "home").apply { mkdirs() }
      val file = File(home, "notes.txt").apply { writeText("safe") }
      assertEquals(file.canonicalFile, SafExportPathPolicy.source(home, "notes.txt"))
    } finally { root.deleteRecursively() }
  }

  @Test
  fun rejectsTraversalAndMissingPaths() {
    val root = Files.createTempDirectory("sa4c-saf-export-traversal").toFile()
    try {
      val home = File(root, "home").apply { mkdirs() }
      File(root, "home-secret").apply { mkdirs() }.resolve("private.txt").writeText("secret")
      assertNull(SafExportPathPolicy.source(home, "../home-secret/private.txt"))
      assertNull(SafExportPathPolicy.source(home, "missing.txt"))
      assertNull(SafExportPathPolicy.source(home, ""))
    } finally { root.deleteRecursively() }
  }

  @Test
  fun rejectsSymlinkThatLeavesHome() {
    val root = Files.createTempDirectory("sa4c-saf-export-symlink").toFile()
    try {
      val home = File(root, "home").apply { mkdirs() }
      val outside = File(root, "outside.txt").apply { writeText("private") }
      Files.createSymbolicLink(File(home, "link.txt").toPath(), outside.toPath())
      assertNull(SafExportPathPolicy.source(home, "link.txt"))
    } finally { root.deleteRecursively() }
  }

  @Test
  fun successfulCopyKeepsCreatedDocument() {
    val root = Files.createTempDirectory("sa4c-saf-export-copy").toFile()
    try {
      val source = File(root, "source.txt").apply { writeText("exported") }
      val destination = File(root, "destination.txt")
      var deleted = false
      val ok = SafExportFileWriter.copy(source, { destination.outputStream() }, { deleted = true })
      assertTrue(ok)
      assertFalse(deleted)
      assertEquals("exported", destination.readText())
    } finally { root.deleteRecursively() }
  }

  @Test
  fun nullProviderStreamDeletesCreatedDocument() {
    val root = Files.createTempDirectory("sa4c-saf-export-null").toFile()
    try {
      val source = File(root, "source.txt").apply { writeText("exported") }
      var deleted = false
      val ok = SafExportFileWriter.copy(source, { null }, { deleted = true })
      assertFalse(ok)
      assertTrue(deleted)
    } finally { root.deleteRecursively() }
  }

  @Test
  fun sourceGrowthDuringCopyDeletesIncompleteDocument() {
    val root = Files.createTempDirectory("sa4c-saf-export-growth").toFile()
    try {
      val source = File(root, "source.txt").apply { writeText("start") }
      val destination = File(root, "destination.txt")
      var deleted = false
      val ok = SafExportFileWriter.copy(
        source,
        {
          source.appendText("-changed")
          destination.outputStream()
        },
        {
          deleted = true
          destination.delete()
        },
      )
      assertFalse(ok)
      assertTrue(deleted)
      assertFalse(destination.exists())
    } finally { root.deleteRecursively() }
  }

  @Test
  fun sourceTruncationDuringCopyDeletesIncompleteDocument() {
    val root = Files.createTempDirectory("sa4c-saf-export-truncate").toFile()
    try {
      val source = File(root, "source.txt").apply { writeText("original") }
      val destination = File(root, "destination.txt")
      var deleted = false
      val ok = SafExportFileWriter.copy(
        source,
        {
          source.writeText("x")
          destination.outputStream()
        },
        {
          deleted = true
          destination.delete()
        },
      )
      assertFalse(ok)
      assertTrue(deleted)
      assertFalse(destination.exists())
    } finally { root.deleteRecursively() }
  }

  @Test
  fun sameLengthSourceMutationIsDetectedEvenWhenTimestampIsRestored() {
    val root = Files.createTempDirectory("sa4c-saf-export-same-length").toFile()
    try {
      val source = File(root, "source.txt").apply { writeText("original") }
      val originalModified = source.lastModified()
      val destination = File(root, "destination.txt")
      var deleted = false
      val ok = SafExportFileWriter.copy(
        source,
        {
          source.writeText("tampered")
          source.setLastModified(originalModified)
          destination.outputStream()
        },
        {
          deleted = true
          destination.delete()
        },
      )
      assertFalse(ok)
      assertTrue(deleted)
      assertFalse(destination.exists())
    } finally { root.deleteRecursively() }
  }

  @Test
  fun sourceReadFailureDeletesIncompleteDocument() {
    val root = Files.createTempDirectory("sa4c-saf-export-failure").toFile()
    try {
      val source = File(root, "source.txt").apply { mkdir() }
      val destination = File(root, "destination.txt").apply { writeText("partial") }
      var deleted = false
      val ok = SafExportFileWriter.copy(source, { destination.outputStream() }, {
        deleted = true
        destination.delete()
      })
      assertFalse(ok)
      assertTrue(deleted)
      assertFalse(destination.exists())
    } finally { root.deleteRecursively() }
  }

  @Test
  fun providerOpenFailureDeletesIncompleteDocument() {
    val root = Files.createTempDirectory("sa4c-saf-export-open-failure").toFile()
    try {
      val source = File(root, "source.txt").apply { writeText("exported") }
      var documentExists = false
      var deleted = false
      val ok = SafExportFileWriter.copy(
        source,
        {
          documentExists = true
          throw IOException("simulated provider open failure")
        },
        {
          deleted = true
          documentExists = false
        },
      )
      assertFalse(ok)
      assertTrue(deleted)
      assertFalse(documentExists)
    } finally { root.deleteRecursively() }
  }

  @Test
  fun cleanupCallbackFailureDoesNotEscapeExportFailure() {
    val root = Files.createTempDirectory("sa4c-saf-export-cleanup-callback-failure").toFile()
    try {
      val source = File(root, "source.txt").apply { writeText("exported") }
      var cleanupAttempted = false
      val ok = SafExportFileWriter.copy(
        source,
        { null },
        {
          cleanupAttempted = true
          throw IOException("simulated provider delete failure")
        },
      )
      assertFalse(ok)
      assertTrue(cleanupAttempted)
    } finally { root.deleteRecursively() }
  }

  @Test
  fun providerWriteFailureDeletesIncompleteDocument() {
    val root = Files.createTempDirectory("sa4c-saf-export-write-failure").toFile()
    try {
      val source = File(root, "source.txt").apply { writeText("exported") }
      var documentExists = false
      var deleted = false
      var streamClosed = false
      val ok = SafExportFileWriter.copy(
        source,
        {
          documentExists = true
          object : OutputStream() {
            override fun write(value: Int) {
              throw IOException("simulated provider write failure")
            }
            override fun close() {
              streamClosed = true
            }
          }
        },
        {
          deleted = true
          documentExists = false
        },
      )
      assertFalse(ok)
      assertTrue(streamClosed)
      assertTrue(deleted)
      assertFalse(documentExists)
    } finally { root.deleteRecursively() }
  }

  @Test
  fun providerFlushFailureDeletesIncompleteDocumentAndClosesStream() {
    val root = Files.createTempDirectory("sa4c-saf-export-flush-failure").toFile()
    try {
      val source = File(root, "source.txt").apply { writeText("exported") }
      var documentExists = false
      var deleted = false
      var closeAttempted = false
      val ok = SafExportFileWriter.copy(
        source,
        {
          documentExists = true
          object : OutputStream() {
            override fun write(value: Int) = Unit
            override fun flush() {
              throw IOException("simulated provider flush failure")
            }
            override fun close() {
              closeAttempted = true
            }
          }
        },
        {
          deleted = true
          documentExists = false
        },
      )
      assertFalse(ok)
      assertTrue(closeAttempted)
      assertTrue(deleted)
      assertFalse(documentExists)
    } finally { root.deleteRecursively() }
  }

  @Test
  fun providerCloseFailureDeletesIncompleteDocument() {
    val root = Files.createTempDirectory("sa4c-saf-export-close-failure").toFile()
    try {
      val source = File(root, "source.txt").apply { writeText("exported") }
      var documentExists = false
      var deleted = false
      var closeAttempted = false
      val ok = SafExportFileWriter.copy(
        source,
        {
          documentExists = true
          object : OutputStream() {
            override fun write(value: Int) = Unit
            override fun close() {
              closeAttempted = true
              throw IOException("simulated provider close failure")
            }
          }
        },
        {
          deleted = true
          documentExists = false
        },
      )
      assertFalse(ok)
      assertTrue(closeAttempted)
      assertTrue(deleted)
      assertFalse(documentExists)
    } finally { root.deleteRecursively() }
  }
}
