package com.example

import com.example.shell.FsOps
import com.example.shell.ReleaseIndex
import com.example.shell.RootfsResolver
import com.example.shell.TarGz
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellCoreTest {

  private val fs =
    object : FsOps {
      override fun symlink(target: String, link: File) {
        Files.createSymbolicLink(link.toPath(), java.nio.file.Paths.get(target))
      }

      override fun chmod(file: File, mode: Int) {}

      override fun readlink(file: File): String? =
        if (Files.isSymbolicLink(file.toPath())) Files.readSymbolicLink(file.toPath()).toString() else null
    }

  private fun header(name: String, type: Char, size: Int, link: String = ""): ByteArray {
    val h = ByteArray(512)
    fun put(off: Int, s: String) = s.toByteArray().copyInto(h, off)
    put(0, name)
    put(100, "0000644\u0000")
    put(124, String.format("%011o\u0000", size))
    h[156] = type.code.toByte()
    put(157, link)
    put(257, "ustar\u000000")
    for (i in 148 until 156) h[i] = ' '.code.toByte()
    val sum = h.sumOf { it.toInt() and 0xFF }
    put(148, String.format("%06o\u0000 ", sum))
    return h
  }

  private fun tarGz(build: ByteArrayOutputStream.() -> Unit): ByteArray {
    val tar = ByteArrayOutputStream()
    tar.build()
    tar.write(ByteArray(1024))
    val gz = ByteArrayOutputStream()
    GZIPOutputStream(gz).use { it.write(tar.toByteArray()) }
    return gz.toByteArray()
  }

  private fun ByteArrayOutputStream.file(name: String, text: String) {
    write(header(name, '0', text.length))
    write(text.toByteArray())
    write(ByteArray((512 - text.length % 512) % 512))
  }

  private fun paxRecord(key: String, value: String): String {
    val body = "$key=$value\n"
    var length = body.toByteArray().size + 2
    while (true) {
      val updated = body.toByteArray().size + length.toString().length + 1
      if (updated == length) return "$length $body"
      length = updated
    }
  }

  private fun ByteArrayOutputStream.pax(payload: String, type: Char = 'x') {
    val bytes = payload.toByteArray()
    write(header("PaxHeader", type, bytes.size))
    write(bytes)
    write(ByteArray((512 - bytes.size % 512) % 512))
  }

  @Test
  fun `extracts files and symlinks and blocks escapes`() {
    val data =
      tarGz {
        file("top/etc/os-release", "NAME=Test")
        write(header("top/bin/sh", '2', 0, "/bin/busybox"))
        write(header("top/link", '2', 0, "/tmp"))
        file("top/link/pwn.txt", "pwn")
      }
    val out = Files.createTempDirectory("tar").toFile()
    val r = TarGz.extract(data.inputStream(), out, fs, stripComponents = 1)
    assertEquals("NAME=Test", File(out, "etc/os-release").readText())
    assertEquals("/bin/busybox", Files.readSymbolicLink(File(out, "bin/sh").toPath()).toString())
    assertFalse(File("/tmp/pwn.txt").exists())
    assertTrue(r.skipped >= 1)
  }


  @Test
  fun `rejects traversal entries without writing outside destination`() {
    val data = tarGz {
      file("top/../evil.txt", "bad")
    }
    val out = Files.createTempDirectory("tar-traversal").toFile()
    val outside = File(out.parentFile, "evil.txt")
    outside.delete()

    val result = runCatching {
      TarGz.extract(data.inputStream(), out, fs, stripComponents = 1)
    }

    assertTrue("traversal entry must reject the archive", result.isFailure)
    assertFalse("traversal entry must not create an outside file", outside.exists())
  }

  @Test
  fun `rejects a symbolic-link extraction destination without writing through it`() {
    val parent = Files.createTempDirectory("tar-symlink-destination").toFile()
    val realDestination = File(parent, "real")
    assertTrue(realDestination.mkdir())
    val linkedDestination = File(parent, "linked")
    Files.createSymbolicLink(linkedDestination.toPath(), realDestination.toPath())
    val archive = tarGz { file("file.txt", "must-not-appear") }

    val result = runCatching {
      TarGz.extract(archive.inputStream(), linkedDestination, fs)
    }

    assertTrue("symbolic-link destination must be rejected", result.isFailure)
    assertTrue("real destination must remain empty", realDestination.listFiles().orEmpty().isEmpty())
    assertTrue("destination symlink must remain intact", Files.isSymbolicLink(linkedDestination.toPath()))
  }

  @Test
  fun `rejects a regular-file extraction destination without modifying it`() {
    val parent = Files.createTempDirectory("tar-file-destination").toFile()
    val destination = File(parent, "not-a-directory")
    destination.writeText("keep-existing-content")
    val archive = tarGz { file("file.txt", "must-not-appear") }

    val result = runCatching {
      TarGz.extract(archive.inputStream(), destination, fs)
    }

    assertTrue("regular-file destination must be rejected", result.isFailure)
    assertEquals("existing destination file must remain unchanged", "keep-existing-content", destination.readText())
  }

  @Test
  fun `extracts archives when bulk stream reads temporarily return zero`() {
    val rawArchive = ByteArrayOutputStream().apply {
      write(header("zero-read.txt", '0', 4))
      write("data".toByteArray())
      write(ByteArray(508))
      write(ByteArray(1024))
    }.toByteArray()
    val intermittentInput = object : java.io.InputStream() {
      private val delegate = rawArchive.inputStream()
      private var returnZero = true

      override fun read(): Int = delegate.read()

      override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (returnZero) {
          returnZero = false
          return 0
        }
        returnZero = true
        return delegate.read(buffer, offset, length)
      }
    }
    val out = Files.createTempDirectory("tar-zero-read").toFile()

    val result = TarGz.extract(intermittentInput, out, fs, decompress = { it })

    assertEquals(1, result.files)
    assertEquals("data", File(out, "zero-read.txt").readText())
  }

  @Test
  fun `requires two consecutive zero blocks to terminate a tar archive`() {
    val singleZeroBlock = ByteArrayOutputStream().apply {
      write(header("single-marker.txt", '0', 0))
      write(ByteArray(512))
    }.toByteArray()
    val singleOut = Files.createTempDirectory("tar-single-end-marker").toFile()
    val singleResult = runCatching {
      TarGz.extract(singleZeroBlock.inputStream(), singleOut, fs, decompress = { it })
    }
    assertTrue("a single zero block is not a complete tar end marker", singleResult.isFailure)

    val interruptedEndMarker = ByteArrayOutputStream().apply {
      write(header("interrupted-marker.txt", '0', 0))
      write(ByteArray(512))
      write(header("unexpected-after-marker.txt", '0', 0))
    }.toByteArray()
    val interruptedOut = Files.createTempDirectory("tar-interrupted-end-marker").toFile()
    val interruptedResult = runCatching {
      TarGz.extract(interruptedEndMarker.inputStream(), interruptedOut, fs, decompress = { it })
    }
    assertTrue("the second end-marker block must also be zero-filled", interruptedResult.isFailure)
  }

  @Test
  fun `rejects empty and unterminated tar streams`() {
    val emptyOut = Files.createTempDirectory("tar-empty-stream").toFile()
    val emptyResult = runCatching {
      TarGz.extract(ByteArray(0).inputStream(), emptyOut, fs, decompress = { it })
    }
    assertTrue("an empty stream is not a valid tar archive", emptyResult.isFailure)

    val unterminatedArchive = ByteArrayOutputStream().apply {
      write(header("payload.txt", '0', 4))
      write("data".toByteArray())
      write(ByteArray(508))
    }.toByteArray()
    val unterminatedOut = Files.createTempDirectory("tar-missing-end-marker").toFile()
    val unterminatedResult = runCatching {
      TarGz.extract(unterminatedArchive.inputStream(), unterminatedOut, fs, decompress = { it })
    }

    assertTrue("a tar stream without its end marker must be rejected", unterminatedResult.isFailure)
    assertEquals("a complete entry may already be staged and published before missing terminator is found",
      "data", File(unterminatedOut, "payload.txt").readText())
  }

  @Test
  fun `rejects gzip archives with a corrupt trailer after the tar end marker`() {
    val validArchive = tarGz {
      file("verified.txt", "complete")
    }
    val corruptTrailer = validArchive.copyOf().apply {
      this[lastIndex] = (this[lastIndex].toInt() xor 0x01).toByte()
    }
    val out = Files.createTempDirectory("tar-corrupt-gzip-trailer").toFile()

    val result = runCatching {
      TarGz.extract(corruptTrailer.inputStream(), out, fs)
    }

    assertTrue("gzip trailer corruption must be detected after the tar end marker", result.isFailure)
  }

  @Test
  fun `rejects gzip archives truncated before their trailer is complete`() {
    val validArchive = tarGz {
      file("truncated-trailer.txt", "complete")
    }
    val truncatedArchive = validArchive.copyOf(validArchive.size - 4)
    val out = Files.createTempDirectory("tar-truncated-gzip-trailer").toFile()

    val result = runCatching {
      TarGz.extract(truncatedArchive.inputStream(), out, fs)
    }

    assertTrue("truncated gzip trailer must not be accepted as a complete archive", result.isFailure)
  }

  @Test
  fun `rejects malformed UTF-8 in PAX metadata instead of replacing invalid bytes`() {
    val body = " path=".toByteArray() + byteArrayOf(0xC3.toByte(), 0x28) + byteArrayOf(0x0A.toByte())
    var recordLength = body.size + 2
    while (true) {
      val updated = body.size + recordLength.toString().length + 1
      if (updated == recordLength) break
      recordLength = updated
    }
    val payload = "$recordLength ".toByteArray() + body
    val archive = tarGz {
      write(header("PaxHeader", 'x', payload.size))
      write(payload)
      write(ByteArray((512 - payload.size % 512) % 512))
      write(header("fallback.txt", '0', 0))
    }
    val out = Files.createTempDirectory("tar-pax-invalid-utf8").toFile()

    val result = runCatching { TarGz.extract(archive.inputStream(), out, fs) }

    assertTrue("malformed UTF-8 PAX metadata must reject the archive", result.isFailure)
    assertTrue("invalid metadata must not publish the fallback entry", out.listFiles().orEmpty().isEmpty())
  }

  @Test
  fun `rejects malformed UTF-8 in tar header path and link fields`() {
    fun malformedHeader(fieldOffset: Int, type: Char): ByteArray {
      val h = header(if (fieldOffset == 0) "name.txt" else "link", type, 0, "target")
      h[fieldOffset] = 0xC3.toByte()
      h[fieldOffset + 1] = 0x28
      for (i in 148 until 156) h[i] = ' '.code.toByte()
      val checksum = h.sumOf { it.toInt() and 0xFF }
      "%06o\u0000 ".format(checksum).toByteArray().copyInto(h, 148)
      return h
    }

    val malformedNameArchive = tarGz {
      write(malformedHeader(0, '0'))
      file("after-name.txt", "must-not-appear")
    }
    val nameOut = Files.createTempDirectory("tar-header-invalid-name").toFile()
    val nameResult = runCatching {
      TarGz.extract(malformedNameArchive.inputStream(), nameOut, fs)
    }
    assertTrue("malformed UTF-8 in the header path must reject the archive", nameResult.isFailure)
    assertTrue("invalid header path must not publish later entries", nameOut.listFiles().orEmpty().isEmpty())

    val malformedLinkArchive = tarGz {
      write(malformedHeader(157, '2'))
      file("after-link.txt", "must-not-appear")
    }
    val linkOut = Files.createTempDirectory("tar-header-invalid-link").toFile()
    val linkResult = runCatching {
      TarGz.extract(malformedLinkArchive.inputStream(), linkOut, fs)
    }
    assertTrue("malformed UTF-8 in the header link target must reject the archive", linkResult.isFailure)
    assertTrue("invalid link target must not publish later entries", linkOut.listFiles().orEmpty().isEmpty())
  }

  @Test
  fun `rejects negative strip-components before creating the destination`() {
    val parent = Files.createTempDirectory("tar-negative-strip").toFile()
    val out = File(parent, "not-created")
    val archive = tarGz { file("file.txt", "content") }

    val result = runCatching {
      TarGz.extract(archive.inputStream(), out, fs, stripComponents = -1)
    }

    assertTrue("negative strip-components must be rejected", result.isFailure)
    assertFalse("invalid options must be rejected before creating destination", out.exists())
  }

  @Test
  fun `rejects archives that exceed entry and expanded data limits`() {
    val data =
      tarGz {
        file("one.txt", "1234")
        file("two.txt", "5678")
      }

    val entryCountFailure = runCatching {
      TarGz.extract(data.inputStream(), Files.createTempDirectory("tar-count").toFile(), fs, maxEntries = 1)
    }
    val entrySizeFailure = runCatching {
      TarGz.extract(data.inputStream(), Files.createTempDirectory("tar-entry").toFile(), fs, maxEntryBytes = 3)
    }
    val expandedSizeFailure = runCatching {
      TarGz.extract(data.inputStream(), Files.createTempDirectory("tar-total").toFile(), fs, maxExpandedBytes = 7)
    }

    assertTrue("entry-count limit must reject the second file", entryCountFailure.isFailure)
    assertTrue("per-entry size limit must reject a 4-byte file", entrySizeFailure.isFailure)
    assertTrue("expanded-size limit must reject 8 bytes when capped at 7", expandedSizeFailure.isFailure)
  }

  @Test
  fun `allows safe relative symlinks and skips relative targets escaping the rootfs`() {
    val data = tarGz {
      write(header("top/bin/libc.so", '2', 0, "../lib/libc.so"))
      write(header("top/escape", '2', 0, "../../outside.txt"))
    }
    val out = Files.createTempDirectory("tar-relative-symlinks").toFile()

    val result = TarGz.extract(data.inputStream(), out, fs, stripComponents = 1)

    assertTrue(Files.isSymbolicLink(File(out, "bin/libc.so").toPath()))
    assertEquals("../lib/libc.so", Files.readSymbolicLink(File(out, "bin/libc.so").toPath()).toString())
    assertFalse(Files.exists(File(out, "escape").toPath()))
    assertTrue("escaping relative symlink should be reported as skipped", result.skipped >= 1)
  }

  @Test
  fun `consumes directory entry payload before reading the next tar header`() {
    val archive = tarGz {
      write(header("top/data", '5', 4))
      write("junk".toByteArray())
      write(ByteArray(508))
      file("top/after.txt", "next")
    }
    val out = Files.createTempDirectory("tar-directory-payload").toFile()
    val result = TarGz.extract(archive.inputStream(), out, fs, stripComponents = 1)

    assertTrue(File(out, "data").isDirectory)
    assertEquals("next", File(out, "after.txt").readText())
    assertEquals(1, result.dirs)
    assertEquals(1, result.files)
  }

  @Test
  fun `applies persistent global PAX values and local overrides`() {
    val archive = tarGz {
      pax(paxRecord("path", "top/global.txt") + paxRecord("size", "4"), type = 'g')
      write(header("top/first.txt", '0', 0))
      write("data".toByteArray())
      write(ByteArray(508))

      pax(paxRecord("path", "top/local.txt") + paxRecord("size", "3"))
      write(header("top/second.txt", '0', 0))
      write("xyz".toByteArray())
      write(ByteArray(509))

      pax(paxRecord("path", "") + paxRecord("size", ""), type = 'g')
      write(header("top/ordinary.txt", '0', 2))
      write("ok".toByteArray())
      write(ByteArray(510))
    }
    val out = Files.createTempDirectory("tar-pax-global").toFile()
    TarGz.extract(archive.inputStream(), out, fs, stripComponents = 1)
    assertEquals("data", File(out, "global.txt").readText())
    assertEquals("xyz", File(out, "local.txt").readText())
    assertEquals("ok", File(out, "ordinary.txt").readText())
    assertFalse(File(out, "first.txt").exists())
    assertFalse(File(out, "second.txt").exists())
  }

  @Test
  fun `validates PAX record framing and numeric size overrides`() {
    val validArchive = tarGz {
      pax(paxRecord("path", "top/renamed.txt") + paxRecord("size", "4"))
      write(header("top/original.txt", '0', 0))
      write("data".toByteArray())
      write(ByteArray(508))
    }
    val validOut = Files.createTempDirectory("tar-pax-valid").toFile()
    TarGz.extract(validArchive.inputStream(), validOut, fs, stripComponents = 1)
    assertEquals("data", File(validOut, "renamed.txt").readText())
    assertFalse(File(validOut, "original.txt").exists())

    val malformedLengthArchive = tarGz {
      pax("8 path=x\n")
      write(header("top/file.txt", '0', 0))
    }
    val malformedLengthResult = runCatching {
      TarGz.extract(malformedLengthArchive.inputStream(), Files.createTempDirectory("tar-pax-length").toFile(), fs)
    }
    assertTrue("PAX records with inconsistent lengths must be rejected", malformedLengthResult.isFailure)

    val overflowingRecordArchive = tarGz {
      pax(paxRecord("comment", "ok") + "9223372036854775807 key=x\\n")
      write(header("top/after-overflow.txt", '0', 0))
    }
    val overflowingRecordResult = runCatching {
      TarGz.extract(
        overflowingRecordArchive.inputStream(),
        Files.createTempDirectory("tar-pax-record-overflow").toFile(),
        fs
      )
    }
    assertTrue(
      "PAX record-end addition that overflows Long must be rejected",
      overflowingRecordResult.isFailure
    )

    for (invalidSize in listOf("-1", "+1", "9223372036854775808")) {
      val invalidSizeArchive = tarGz {
        pax(paxRecord("size", invalidSize))
        write(header("top/file.txt", '0', 0))
      }
      val invalidSizeResult = runCatching {
        TarGz.extract(invalidSizeArchive.inputStream(), Files.createTempDirectory("tar-pax-size").toFile(), fs)
      }
      assertTrue("invalid PAX size '$invalidSize' must be rejected", invalidSizeResult.isFailure)
    }
  }

  @Test
  fun `rejects overflowing base256 tar sizes and block padding overflow`() {
    fun base256Header(name: String, value: ByteArray, type: Char = '0'): ByteArray {
      require(value.size == 12)
      val h = header(name, type, 0)
      value.copyInto(h, 124)
      for (i in 148 until 156) h[i] = ' '.code.toByte()
      val sum = h.sumOf { it.toInt() and 0xFF }
      "%06o\u0000 ".format(sum).toByteArray().copyInto(h, 148)
      return h
    }

    val wrappedValue = ByteArray(12).apply {
      this[0] = 0x80.toByte()
      this[1] = 0x01
      this[11] = 0x01
    }
    val overflowArchive = tarGz {
      write(base256Header("overflow.txt", wrappedValue))
      write(ByteArray(512))
    }
    val overflowResult = runCatching {
      TarGz.extract(
        overflowArchive.inputStream(),
        Files.createTempDirectory("tar-numeric-overflow").toFile(),
        fs,
        maxEntryBytes = Long.MAX_VALUE,
        maxExpandedBytes = Long.MAX_VALUE
      )
    }
    assertTrue("base-256 values that overflow Long must be rejected", overflowResult.isFailure)

    val malformedOctal = header("bad-octal.txt", '0', 0).apply {
      this[124] = '8'.code.toByte()
      for (i in 148 until 156) this[i] = ' '.code.toByte()
      val sum = sumOf { it.toInt() and 0xFF }
      "%06o\u0000 ".format(sum).toByteArray().copyInto(this, 148)
    }
    val malformedArchive = tarGz { write(malformedOctal) }
    val malformedResult = runCatching {
      TarGz.extract(malformedArchive.inputStream(), Files.createTempDirectory("tar-bad-octal").toFile(), fs)
    }
    assertTrue("invalid octal digits must be rejected", malformedResult.isFailure)

    val maxValue = ByteArray(12).apply {
      this[0] = 0x80.toByte()
      this[4] = 0x7F
      for (i in 5 until 12) this[i] = 0xFF.toByte()
    }
    val paddingArchive = tarGz { write(base256Header("padding.txt", maxValue, type = '2')) }
    val paddingResult = runCatching {
      TarGz.extract(
        paddingArchive.inputStream(),
        Files.createTempDirectory("tar-padding-overflow").toFile(),
        fs,
        maxEntryBytes = Long.MAX_VALUE,
        maxExpandedBytes = Long.MAX_VALUE
      )
    }
    assertTrue("block-padding arithmetic overflow must be rejected", paddingResult.isFailure)
  }

  @Test
  fun `extracts a valid hard link from an earlier regular file`() {
    val data = tarGz {
      file("top/etc/source.txt", "trusted")
      write(header("top/etc/copy.txt", '1', 0, "top/etc/source.txt"))
    }
    val out = Files.createTempDirectory("tar-hardlink-valid").toFile()

    val result = TarGz.extract(data.inputStream(), out, fs, stripComponents = 1)

    assertEquals("trusted", File(out, "etc/copy.txt").readText())
    assertTrue(result.files >= 2)
  }

  @Test
  fun `checks cancellation immediately before publishing empty regular and hard-link entries`() {
    val regularArchive = tarGz { write(header("empty.txt", '0', 0)) }
    val regularOut = Files.createTempDirectory("tar-empty-regular-cancel").toFile()
    val regularPrevious = File(regularOut, "empty.txt")
    regularPrevious.writeText("previous")
    var regularChecks = 0
    val regularResult = runCatching {
      TarGz.extract(regularArchive.inputStream(), regularOut, fs, shouldContinue = {
        regularChecks++
        regularChecks < 2
      })
    }
    assertTrue("empty regular entry must observe cancellation before publication", regularResult.isFailure)
    assertEquals("previous", regularPrevious.readText())
    assertEquals(setOf("empty.txt"), regularOut.listFiles().orEmpty().map { it.name }.toSet())

    val hardLinkArchive = tarGz {
      write(header("source.txt", '0', 0))
      write(header("copy.txt", '1', 0, "source.txt"))
    }
    val hardLinkOut = Files.createTempDirectory("tar-empty-hardlink-cancel").toFile()
    val hardLinkPrevious = File(hardLinkOut, "copy.txt")
    hardLinkPrevious.writeText("previous")
    var hardLinkChecks = 0
    val hardLinkResult = runCatching {
      TarGz.extract(hardLinkArchive.inputStream(), hardLinkOut, fs, shouldContinue = {
        hardLinkChecks++
        hardLinkChecks < 4
      })
    }
    assertTrue("empty hard-link entry must observe cancellation before publication", hardLinkResult.isFailure)
    assertTrue("source entry should have completed", File(hardLinkOut, "source.txt").exists())
    assertEquals("previous", hardLinkPrevious.readText())
    assertEquals(setOf("source.txt", "copy.txt"), hardLinkOut.listFiles().orEmpty().map { it.name }.toSet())
  }

  @Test
  fun `cancels during a hard-link copy and preserves the previous destination`() {
    val payload = "x".repeat(128 * 1024)
    val archive = tarGz {
      file("top/source.txt", payload)
      write(header("top/copy.txt", '1', 0, "top/source.txt"))
    }
    val out = Files.createTempDirectory("tar-hardlink-cancel").toFile()
    val previous = File(out, "copy.txt")
    previous.writeText("previous complete content")
    var checks = 0

    val result = runCatching {
      TarGz.extract(archive.inputStream(), out, fs, stripComponents = 1, shouldContinue = {
        checks++
        checks < 6
      })
    }

    assertTrue("cancellation during hard-link copying must fail extraction", result.isFailure)
    assertEquals(payload, File(out, "source.txt").readText())
    assertEquals("previous complete content", previous.readText())
    assertEquals("temporary hard-link output must be cleaned up", setOf("source.txt", "copy.txt"), out.listFiles().orEmpty().map { it.name }.toSet())
  }

  @Test
  fun `skips hard links whose targets traverse outside the extraction root`() {
    val data = tarGz {
      file("top/safe.txt", "safe")
      write(header("top/escape.txt", '1', 0, "../../outside.txt"))
    }
    val out = Files.createTempDirectory("tar-hardlink-escape").toFile()
    val outside = File(out.parentFile, "outside.txt")
    outside.delete()

    val result = TarGz.extract(data.inputStream(), out, fs, stripComponents = 1)

    assertFalse("unsafe hard-link target must not create an outside file", outside.exists())
    assertFalse(File(out, "escape.txt").exists())
    assertTrue("unsafe hard link should be reported as skipped", result.skipped >= 1)
  }

  @Test
  fun `preserves existing destinations when symlink or hard-link payloads are truncated`() {
    fun compressed(raw: ByteArray): ByteArray =
      ByteArrayOutputStream().also { output ->
        GZIPOutputStream(output).use { it.write(raw) }
      }.toByteArray()

    val symlinkRaw = ByteArrayOutputStream().apply {
      write(header("link", '2', 4, "target"))
    }.toByteArray()
    val symlinkOut = Files.createTempDirectory("tar-truncated-symlink").toFile()
    val previousLink = File(symlinkOut, "link")
    previousLink.writeText("previous destination")
    val symlinkResult = runCatching {
      TarGz.extract(compressed(symlinkRaw).inputStream(), symlinkOut, fs)
    }
    assertTrue("truncated symlink payload must fail extraction", symlinkResult.isFailure)
    assertEquals("previous destination", previousLink.readText())
    assertEquals(setOf("link"), symlinkOut.listFiles().orEmpty().map { it.name }.toSet())

    val hardLinkRaw = ByteArrayOutputStream().apply {
      write(header("source.txt", '0', 7))
      write("trusted".toByteArray())
      write(ByteArray(505))
      write(header("copy.txt", '1', 4, "source.txt"))
    }.toByteArray()
    val hardLinkOut = Files.createTempDirectory("tar-truncated-hardlink").toFile()
    val previousCopy = File(hardLinkOut, "copy.txt")
    previousCopy.writeText("previous destination")
    val hardLinkResult = runCatching {
      TarGz.extract(compressed(hardLinkRaw).inputStream(), hardLinkOut, fs)
    }
    assertTrue("truncated hard-link payload must fail extraction", hardLinkResult.isFailure)
    assertEquals("trusted", File(hardLinkOut, "source.txt").readText())
    assertEquals("previous destination", previousCopy.readText())
    assertEquals(setOf("source.txt", "copy.txt"), hardLinkOut.listFiles().orEmpty().map { it.name }.toSet())
  }

  @Test
  fun `rejects truncated file bodies instead of accepting partial content`() {
    val rawTar = ByteArrayOutputStream().apply {
      write(header("partial.txt", '0', 8))
      write("tiny".toByteArray())
    }.toByteArray()
    val compressed = ByteArrayOutputStream().also { output ->
      GZIPOutputStream(output).use { it.write(rawTar) }
    }.toByteArray()

    val out = Files.createTempDirectory("tar-truncated").toFile()
    val existing = File(out, "partial.txt")
    existing.writeText("previous complete content")
    val result = runCatching {
      TarGz.extract(compressed.inputStream(), out, fs)
    }
    assertTrue("truncated tar body must be rejected", result.isFailure)
    assertEquals("previous complete content", existing.readText())
    assertTrue("temporary extraction files must be cleaned up", out.listFiles().orEmpty().toList() == listOf(existing))
  }

  @Test
  fun `cancels during a large tar file body and removes staged output`() {
    val payload = "x".repeat(128 * 1024)
    val data = tarGz { file("cancelled.txt", payload) }
    val out = Files.createTempDirectory("tar-cancel").toFile()
    var checks = 0

    val result = runCatching {
      TarGz.extract(data.inputStream(), out, fs, shouldContinue = {
        checks++
        checks < 3
      })
    }

    assertTrue("cancellation during entry copying must fail extraction", result.isFailure)
    assertFalse("cancelled entry must not be published", File(out, "cancelled.txt").exists())
    assertTrue("temporary extraction file must be cleaned up", out.listFiles().orEmpty().isEmpty())
  }

  @Test
  fun `cancels while reading GNU long-name metadata`() {
    val longName = "nested/" + "x".repeat(200)
    val metadata = (longName + "\u0000").toByteArray()
    val archive = tarGz {
      write(header("././@LongLink", 'L', metadata.size))
      write(metadata)
      write(ByteArray((512 - metadata.size % 512) % 512))
      file(longName, "content")
    }
    val out = Files.createTempDirectory("tar-cancel-metadata").toFile()
    var checks = 0

    val result = runCatching {
      TarGz.extract(archive.inputStream(), out, fs, shouldContinue = {
        checks++
        checks < 2
      })
    }

    assertTrue("cancellation during GNU metadata read must fail extraction", result.isFailure)
    assertTrue("metadata cancellation must not publish an entry", out.listFiles().orEmpty().isEmpty())
  }

  @Test
  fun `cancels while reading GNU long-link and global PAX metadata`() {
    val longLink = "target/" + "x".repeat(200)
    val cases = listOf(
      "gnu-long-link" to tarGz {
        val metadata = (longLink + "\u0000").toByteArray()
        write(header("././@LongLink", 'K', metadata.size))
        write(metadata)
        write(ByteArray((512 - metadata.size % 512) % 512))
        write(header("link", '2', 0, longLink))
      },
      "global-pax" to tarGz {
        val metadata = paxRecord("comment", "x".repeat(200))
        pax(metadata, type = 'g')
        file("after.txt", "content")
      }
    )

    for ((label, archive) in cases) {
      val out = Files.createTempDirectory("tar-cancel-$label").toFile()
      var checks = 0
      val result = runCatching {
        TarGz.extract(archive.inputStream(), out, fs, shouldContinue = {
          checks++
          checks < 2
        })
      }
      assertTrue("$label metadata cancellation must fail extraction", result.isFailure)
      assertTrue("$label metadata cancellation must not publish entries", out.listFiles().orEmpty().isEmpty())
    }
  }

  @Test
  fun `cancels while reading a partial tar header`() {
    val rawArchive = ByteArrayOutputStream().apply {
      write(header("partial-header.txt", '0', 4))
      write("data".toByteArray())
      write(ByteArray(508))
      write(ByteArray(1024))
    }.toByteArray()
    val slowInput = object : java.io.ByteArrayInputStream(rawArchive) {
      override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        super.read(buffer, offset, minOf(length, 1))
    }
    val out = Files.createTempDirectory("tar-cancel-header").toFile()
    var checks = 0

    val result = runCatching {
      TarGz.extract(
        slowInput,
        out,
        fs,
        decompress = { it },
        shouldContinue = {
          checks++
          checks < 3
        }
      )
    }

    assertTrue("cancellation during a partial header read must fail extraction", result.isFailure)
    assertFalse("partial header must not publish an entry", File(out, "partial-header.txt").exists())
    assertTrue("partial header cancellation must not leave files", out.listFiles().orEmpty().isEmpty())
  }

  @Test
  fun `reports cancellation before extraction instead of returning success`() {
    val archive = tarGz { file("before.txt", "content") }
    val out = Files.createTempDirectory("tar-cancel-before").toFile()

    val result = runCatching {
      TarGz.extract(archive.inputStream(), out, fs, shouldContinue = { false })
    }

    assertTrue("pre-cancelled extraction must fail", result.isFailure)
    assertTrue("pre-cancelled extraction must not publish files", out.listFiles().orEmpty().isEmpty())
  }

  @Test
  fun `reports cancellation between entries instead of returning a partial success result`() {
    val archive = tarGz {
      file("first.txt", "complete")
      file("second.txt", "must-not-appear")
    }
    val out = Files.createTempDirectory("tar-cancel-between").toFile()
    var checks = 0

    val result = runCatching {
      TarGz.extract(archive.inputStream(), out, fs, shouldContinue = {
        checks++
        checks < 6
      })
    }

    assertTrue("cancellation between entries must fail extraction", result.isFailure)
    assertEquals("complete", File(out, "first.txt").readText())
    assertFalse("later entries must not be processed", File(out, "second.txt").exists())
  }

  @Test
  fun `parses alpine release index`() {
    val yaml =
      "-\n  flavor: alpine-minirootfs\n  iso: alpine-minirootfs-3.22.1-aarch64.tar.gz\n  sha256: ABCD\n"
    val f = ReleaseIndex.findMiniRootfs(yaml)
    assertNotNull(f)
    assertEquals("alpine-minirootfs-3.22.1-aarch64.tar.gz", f!!.fileName)
    assertEquals("abcd", f.sha256)
    assertNull(ReleaseIndex.findMiniRootfs("nothing here"))
  }

  @Test
  fun `picks newest ubuntu base and builds kali and debian sources`() {
    val h = "a".repeat(64)
    val sums =
      "$h *ubuntu-base-24.04-base-arm64.tar.gz\n$h *ubuntu-base-24.04.3-base-arm64.tar.gz\n$h *ubuntu-base-24.04.3-base-amd64.tar.gz\n"
    val u = RootfsResolver.ubuntuFromSums(sums, "https://x/", "arm64")
    assertEquals("ubuntu-base-24.04.3-base-arm64.tar.gz", u!!.fileName)
    assertNull(RootfsResolver.ubuntuFromSums(sums, "https://x/", "armhf"))
    val name = "kali-nethunter-rootfs-minimal-arm64.tar.xz"
    val k = RootfsResolver.kaliFromSums("a".repeat(64) + "  " + name + "\n", "arm64")!!
    assertTrue(k.xz && k.stripComponents == 1 && k.sha256 == "a".repeat(64))
    assertTrue(RootfsResolver.kaliFromSums("", "arm64") == null)
    assertEquals(h, RootfsResolver.firstHash("$h  file", 64))
    assertTrue(RootfsResolver.debian("arm64", h).url.contains("dist-arm64v8"))
  }
}
