package com.example.shell

import java.io.File
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/** SA4C native Android userland with staged installation and rollback. */
object NativeBootstrap {
  const val ASSET = "bootstrap-aarch64.zip"
  const val ABI = "arm64-v8a"
  private const val SECOND_STAGE = "etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh"
  private const val MAX_ENTRIES = 250_000
  private const val MAX_ENTRY_BYTES = 512L * 1024 * 1024
  private const val MAX_TOTAL_BYTES = 8L * 1024 * 1024 * 1024

  fun prefix(filesDir: File) = File(filesDir, "usr")
  fun isInstalled(filesDir: File): Boolean {
    val root = prefix(filesDir)
    return File(root, ".sa4c-native").isFile && File(root, "bin/bash").canExecute() &&
      File(root, "bin/sh").exists() && File(root, "etc").isDirectory
  }

  private fun isExecutable(name: String) =
    name.startsWith("bin/") || name.startsWith("libexec") ||
      name.startsWith("lib/apt/") || name == SECOND_STAGE

  private fun safeRelative(name: String): String {
    val clean = name.removePrefix("./")
    if (clean.isBlank() || clean.startsWith("/") || clean.contains('\u0000') ||
      clean.split('/').any { it == ".." || it == "." }) throw IOException("Unsafe bootstrap path")
    return clean
  }

  /**
   * A symlink target is safe when it is relative, or absolute but inside one of the app's own prefix paths
   * (the Termux-style bootstrap links keyring files to /data/data/<package>/files/usr/...).
   */
  private fun isSafeTarget(target: String, allowedAbsolute: List<String>): Boolean {
    if (target.isBlank() || target.any { it.code == 0 }) return false
    if (!target.startsWith("/")) return true
    return allowedAbsolute.any { target.startsWith("$it/") } && target.split('/').none { it == ".." || it == "." }
  }

  /**
   * SYMLINKS.txt uses the Termux record format "target←link-path" (target first).
   * [allowedAbsolutePrefixes] lists the final prefix path(s) that absolute link targets may point into.
   */
  fun unpack(input: InputStream, dest: File, fs: FsOps, allowedAbsolutePrefixes: List<String> = emptyList()) {
    if (dest.exists() && dest.list()?.isNotEmpty() == true) throw IOException("Bootstrap staging directory is not empty")
    val root = dest.canonicalFile.apply { mkdirs() }
    val links = mutableListOf<Pair<String, String>>()
    val seen = HashSet<String>()
    var entries = 0
    var total = 0L
    ZipInputStream(input).use { zip ->
      while (true) {
        val entry = zip.nextEntry ?: break
        if (++entries > MAX_ENTRIES) throw IOException("Bootstrap contains too many entries")
        if (entry.name == "SYMLINKS.txt") {
          val dataOut = ByteArrayOutputStream()
          val metaBuffer = ByteArray(8192)
          while (true) { val count = zip.read(metaBuffer); if (count < 0) break; if (dataOut.size() + count > 16 * 1024 * 1024) throw IOException("Bootstrap symlink table is too large"); dataOut.write(metaBuffer, 0, count) }
          val data = dataOut.toByteArray()
          
          data.toString(Charsets.UTF_8).lineSequence().filter { it.isNotBlank() }.forEach { line ->
            val parts = line.split("\u2190")
            if (parts.size != 2) throw IOException("Invalid bootstrap symlink record")
            val target = parts[0]
            val linkName = safeRelative(parts[1])
            if (!isSafeTarget(target, allowedAbsolutePrefixes)) {
              throw IOException("Unsafe bootstrap symlink target")
            }
            if (links.any { it.first == linkName } || seen.contains(linkName)) {
              throw IOException("Duplicate bootstrap symlink: $linkName")
            }
            links += linkName to target
          }
          continue
        }
        val rel = safeRelative(entry.name)
        if (!seen.add(rel)) throw IOException("Duplicate bootstrap entry: $rel")
        val out = File(root, rel).canonicalFile
        if (out != root && !out.path.startsWith(root.path + File.separator)) throw IOException("Bootstrap path escapes staging")
        if (entry.isDirectory) {
          if (!out.mkdirs() && !out.isDirectory) throw IOException("Could not create bootstrap directory")
          continue
        }
        out.parentFile?.let { if (!it.exists() && !it.mkdirs()) throw IOException("Could not create bootstrap parent") }
        var written = 0L
        out.outputStream().buffered().use { sink ->
          val buffer = ByteArray(64 * 1024)
          while (true) {
            val n = zip.read(buffer)
            if (n < 0) break
            written += n
            total += n
            if (written > MAX_ENTRY_BYTES || total > MAX_TOTAL_BYTES) throw IOException("Bootstrap size limit exceeded")
            sink.write(buffer, 0, n)
          }
        }
        fs.chmod(out, if (isExecutable(rel)) 0x1C0 else 0x180)
      }
    }
    if (links.isEmpty() || !seen.contains(SECOND_STAGE)) throw IOException("Bootstrap archive is incomplete")
    for ((name, target) in links) {
      if (!isSafeTarget(target, allowedAbsolutePrefixes)) throw IOException("Unsafe bootstrap symlink target")
      val parent = File(root, name).parentFile ?: throw IOException("Invalid symlink parent")
      if (!target.startsWith("/")) {
        val resolved = File(parent, target).canonicalFile
        if (resolved != root && !resolved.path.startsWith(root.path + File.separator)) throw IOException("Bootstrap symlink escapes its prefix")
      }
      val link = File(root, name)
      if (link.exists() || fs.readlink(link) != null) throw IOException("Symlink collides with an existing entry")
      if (!parent.exists() && !parent.mkdirs()) throw IOException("Could not create symlink parent")
      fs.symlink(target, link)
    }
  }

