package com.example.data

import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CanonicalPathPolicyTest {
  @Test
  fun acceptsBaseAndDescendants() {
    val base = Files.createTempDirectory("sa4c-path-base").toFile()
    try {
      assertTrue(CanonicalPathPolicy.isWithin(base, base))
      val child = java.io.File(base, "nested/file.txt")
      assertTrue(CanonicalPathPolicy.isWithin(base, child))
    } finally {
      base.deleteRecursively()
    }
  }

  @Test
  fun rejectsSiblingWhoseNameOnlySharesBasePrefix() {
    val parent = Files.createTempDirectory("sa4c-path-parent").toFile()
    val base = java.io.File(parent, "home").apply { mkdirs() }
    val sibling = java.io.File(parent, "home-private")
    try {
      assertFalse(CanonicalPathPolicy.isWithin(base, sibling))
      assertFalse(CanonicalPathPolicy.isWithin(base, java.io.File(sibling, "secret.txt")))
    } finally {
      parent.deleteRecursively()
    }
  }

  @Test
  fun rejectsSymlinkThatResolvesOutsideBase() {
    val parent = Files.createTempDirectory("sa4c-path-link").toFile()
    val base = java.io.File(parent, "home").apply { mkdirs() }
    val outside = java.io.File(parent, "outside").apply { mkdirs() }
    val link = java.io.File(base, "escape")
    try {
      Files.createSymbolicLink(link.toPath(), outside.toPath())
      assertFalse(CanonicalPathPolicy.isWithin(base, java.io.File(link, "secret.txt")))
    } finally {
      parent.deleteRecursively()
    }
  }
}
