package com.example.ui.screens

import android.content.Context
import java.io.File

// Plain Kotlin only. Like SqlmapModel, aircrack-ng has no machine-readable report for this, so this
// scrapes the same plain table it always prints when run against a capture file.

internal data class AircrackAp(val index: Int, val bssid: String, val essid: String, val encryption: String) {
  val hasHandshake get() = "handshake" in encryption.lowercase()
}

/** The "#  BSSID  ESSID  Encryption" table aircrack-ng prints for a capture file (3+ spaces between columns). */
internal fun parseAircrackList(log: String): List<AircrackAp> {
  val row = Regex("""^\s*(\d+)\s+([0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5})\s+(.+?)\s{2,}((?:WPA|WEP|Unknown|None).*)$""", RegexOption.MULTILINE)
  return row.findAll(log).map { m -> AircrackAp(m.groupValues[1].toInt(), m.groupValues[2], m.groupValues[3].trim(), m.groupValues[4].trim()) }
    .distinctBy { it.bssid }.toList()
}

/**
 * Checks a picked file's first bytes against the known pcap/pcapng magic numbers (a .cap file is
 * just pcap format under another extension). Returns a Bangla/English warning when the file is
 * clearly something else — e.g. a PCAPdroid CSV export, which lists connections as text and has no
 * captured frames for aircrack-ng to read — or null when the file looks like a real capture (or is
 * unreadable, in which case we let the tool itself report the problem rather than guess).
 */
internal fun captureFormatProblem(file: File): Pair<String, String>? {
  val head = runCatching {
    file.inputStream().use { input ->
      val buf = ByteArray(4)
      var read = 0
      while (read < 4) { val n = input.read(buf, read, 4 - read); if (n <= 0) break; read += n }
      if (read == 4) buf else null
    }
  }.getOrNull() ?: return null
  val magic = (0 until 4).fold(0L) { acc, i -> (acc shl 8) or (head[i].toLong() and 0xFF) }
  // Classic pcap (big/little-endian, micro/nanosecond) and pcapng's block-type magic.
  val pcapMagics = setOf(0xa1b2c3d4L, 0xd4c3b2a1L, 0xa1b23c4dL, 0x4d3cb2a1L, 0x0a0d0d0aL)
  if (magic in pcapMagics) return null
  return "এই ফাইলটা আসল .cap/.pcap handshake ক্যাপচার মনে হচ্ছে না — সম্ভবত এটা PCAPdroid-এর CSV/টেক্সট এক্সপোর্ট, যাতে প্যাকেট থাকে না। PCAPdroid থেকে পুরো .pcap ফাইল এক্সপোর্ট করে সেটা বাছুন।" to
    "This doesn't look like a real .cap/.pcap handshake capture — it may be a PCAPdroid CSV/text export, which has no actual packets. Export a full .pcap from PCAPdroid and pick that instead."
}

internal data class AircrackCrackResult(val found: Boolean, val key: String, val notInDictionary: Boolean)

internal fun parseAircrackCrack(log: String): AircrackCrackResult {
  val key = Regex("""KEY FOUND!\s*\[\s*(.+?)\s*]""").find(log)?.groupValues?.get(1)
  val notFound = "Passphrase not in dictionary" in log
  return AircrackCrackResult(found = key != null, key = key.orEmpty(), notInDictionary = notFound)
}

/**
 * Kali's rootfs sees the native app home at /sa4c-home and (once storage permission is granted)
 * phone storage at /sdcard — see sa4c-distro's bind mounts. Maps a picked [file] to the path it
 * has from inside the Kali proot, or null if it lives somewhere Kali cannot reach (e.g. a
 * different installed distro's own rootfs), in which case it must be copied into Home or Phone
 * storage first.
 */
internal fun kaliPathFor(context: Context, file: File): String? {
  val home = File(context.filesDir, "home").canonicalFile
  val sdcard = File("/storage/emulated/0").canonicalFile
  val canon = runCatching { file.canonicalFile }.getOrDefault(file)
  return when {
    canon.path.startsWith(home.path + "/") -> "/sa4c-home/" + canon.path.removePrefix(home.path + "/")
    canon.path == home.path -> "/sa4c-home"
    canon.path.startsWith(sdcard.path + "/") -> "/sdcard/" + canon.path.removePrefix(sdcard.path + "/")
    else -> null
  }
}