  /** Never destroys the last known-good runtime if extraction or setup fails. */
  fun install(filesDir: File, input: InputStream, env: Array<String>) {
    val base = filesDir.canonicalFile
    if (!base.isDirectory && !base.mkdirs()) throw IOException("SA4C private storage is unavailable")
    val staging = File(base, "usr-staging")
    val prefix = prefix(base)
    val backup = File(base, "usr-previous")
    if (backup.exists()) throw IOException("A bootstrap recovery directory exists; recover it before reinstalling")
    staging.deleteRecursively()
    try {
      val absolutePrefixes = listOf(prefix.path, prefix.path.replaceFirst("/data/user/0/", "/data/data/")).distinct()
      unpack(input, staging, AndroidFs, absolutePrefixes)
      File(staging, "tmp").mkdirs()
      if (prefix.exists() && !prefix.renameTo(backup)) throw IOException("Could not preserve the existing SA4C runtime")
      if (!staging.renameTo(prefix)) {
        if (backup.exists()) backup.renameTo(prefix)
        throw IOException("Could not activate staged SA4C runtime")
      }
      val log = File(base, "bootstrap.log")
      val processEnv = env.associate { it.substringBefore('=') to it.substringAfter('=', "") }.toMutableMap()
      processEnv["PREFIX"] = prefix.path
      processEnv["HOME"] = File(base, "home").apply { mkdirs() }.path
      processEnv["TMPDIR"] = File(prefix, "tmp").path
      val pb = ProcessBuilder(File(prefix, SECOND_STAGE).path)
      pb.environment().clear()
      pb.environment().putAll(processEnv)
      pb.directory(prefix)
      pb.redirectErrorStream(true).redirectOutput(log)
      val code = pb.start().waitFor()
      if (code != 0 || !File(prefix, "bin/bash").canExecute()) {
        throw IOException("SA4C runtime setup failed ($code). Diagnostic details are saved in bootstrap.log.")
      }
      File(prefix, ".sa4c-native").writeText("SA4C-NATIVE-1\n")
      backup.deleteRecursively()
    } catch (e: Exception) {
      staging.deleteRecursively()
      if (prefix.exists() && !File(prefix, ".sa4c-native").exists()) prefix.deleteRecursively()
      if (backup.exists() && !prefix.exists() && !backup.renameTo(prefix)) {
        throw IOException("Setup failed and previous runtime could not be restored: ${e.message}", e)
      }
      throw e
    }
  }
}