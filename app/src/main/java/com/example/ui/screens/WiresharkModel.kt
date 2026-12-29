package com.example.ui.screens

// Plain Kotlin only. Best-effort, same spirit as SqlmapModel/MetasploitModel: tshark's default
// one-line-per-packet summary is scraped rather than switched to a machine-readable mode, so the
// Output tab (the full raw text) is always the ground truth.

internal data class TsharkPacket(val no: String, val time: String, val src: String, val dst: String, val proto: String, val length: String, val info: String)

/** tshark's default summary line: "    1   0.000000  192.168.1.5 → 93.184.216.34 TCP 74 54321 → 443 [SYN] ...". */
internal fun parseTsharkPackets(log: String): List<TsharkPacket> {
  val row = Regex("""^\s*(\d+)\s+(\S+)\s+(\S+)\s+(?:→|->)\s+(\S+)\s+(\S+)\s+(\d+)\s+(.*)$""", RegexOption.MULTILINE)
  return row.findAll(log).map { m -> TsharkPacket(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4], m.groupValues[5], m.groupValues[6], m.groupValues[7].trim()) }.toList()
}

/** True once tshark has actually finished reading/printing (as opposed to erroring before any packet line appeared). */
internal fun tsharkLooksOk(log: String, packets: List<TsharkPacket>) = packets.isNotEmpty() || "tshark: " !in log
