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
