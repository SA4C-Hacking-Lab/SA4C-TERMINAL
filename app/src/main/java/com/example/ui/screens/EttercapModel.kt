package com.example.ui.screens

// Plain Kotlin only. Best-effort scraping, same spirit as the other tools here.

internal data class EttercapFinding(val proto: String, val hostPort: String, val detail: String)

/**
 * In read mode (`-r file`), ettercap's dissectors still flag cleartext credentials they recognize
 * in the capture, printed as e.g. "HTTP : 93.184.216.34:80 -> USER: alice  PASS: hunter2  INFO: ...".
 * Surfacing these as findings is the actual point of running it over a capture at all.
 */
internal fun parseEttercapFindings(log: String): List<EttercapFinding> {
  val row = Regex("""^([A-Z0-9]+)\s*:\s*(\S+)\s*->\s*(.+)$""", RegexOption.MULTILINE)
  return row.findAll(log).map { m -> EttercapFinding(m.groupValues[1], m.groupValues[2], m.groupValues[3].trim()) }.toList()
}
