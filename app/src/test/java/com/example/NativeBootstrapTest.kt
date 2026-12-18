package com.example

import com.example.shell.FsOps
import com.example.shell.NativeBootstrap
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NativeBootstrapTest {
  private val fs =
    object : FsOps {
      override fun symlink(target: String, link: File) {
        Files.createSymbolicLink(link.toPath(), java.nio.file.Paths.get(target))
      }

      override fun chmod(file: File, mode: Int) {}
      override fun readlink(file: File): String? =
        try { Files.readSymbolicLink(file.toPath()).toString() } catch (_: Exception) { null }
    }

  private fun zip(vararg entries: Pair<String, String>): ByteArrayInputStream {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { z ->
      entries.forEach { (name, text) ->
        z.putNextEntry(ZipEntry(name))
        z.write(text.toByteArray())
        z.closeEntry()
      }
    }
    return ByteArrayInputStream(out.toByteArray())
  }

  private fun secondStage() =
    "etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh"

  @Test
  fun `unpacks bootstrap files and relative links`() {
    val dir = Files.createTempDirectory("b").toFile()
    NativeBootstrap.unpack(
      zip(
        "bin/dash" to "x",
        secondStage() to "#!/system/bin/sh\necho setup\n",
        "SYMLINKS.txt" to "dash←bin/sh\n",
      ),
      dir,
      fs,
    )
    assertEquals("x", File(dir, "bin/sh").readText())
  }

  @Test
  fun `rejects paths outside the prefix`() {
    val dir = Files.createTempDirectory("b").toFile()
    assertThrows(IOException::class.java) { NativeBootstrap.unpack(zip("../evil" to "x"), dir, fs) }
  }

  @Test
  fun `rejects absolute symlink targets`() {
    val dir = Files.createTempDirectory("b").toFile()
    assertThrows(IOException::class.java) {
      NativeBootstrap.unpack(
        zip("bin/dash" to "x", secondStage() to "setup", "SYMLINKS.txt" to "/outside←bin/sh\n"),
        dir,
        fs,
      )
    }
  }

  @Test
  fun `accepts absolute links inside the app prefix only`() {
    val prefix = "/data/data/com.sa4c.liton/files/usr"
    val ok = Files.createTempDirectory("b").toFile()
    NativeBootstrap.unpack(
      zip("bin/dash" to "x", secondStage() to "setup", "SYMLINKS.txt" to "$prefix/bin/dash←bin/sh\n"),
      ok,
      fs,
      listOf(prefix),
    )
    assertEquals("$prefix/bin/dash", Files.readSymbolicLink(File(ok, "bin/sh").toPath()).toString())

    val bad = Files.createTempDirectory("b").toFile()
    assertThrows(IOException::class.java) {
      NativeBootstrap.unpack(
        zip("bin/dash" to "x", secondStage() to "setup", "SYMLINKS.txt" to "$prefix/../../x←bin/sh\n"),
        bad,
        fs,
        listOf(prefix),
      )
    }
  }

  @Test
  fun `accepts relative parent targets in Termux order`() {
    val dir = Files.createTempDirectory("b").toFile()
    NativeBootstrap.unpack(
      zip("include/eti.h" to "x", secondStage() to "setup", "SYMLINKS.txt" to "../eti.h←./include/ncursesw/eti.h\n"),
      dir,
      fs,
    )
    assertEquals("../eti.h", Files.readSymbolicLink(File(dir, "include/ncursesw/eti.h").toPath()).toString())
  }
}
