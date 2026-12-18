package com.example.shell

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.zip.GZIPInputStream

/** Platform-specific filesystem operations that plain java.io cannot do on Android (API 24+). */
interface FsOps {
  fun symlink(target: String, link: File)

  fun chmod(file: File, mode: Int)

  /** Returns the link target if [file] is a symbolic link (even a dangling one), else null. */
  fun readlink(file: File): String?
}

/** Result of a tar.gz extraction. */
data class ExtractResult(val files: Int, val dirs: Int, val symlinks: Int, val skipped: Int)

/**
 * Minimal, dependency-free tar.gz extractor (ustar, GNU long names, pax headers, symlinks, hard
 * links). It refuses entries that would be written outside [destDir].
 */
object TarGz {

  private const val BLOCK = 512

  fun extract(
    input: InputStream,
    destDir: File,
    fs: FsOps,
    stripComponents: Int = 0,
    decompress: (InputStream) -> InputStream = { GZIPInputStream(it, 64 * 1024) },
    shouldContinue: () -> Boolean = { true },
    maxEntries: Int = 1_000_000,
    maxEntryBytes: Long = 16L * 1024L * 1024L * 1024L,
    maxExpandedBytes: Long = 64L * 1024L * 1024L * 1024L,
  ): ExtractResult {
    require(maxEntries > 0 && maxEntryBytes > 0L && maxExpandedBytes > 0L) {
      "Archive safety limits must be positive."
    }
    require(stripComponents >= 0) {
      "Tar strip-components must not be negative."
    }
    if (fs.readlink(destDir) != null) {
      throw IOException("Extraction destination must not be a symbolic link.")
    }
    destDir.mkdirs()
    if (!destDir.isDirectory) {
      throw IOException("Extraction destination must be a directory.")
    }
    val root = destDir.canonicalFile
    val tar = decompress(progressSafe(input).buffered(64 * 1024))
    val header = ByteArray(BLOCK)
    var files = 0
    var dirs = 0
    var links = 0
    var skipped = 0
    var entryCount = 0
    var expandedBytes = 0L
    var longName: String? = null
    var longLink: String? = null
    var paxName: String? = null
    var paxLink: String? = null
    var paxSize = -1L
    val globalPax = HashMap<String, String>()

    while (true) {
      if (!shouldContinue()) throw IOException("Cancelled.")
      if (!readBlock(tar, header, shouldContinue)) {
        throw EOFException("Tar archive is missing its end-of-archive marker.")
      }
      if (header.all { it == 0.toByte() }) {
        // POSIX tar archives terminate with two consecutive zero-filled records.
        val endMarker = ByteArray(BLOCK)
        if (!readBlock(tar, endMarker, shouldContinue)) {
          throw EOFException("Tar archive is missing its second end-of-archive block.")
        }
        if (endMarker.any { it != 0.toByte() }) {
          throw IOException("Tar archive has an invalid second end-of-archive block.")
        }
        // Drain the decompressed stream so GZIPInputStream validates its CRC and size trailer.
        drainToEnd(tar, shouldContinue)
        break
      }
      if (!InstallSafety.isValidTarHeaderChecksum(header)) {
        throw IOException("Invalid tar header checksum.")
      }
      entryCount++
      if (entryCount > maxEntries) throw IOException("Archive contains too many entries.")

      val type = header[156].toInt().toChar()
      var size = parseNumeric(header, 124, 12)
      val effectivePaxSize = if (paxSize >= 0L) paxSize else globalPax["size"]?.let { parsePaxSize(it) } ?: -1L
      if (effectivePaxSize >= 0 && (type == '0' || type == '\u0000')) size = effectivePaxSize
      if (size < 0L || size > maxEntryBytes) throw IOException("Archive entry size is invalid or exceeds the safety limit.")
      if (expandedBytes > maxExpandedBytes - size) throw IOException("Archive exceeds the expanded-size safety limit.")
      expandedBytes += size

      when (type) {
        'L' -> {
          longName = readString(tar, size, shouldContinue = shouldContinue)
          continue
        }
        'K' -> {
          longLink = readString(tar, size, shouldContinue = shouldContinue)
          continue
        }
        'x' -> {
          val pax = parsePax(readString(tar, size, trim = false, shouldContinue = shouldContinue))
          pax["path"]?.let {
            if (it.isEmpty() || it.indexOf('\u0000') >= 0) throw IOException("Invalid PAX path value.")
            paxName = it
          }
          pax["linkpath"]?.let {
            if (it.isEmpty() || it.indexOf('\u0000') >= 0) throw IOException("Invalid PAX linkpath value.")
            paxLink = it
          }
          pax["size"]?.let { paxSize = parsePaxSize(it) }
          continue
        }
        'g' -> {
          val updates = parsePax(readString(tar, size, trim = false, shouldContinue = shouldContinue))
          for ((key, value) in updates) {
            if (value.isEmpty()) {
              globalPax.remove(key)
            } else {
              if ((key == "path" || key == "linkpath") && value.indexOf('\u0000') >= 0) {
                throw IOException("Invalid global PAX path value.")
              }
              if (key == "size") parsePaxSize(value)
              globalPax[key] = value
            }
          }
          continue
        }
      }

      var name = longName ?: paxName ?: globalPax["path"] ?: entryName(header)
      val linkName = longLink ?: paxLink ?: globalPax["linkpath"] ?: cString(header, 157, 100)
      longName = null
      longLink = null
      paxName = null
      paxLink = null
      paxSize = -1L

      if (!InstallSafety.isSafeArchiveEntry(name)) {
        throw IOException("Archive contains an absolute or traversing path.")
      }
      name = stripPath(name, stripComponents)
      if (name.isEmpty() || name == ".") {
        skipFully(tar, padded(size), shouldContinue)
        continue
      }
      val mode = parseNumeric(header, 100, 8).toInt()
      val target = File(root, name)
      if (!isInside(root, target)) {
        skipFully(tar, padded(size), shouldContinue)
        skipped++
        continue
      }

      when (type) {
        '5' -> {
          // Directory entries can carry a body in malformed or non-standard archives; consume it
          // before processing the next header so the tar stream remains correctly aligned.
          skipFully(tar, padded(size), shouldContinue)
          if (!prepareParent(root, target, fs)) {
            skipped++
          } else {
            if (fs.readlink(target) != null || (target.exists() && !target.isDirectory)) {
              if (!target.delete()) {
                skipped++
                continue
              }
            }
            if (target.exists() || target.mkdirs()) {
              if (fs.readlink(target) == null && target.canonicalFile.toPath().startsWith(root.toPath())) {
                fs.chmod(target, mode or 0x1C0) // keep owner rwx so we can always clean up
                dirs++
              } else {
                skipped++
              }
            } else {
              skipped++
            }
          }
        }
        '2' -> {
          // Consume the complete declared body before changing the destination. A malformed
          // symlink entry must not delete or replace an existing file before truncation is found.
          skipFully(tar, padded(size), shouldContinue)
          if (!prepareParent(root, target, fs) ||
            !isSafeSymlinkTarget(root, target, linkName)
          ) {
            skipped++
          } else {
            val temporary = File.createTempFile(".sa4c-symlink-", ".partial", target.parentFile)
            var published = false
            try {
              if (!temporary.delete()) throw IOException("Unable to prepare temporary symlink path.")
              fs.symlink(linkName, temporary)
              if (!shouldContinue()) throw IOException("Cancelled.")
              if (!removeExistingTarget(root, target, fs)) {
                skipped++
              } else {
                if (!temporary.renameTo(target)) {
                  throw IOException("Unable to publish extracted symlink entry.")
                }
                published = true
                links++
              }
            } finally {
              if (!published) temporary.delete()
            }
          }
        }
        '1' -> {
          // A hard-link header may declare a non-standard body; consume it before publishing.
          skipFully(tar, padded(size), shouldContinue)
          val src = File(root, stripPath(linkName, stripComponents))
          if (!InstallSafety.isSafeArchiveEntry(linkName) ||
            !prepareParent(root, target, fs) ||
            !isInside(root, src) ||
            !src.canonicalFile.toPath().startsWith(root.toPath()) ||
            fs.readlink(src) != null ||
            !src.isFile
          ) {
            skipped++
          } else {
            val sourceLength = src.length()
            val temporary = File.createTempFile(".sa4c-link-", ".partial", target.parentFile)
            var published = false
            try {
              java.io.FileInputStream(src).use { source ->
                FileOutputStream(temporary).use { out ->
                  copyExact(source, out, sourceLength, shouldContinue)
                }
              }
              if (src.length() != sourceLength) {
                throw IOException("Hard-link source changed during extraction.")
              }
              fs.chmod(temporary, mode or 0x180)
              if (!shouldContinue()) throw IOException("Cancelled.")
              if (!removeExistingTarget(root, target, fs)) {
                skipped++
              } else {
                if (!temporary.renameTo(target)) {
                  throw IOException("Unable to publish extracted hard-link entry.")
                }
                published = true
                files++
              }
            } finally {
              if (!published) temporary.delete()
            }
          }
        }
        '0',
        '\u0000',
        '7' -> {
          if (!prepareParent(root, target, fs)) {
            skipFully(tar, padded(size), shouldContinue)
            skipped++
          } else {
            val temporary = File.createTempFile(".sa4c-", ".partial", target.parentFile)
            var published = false
            try {
              FileOutputStream(temporary).use { out -> copyExact(tar, out, size, shouldContinue) }
              skipFully(tar, padded(size) - size, shouldContinue)
              fs.chmod(temporary, mode or 0x180) // owner rw at least
              // Keep an existing destination intact until the replacement payload is complete.
              if (!shouldContinue()) throw IOException("Cancelled.")
              if (!removeExistingTarget(root, target, fs)) {
                skipped++
              } else {
                if (!temporary.renameTo(target)) {
                  throw IOException("Unable to publish extracted archive entry.")
                }
                published = true
                files++
              }
            } finally {
              if (!published) temporary.delete()
            }
          }
        }
        else -> {
          skipFully(tar, padded(size), shouldContinue)
          skipped++
        }
      }
    }
    return ExtractResult(files, dirs, links, skipped)
  }

