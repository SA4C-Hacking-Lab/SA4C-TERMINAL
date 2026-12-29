package com.example.ui.screens

// Plain Kotlin only. msfconsole has no machine-readable output mode in a plain resource-script run,
// so — exactly like SqlmapModel — this scrapes the same plain tables msfconsole always prints, and
// leaves the full transcript in the Output tab rather than reconstructing it perfectly.

internal data class MsfSearchHit(val module: String, val disclosureDate: String, val rank: String, val check: String, val description: String)
internal data class MsfOption(val name: String, val current: String, val required: Boolean, val description: String)
internal data class MsfSession(val id: String, val kind: String, val info: String)
internal data class MsfTarget(val id: String, val name: String)
internal data class MsfInfo(val name: String, val platform: String, val privileged: String, val rank: String, val disclosureDate: String, val description: String)

/**
 * `show payloads` prints the exact same column shape as `search` ("#  Name  Disclosure Date  Rank  Check  Description"),
 * just for payloads compatible with the module currently in use — so the same row parser covers it.
 * This is what lets the Options screen reach every payload of every module without any module being named here.
 */
internal fun parseMsfPayloads(log: String): List<MsfSearchHit> = parseMsfSearch(log)

/** `show targets` prints "Id  Name" rows (0, 1, 2... — rarely more than a few dozen even for a big exploit). */
internal fun parseMsfTargets(log: String): List<MsfTarget> {
  val section = log.substringAfter("Available targets", "").substringBefore("\n\n")
  val rows = Regex("""^\s*(\d+)\s{2,}(\S.*)$""", RegexOption.MULTILINE)
  return rows.findAll(section).map { m -> MsfTarget(m.groupValues[1], m.groupValues[2].trim()) }
    .filter { it.name != "Name" && it.name.any { c -> c.isLetterOrDigit() } }
    .distinctBy { it.id }.toList()
}

/** `info` prints a loose key/value header plus a free-text description; parsed best-effort, same spirit as SqlmapModel. */
internal fun parseMsfInfo(log: String): MsfInfo {
  fun field(key: String) = Regex("""^\s*$key:\s*(.*)$""", RegexOption.MULTILINE).find(log)?.groupValues?.get(1)?.trim().orEmpty()
  val desc = Regex("""(?m)^Description:\s*\n((?:\s+\S.*\n?)+)""").find(log)?.groupValues?.get(1)
    ?.lines()?.joinToString(" ") { it.trim() }?.trim().orEmpty()
  return MsfInfo(field("Name"), field("Platform"), field("Privileged"), field("Rank"), field("Disclosure Date"), desc)
}

/** `search <term>` prints a table: "   #  Name  Disclosure Date  Rank  Check  Description". Columns are 2+ spaces apart. */
internal fun parseMsfSearch(log: String): List<MsfSearchHit> {
  val rows = Regex("""^\s*\d+\s{2,}(\S+)\s{2,}(\S+)\s{2,}(\S+)\s{2,}(Yes|No)\s{2,}(.+)$""", RegexOption.MULTILINE)
  return rows.findAll(log).map { m ->
    MsfSearchHit(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4], m.groupValues[5].trim())
  }.toList()
}

/** `show options` prints one or two tables ("Module options" / "Payload options"), each row "Name  Current Setting  Required  Description". */
internal fun parseMsfOptions(log: String): List<MsfOption> {
  val rows = Regex("""^\s{3}([A-Za-z_][\w.]*)\s{2,}(\S.*?)\s{2,}(yes|no)\s{2,}(.*)$""", RegexOption.MULTILINE)
  return rows.findAll(log)
    .filter { it.groupValues[1] !in setOf("Name") }
    .map { m -> MsfOption(m.groupValues[1], m.groupValues[2].trim().let { if (it == "no") "" else it }, m.groupValues[3] == "yes", m.groupValues[4].trim()) }
    .distinctBy { it.name }
    .toList()
}

private val reSession = Regex("""(Meterpreter|Command shell) session (\d+) opened \(([^)]*)\)""")

/** Sessions the run reports as opened; a later `exit -y` closes the console but not the session itself on the target. */
internal fun parseMsfSessions(log: String): List<MsfSession> =
  reSession.findAll(log).map { m -> MsfSession(m.groupValues[2], m.groupValues[1], m.groupValues[3]) }.distinctBy { it.id }.toList()

/** Lines msfconsole prints for a failed/refused exploit attempt, surfaced plainly rather than guessed at. */
internal fun parseMsfFailure(log: String): String? =
  Regex("""^\[-]\s*(Exploit failed.*|.*: The target is not exploitable\.?.*)$""", RegexOption.MULTILINE).find(log)?.groupValues?.get(1)?.trim()

/**
 * Builds the msfconsole resource script (one command per line) for a module run. Every action here
 * is a plain msfconsole command that works the same for any of its thousands of modules — nothing
 * module-specific is hardcoded, so this covers whichever module the person searched up.
 * [exitAtEnd] appends `exit -y`.
 */
internal fun buildMsfResource(module: String, moduleKind: String, sets: Map<String, String>, action: String, exitAtEnd: Boolean): String {
  val lines = mutableListOf("use $moduleKind/$module")
  sets.filterValues { it.isNotBlank() }.forEach { (k, v) -> lines += "set $k $v" }
  lines += when (action) {
    "check" -> listOf("check")
    "run" -> listOf(if (moduleKind == "exploit") "exploit -z" else "run")
    "info" -> listOf("info")
    "payloads" -> listOf("show payloads")
    "targets" -> listOf("show targets")
    else -> listOf("show options", "show advanced")
  }
  if (exitAtEnd) lines += "exit -y"
  return lines.joinToString("\n")
}
