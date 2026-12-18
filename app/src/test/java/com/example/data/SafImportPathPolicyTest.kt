package com.example.data

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafImportPathPolicyTest {
  @Test
  fun acceptsPlainFilenameInsideSharedDirectory() {
    val root = Files.createTempDirectory("sa4c-saf-import").toFile()
    try {
      val shared = File(root, "shared").apply { mkdirs() }
      val destination = SafImportPathPolicy.destination(shared, "notes.txt")
      assertEquals(File(shared, "notes.txt").canonicalFile, destination)
      assertTrue(destination.path.startsWith(shared.canonicalPath + File.separator))
    } finally {
      root.deleteRecursively()
    }
  }

  @Test
  fun rejectsTraversalAndAbsoluteNames() {
    val root = Files.createTempDirectory("sa4c-saf-traversal").toFile()
    try {
      val shared = File(root, "shared").apply { mkdirs() }
      listOf("../outside.txt", "nested/file.txt", "/tmp/outside.txt", ".", "..").forEach { name ->
        assertTrue("Must reject $name", runCatching {
          SafImportPathPolicy.destination(shared, name)
        }.isFailure)
      }
    } finally {
      root.deleteRecursively()
    }
  }

  @Test
  fun rejectsBackslashAndNulNames() {
    val root = Files.createTempDirectory("sa4c-saf-invalid-name").toFile()
    try {
      val shared = File(root, "shared").apply { mkdirs() }
      listOf("nested\\file.txt", "bad\u0000name.txt", "   ").forEach { name ->
        assertTrue("Must reject invalid name", runCatching {
          SafImportPathPolicy.destination(shared, name)
        }.isFailure)
      }
    } finally {
      root.deleteRecursively()
    }
  }
}