  private fun stripPath(path: String, strip: Int): String {
    val parts = path.trimStart('/').split('/').filter { it.isNotEmpty() && it != "." }
    return parts.drop(strip).joinToString("/")
  }

  private fun isInside(root: File, f: File): Boolean {
    val p = f.absoluteFile.toPath().normalize()
    return p.startsWith(root.toPath())
  }

  /**
   * Absolute symlink targets are valid Linux-rootfs paths (PRoot interprets them in the guest
   * root). Relative targets must remain within the extracted rootfs when resolved from the link.
   */
  private fun isSafeSymlinkTarget(root: File, link: File, linkName: String): Boolean {
    if (linkName.isEmpty() || linkName.indexOf('\u0000') >= 0) return false
    val target = File(linkName)
    if (target.isAbsolute) return true
    val parent = link.parentFile ?: return false
    val resolved = parent.toPath().resolve(target.toPath()).normalize()
    return resolved.startsWith(root.toPath())
  }

  /** Removes an existing entry without following a symbolic link at the destination. */
  private fun removeExistingTarget(root: File, target: File, fs: FsOps): Boolean {
    if (!prepareParent(root, target, fs)) return false
    if (fs.readlink(target) != null) return target.delete()
    if (!target.exists()) return true
    return if (target.isDirectory) target.deleteRecursively() else target.delete()
  }

