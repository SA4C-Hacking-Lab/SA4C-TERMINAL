package com.example.ui.screens

internal data class AmassAddr(val ip: String, val cidr: String, val asn: Long, val desc: String)
internal data class AmassHit(val name: String, val domain: String, val tag: String, val sources: List<String>, val addrs: List<AmassAddr>)

private fun jsonText(json: String, key: String): String =
  Regex("\"$key\":\"((?:\\\\.|[^\"\\\\])*)\"").find(json)?.groupValues?.get(1).orEmpty()
    .replace("\\u0026", "&").replace("\\/", "/").replace("\\\"", "\"").replace("\\\\", "\\")

private fun jsonNumber(json: String, key: String): Long =
  Regex("\"$key\":(-?\\d+)").find(json)?.groupValues?.get(1)?.toLongOrNull() ?: 0

private fun jsonArray(json: String, key: String): String {
  val start = json.indexOf("\"$key\":[")
  if (start < 0) return ""
  var depth = 0
  var i = start + key.length + 3
  val from = i
  while (i < json.length) {
    when (json[i]) {
      '[' -> depth++
      ']' -> { depth--; if (depth == 0) return json.substring(from, i) }
    }
    i++
  }
  return json.substring(from)
}

/** One line of `amass enum -json`: {"name":...,"domain":...,"addresses":[{"ip":...,"cidr":...,"asn":...,"desc":...}],"tag":...,"sources":[...]} */
internal fun parseAmassHit(line: String): AmassHit? {
  val trimmed = line.trim()
  if (!trimmed.startsWith("{") || "\"name\":" !in trimmed) return null
  val addrsBlock = jsonArray(trimmed, "addresses")
  val addrs = Regex("\\{[^{}]*\\}").findAll(addrsBlock).map { m ->
    AmassAddr(jsonText(m.value, "ip"), jsonText(m.value, "cidr"), jsonNumber(m.value, "asn"), jsonText(m.value, "desc"))
  }.toList()
  val sources = Regex("\"([^\"]*)\"").findAll(jsonArray(trimmed, "sources")).map { it.groupValues[1] }.toList()
  return AmassHit(jsonText(trimmed, "name"), jsonText(trimmed, "domain"), jsonText(trimmed, "tag"), sources, addrs)
}

internal fun amassCsv(hits: List<AmassHit>): String {
  fun cell(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
  return "name,domain,tag,sources,ips,asns\n" + hits.joinToString("\n") {
    listOf(
      cell(it.name), cell(it.domain), cell(it.tag), cell(it.sources.joinToString(";")),
      cell(it.addrs.joinToString(";") { a -> a.ip }), cell(it.addrs.joinToString(";") { a -> a.asn.toString() }),
    ).joinToString(",")
  }
}

/** Why amass would refuse these arguments, as Bangla to English; null when they look fine. */
internal fun amassProblem(args: List<String>): Pair<String, String>? {
  if ("-list" in args || "-version" in args || "-h" in args) return null
  if ("-d" !in args && "-df" !in args) return "অন্তত একটা ডোমেইন লিখুন।" to "Enter at least one domain."
  val d = args.getOrNull(args.indexOf("-d") + 1).orEmpty()
  if ("-d" in args && d.isBlank()) return "ডোমেইনের নাম খালি।" to "The domain name is empty."
  if ("-brute" !in args && "-passive" in args && "-active" in args) return "একসাথে passive ও active চলবে না।" to "Passive and active cannot run together."
  return null
}
