package com.example.ui.screens

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One genuine found login, separated out from the noise of attempts in the raw Hydra log. */
internal data class HydraHit(
  val ts: Long,
  val tool: String,
  val protocol: String,
  val host: String,
  val port: Int,
  val login: String,
  val password: String,
)

private val ansiHydra = Regex("\u001B\\[[0-9;]*[A-Za-z]")
internal fun hydraClean(line: String) = line.replace(ansiHydra, "")

/** Matches Hydra's own "[port][service] host: X   login: Y   password: Z" success lines. */
private val hydraHitRegex = Regex(
  "^\\[(\\d+)]\\[(\\S+)]\\s+host:\\s+(\\S+)\\s+login:\\s+(\\S*)\\s+password:\\s+(.*)$"
)

internal fun parseHydraHit(line: String, tool: String, protocol: String): HydraHit? {
  val m = hydraHitRegex.find(line.trim()) ?: return null
  return HydraHit(
    ts = System.currentTimeMillis(),
    tool = tool,
    protocol = protocol,
    host = m.groupValues[3],
    port = m.groupValues[1].toIntOrNull() ?: 0,
    login = m.groupValues[4],
    password = m.groupValues[5].trim(),
  )
}

private val csvStamp = SimpleDateFormat("yyyy-MM-dd,HH:mm:ss", Locale.US)

internal fun hydraCsv(hits: List<HydraHit>): String {
  fun cell(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
  return "date,time,tool,protocol,host,port,login,password\n" + hits.joinToString("\n") { h ->
    val (date, time) = csvStamp.format(Date(h.ts)).split(",")
    listOf(cell(date), cell(time), cell(h.tool), cell(h.protocol), cell(h.host), h.port, cell(h.login), cell(h.password)).joinToString(",")
  }
}

/** One line per hit, for saving/reloading a run (id\ttitle header, then one hit per following line). */
internal fun hydraHitLine(h: HydraHit) = listOf(h.ts, h.tool, h.protocol, h.host, h.port, h.login, h.password).joinToString("\t")

internal fun hydraHitFromLine(line: String): HydraHit? {
  val p = line.split("\t")
  if (p.size < 7) return null
  return HydraHit(p[0].toLongOrNull() ?: 0, p[1], p[2], p[3], p[4].toIntOrNull() ?: 0, p[5], p.subList(6, p.size).joinToString("\t"))
}