  /**
   * Creates the parent directories of [target] one by one and refuses to continue if any of them is a
   * symbolic link, so an archive can never write through a link to somewhere outside [root].
   */
  private fun prepareParent(root: File, target: File, fs: FsOps): Boolean {
    val parent = target.parentFile ?: return false
    val rel = root.toPath().relativize(parent.absoluteFile.toPath().normalize()).toString()
    var cur = root
    if (rel.isNotEmpty()) {
      for (seg in rel.split('/')) {
        if (seg.isEmpty()) continue
        cur = File(cur, seg)
        if (fs.readlink(cur) != null) return false
        if (!cur.exists() && !cur.mkdir()) return false
        if (!cur.isDirectory) return false
      }
    }
    return true
  }

  private fun padded(size: Long): Long {
    if (size < 0L) throw IOException("Tar entry size cannot be negative.")
    return try {
      Math.multiplyExact(Math.addExact(size, (BLOCK - 1).toLong()) / BLOCK, BLOCK.toLong())
    } catch (_: ArithmeticException) {
      throw IOException("Tar entry size overflows block padding.")
    }
  }

  /** Reads through EOF so decompressor trailers (including gzip CRC/size) are validated. */
  private fun drainToEnd(input: InputStream, shouldContinue: () -> Boolean) {
    val buffer = ByteArray(8192)
    while (true) {
      if (!shouldContinue()) throw IOException("Cancelled.")
      if (readProgress(input, buffer, 0, buffer.size) < 0) return
    }
  }

  /**
   * Normalizes zero-length bulk reads before buffering or decompression, whose implementations
   * may otherwise interpret a temporary zero as end-of-stream.
   */
  private fun progressSafe(input: InputStream): InputStream =
    object : InputStream() {
      override fun read(): Int = input.read()

      override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val count = input.read(buffer, offset, length)
        if (count != 0) return count
        val single = input.read()
        if (single < 0) return -1
        buffer[offset] = single.toByte()
        return 1
      }
    }

  /**
   * Makes progress even for InputStreams that temporarily return zero from a non-empty bulk read.
   * The single-byte fallback prevents extraction loops from spinning forever on such streams.
   */
  private fun readProgress(input: InputStream, buffer: ByteArray, offset: Int, length: Int): Int {
    val count = input.read(buffer, offset, length)
    if (count != 0) return count
    val single = input.read()
    if (single < 0) return -1
    buffer[offset] = single.toByte()
    return 1
  }

  private fun readBlock(input: InputStream, buf: ByteArray, shouldContinue: () -> Boolean): Boolean {
    var off = 0
    while (off < buf.size) {
      if (!shouldContinue()) throw IOException("Cancelled.")
      val n = readProgress(input, buf, off, buf.size - off)
      if (n < 0) return if (off == 0) false else throw EOFException("Truncated tar header")
      off += n
    }
    return true
  }

  private fun skipFully(input: InputStream, count: Long, shouldContinue: () -> Boolean = { true }) {
    var left = count
    val sink = ByteArray(8192)
    while (left > 0) {
      if (!shouldContinue()) throw IOException("Cancelled.")
      val n = readProgress(input, sink, 0, minOf(left, sink.size.toLong()).toInt())
      if (n < 0) throw EOFException("Truncated tar body")
      left -= n
    }
  }

  private fun copyExact(input: InputStream, out: FileOutputStream, size: Long, shouldContinue: () -> Boolean) {
    var left = size
    val buf = ByteArray(64 * 1024)
    while (left > 0) {
      if (!shouldContinue()) throw IOException("Cancelled.")
      val n = readProgress(input, buf, 0, minOf(left, buf.size.toLong()).toInt())
      if (n < 0) throw EOFException("Truncated tar body")
      out.write(buf, 0, n)
      left -= n
    }
  }

  private fun readString(input: InputStream, size: Long, trim: Boolean = true, shouldContinue: () -> Boolean = { true }): String {
    if (size < 0L || size > 1024L * 1024L) {
      throw IOException("Tar metadata entry exceeds the 1 MiB safety limit.")
    }
    val bos = ByteArrayOutputStream()
    var left = size
    val buf = ByteArray(4096)
    while (left > 0) {
      if (!shouldContinue()) throw IOException("Cancelled.")
      val n = readProgress(input, buf, 0, minOf(left, buf.size.toLong()).toInt())
      if (n < 0) throw EOFException("Truncated tar body")
      bos.write(buf, 0, n)
      left -= n
    }
    skipFully(input, padded(size) - size, shouldContinue)
    val text = try {
      Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bos.toByteArray()))
        .toString()
    } catch (_: CharacterCodingException) {
      throw IOException("Tar metadata is not valid UTF-8.")
    }
    return if (trim) text.trimEnd('\u0000', '\n') else text
  }

  private fun parsePax(text: String): Map<String, String> {
    val map = HashMap<String, String>()
    val bytes = text.toByteArray(Charsets.UTF_8)
    var offset = 0
    if (bytes.isEmpty()) throw IOException("PAX metadata header is empty.")
    while (offset < bytes.size) {
      var separator = offset
      while (separator < bytes.size && bytes[separator] in '0'.code.toByte()..'9'.code.toByte()) {
        separator++
      }
      if (separator == offset || separator >= bytes.size || bytes[separator] != ' '.code.toByte()) {
        throw IOException("Malformed PAX record length.")
      }
      val lengthText = String(bytes, offset, separator - offset, Charsets.US_ASCII)
      val recordLength = lengthText.toLongOrNull()
        ?: throw IOException("PAX record length is outside the supported range.")
      if (recordLength <= (separator - offset + 4).toLong()) {
        throw IOException("PAX record is too short.")
      }
      val recordEndLong = try {
        Math.addExact(offset.toLong(), recordLength)
      } catch (_: ArithmeticException) {
        throw IOException("PAX record end exceeds the supported integer range.")
      }
      if (recordEndLong > bytes.size.toLong()) {
        throw IOException("Truncated PAX record.")
      }
      val recordEnd = recordEndLong.toInt()
      if (bytes[recordEnd - 1] != '\n'.code.toByte()) {
        throw IOException("PAX record is missing its newline terminator.")
      }
      val valueStart = separator + 1
      val record = String(bytes, valueStart, recordEnd - valueStart - 1, Charsets.UTF_8)
      if (record.indexOf('\u0000') >= 0) throw IOException("PAX record contains a NUL byte.")
      val equals = record.indexOf('=')
      if (equals <= 0) throw IOException("Malformed PAX key/value record.")
      val key = record.substring(0, equals)
      if (key.any { !(it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '.' || it == '_' || it == '-') }) {
        throw IOException("Invalid PAX key.")
      }
      map[key] = record.substring(equals + 1)
      offset = recordEnd
    }
    return map
  }

  private fun parsePaxSize(value: String): Long {
    if (value.isEmpty() || value.any { it !in '0'..'9' }) {
      throw IOException("PAX size must be a non-negative decimal integer.")
    }
    return value.toLongOrNull()
      ?: throw IOException("PAX size exceeds the supported integer range.")
  }

  private fun entryName(h: ByteArray): String {
    val name = cString(h, 0, 100)
    val magic = cString(h, 257, 6)
    val prefix = if (magic.startsWith("ustar")) cString(h, 345, 155) else ""
    return if (prefix.isEmpty()) name else "$prefix/$name"
  }

  private fun cString(b: ByteArray, off: Int, len: Int): String {
    var end = off
    while (end < off + len && b[end] != 0.toByte()) end++
    return try {
      Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(b, off, end - off))
        .toString()
    } catch (_: CharacterCodingException) {
      throw IOException("Tar header text is not valid UTF-8.")
    }
  }

  private fun parseNumeric(b: ByteArray, off: Int, len: Int): Long {
    val first = b[off].toInt() and 0xFF
    if ((first and 0x80) != 0) { // GNU base-256 encoding
      if ((first and 0x40) != 0) throw IOException("Negative tar numeric fields are not supported.")
      var value = (first and 0x3F).toLong()
      try {
        for (i in 1 until len) {
          value = Math.addExact(Math.multiplyExact(value, 256L), (b[off + i].toInt() and 0xFF).toLong())
        }
      } catch (_: ArithmeticException) {
        throw IOException("Tar numeric field exceeds the supported integer range.")
      }
      return value
    }

    var value = 0L
    var sawDigit = false
    var started = false
    var ended = false
    for (i in off until off + len) {
      val c = b[i].toInt() and 0xFF
      if (c == 0) {
        ended = true
        continue
      }
      if (c == ' '.code) {
        if (started) ended = true
        continue
      }
      if (c < '0'.code || c > '7'.code || ended) {
        throw IOException("Invalid octal tar numeric field.")
      }
      sawDigit = true
      started = true
      try {
        value = Math.addExact(Math.multiplyExact(value, 8L), (c - '0'.code).toLong())
      } catch (_: ArithmeticException) {
        throw IOException("Tar numeric field exceeds the supported integer range.")
      }
    }
    return if (sawDigit) value else 0L
  }
}
