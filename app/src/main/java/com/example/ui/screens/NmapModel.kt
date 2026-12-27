package com.example.ui.screens

import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

// Plain Kotlin + DOM only: Zenmap-like results (parse, merge, compare, search, topology).

internal data class NmapPort(val id: String, val state: String, val reason: String, val service: String, val name: String, val scripts: List<String>)

internal data class NmapHost(
  val address: String,
  val name: String,
  val status: String,
  val ports: List<NmapPort>,
  val details: List<Pair<String, String>>,
  val os: String,
  val trace: List<String>,
)

internal data class NmapScan(val command: String, val started: String, val hosts: List<NmapHost>)

private fun Element.all(tag: String): List<Element> {
  val list = getElementsByTagName(tag)
  return (0 until list.length).map { list.item(it) as Element }
}

private fun Element.a(key: String): String = getAttribute(key)

private fun scriptsOf(e: Element?) = e?.all("script").orEmpty().map { it.a("id") + ": " + it.a("output").trim() }

/** Reads an nmap XML report; a report cut off by Stop keeps its finished hosts. */
internal fun parseNmap(xml: String): NmapScan {
  var text = xml
  if ("</nmaprun>" !in text) {
    val end = text.lastIndexOf("</host>")
    require(end >= 0) { "No finished host in the report" }
    text = text.substring(0, end + 7) + "</nmaprun>"
  }
  val root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
    .parse(text.byteInputStream()).documentElement
  val hosts = root.all("host").map { h ->
    val addresses = h.all("address")
    val names = h.all("hostname").map { it.a("name") }.distinct()
    val status = h.all("status").firstOrNull()?.a("state").orEmpty()
    val ports = h.all("port").map { p ->
      val s = p.all("service").firstOrNull()
      NmapPort(
        p.a("portid") + "/" + p.a("protocol"),
        p.all("state").firstOrNull()?.a("state").orEmpty(),
        p.all("state").firstOrNull()?.a("reason").orEmpty(),
        s?.let { listOf("name", "product", "version", "extrainfo").map { k -> it.a(k) }.filter { v -> v.isNotEmpty() }.joinToString(" ") }.orEmpty(),
        s?.a("name").orEmpty(),
        scriptsOf(p),
      )
    }
    val matches = h.all("osmatch")
    val details = mutableListOf("State" to status)
    addresses.forEach { details.add(it.a("addrtype").uppercase() to (it.a("addr") + " " + it.a("vendor")).trim()) }
    if (names.isNotEmpty()) details.add("Hostnames" to names.joinToString())
    listOf("open", "filtered", "closed").forEach { state ->
      val hidden = h.all("extraports").filter { it.a("state") == state }.sumOf { it.a("count").toIntOrNull() ?: 0 }
      details.add("$state ports" to (ports.count { it.state == state } + hidden).toString())
    }
    h.all("uptime").firstOrNull()?.let { details.add("Uptime (s)" to it.a("seconds")); details.add("Last boot" to it.a("lastboot")) }
    h.all("distance").firstOrNull()?.let { details.add("Distance (hops)" to it.a("value")) }
    matches.take(5).forEach { details.add("OS match" to "${it.a("name")} (${it.a("accuracy")}%)") }
    h.all("osclass").take(5).forEach {
      details.add("OS class" to listOf("type", "vendor", "osfamily", "osgen").map { k -> it.a(k) }.filter { v -> v.isNotEmpty() }.joinToString(" / "))
    }
    h.all("portused").forEach { details.add("Port used" to "${it.a("portid")}/${it.a("proto")} ${it.a("state")}") }
    listOf("tcpsequence" to "TCP sequence", "ipidsequence" to "IP ID sequence", "tcptssequence" to "TCP TS sequence").forEach { (tag, label) ->
      h.all(tag).firstOrNull()?.let { details.add(label to listOf(it.a("difficulty"), it.a("class"), it.a("values")).filter { v -> v.isNotEmpty() }.joinToString(" ")) }
    }
    scriptsOf(h.all("hostscript").firstOrNull()).forEach { details.add("Host script" to it) }
    h.all("hop").forEach { details.add("Hop ${it.a("ttl")}" to listOf(it.a("ipaddr"), it.a("host"), it.a("rtt") + " ms").filter { v -> v.isNotEmpty() }.joinToString("  ")) }
    NmapHost(
      (addresses.firstOrNull { it.a("addrtype") != "mac" })?.a("addr").orEmpty(),
      names.firstOrNull().orEmpty(), status, ports, details,
      matches.firstOrNull()?.a("name").orEmpty(),
      h.all("hop").map { it.a("ipaddr") },
    )
  }
  return NmapScan(root.a("args"), root.a("startstr"), hosts.filter { it.status == "up" })
}

/** Combines scans like Zenmap's inventory; pass the oldest first so newer values win. */
internal fun mergeScans(scans: List<NmapScan>): NmapScan {
  val hosts = scans.flatMap { it.hosts }.groupBy { it.address }.map { (_, same) ->
    val ports = same.flatMap { it.ports }.associateBy { it.id }.values.sortedBy { it.id.substringBefore('/').toIntOrNull() ?: 0 }
    same.last().copy(
      ports = ports,
      os = same.lastOrNull { it.os.isNotEmpty() }?.os.orEmpty(),
      name = same.lastOrNull { it.name.isNotEmpty() }?.name.orEmpty(),
      trace = same.lastOrNull { it.trace.isNotEmpty() }?.trace.orEmpty(),
    )
  }
  return NmapScan("${scans.size} scans combined", "", hosts)
}

/** ndiff-like differences from [a] to [b]. */
internal fun diffScans(a: NmapScan, b: NmapScan): List<String> {
  val old = a.hosts.associateBy { it.address }
  val new = b.hosts.associateBy { it.address }
  val out = mutableListOf<String>()
  (old.keys + new.keys).sorted().forEach { address ->
    val x = old[address]
    val y = new[address]
    if (x == null) out.add("+ $address (new host)")
    if (y == null) out.add("- $address (host gone)")
    val before = x?.ports.orEmpty().associateBy { it.id }
    val after = y?.ports.orEmpty().associateBy { it.id }
    (before.keys + after.keys).forEach { id ->
      val p = before[id]?.let { "${it.state} ${it.service}".trim() }
      val q = after[id]?.let { "${it.state} ${it.service}".trim() }
      if (p != q) out.add((if (p == null) "+ " else if (q == null) "- " else "~ ") + "$address $id: ${p ?: "—"} → ${q ?: "—"}")
    }
    if (x != null && y != null && x.os != y.os) out.add("~ $address OS: ${x.os.ifEmpty { "—" }} → ${y.os.ifEmpty { "—" }}")
  }
  return out
}

/** Zenmap-like search: every word must match; open:22, service:http, os:linux. */
internal fun matchesHost(h: NmapHost, query: String): Boolean =
  query.trim().lowercase().split(' ').filter { it.isNotEmpty() }.all { term ->
    val value = term.substringAfter(':')
    when {
      term.startsWith("open:") -> h.ports.any { it.state == "open" && it.id.substringBefore('/') == value }
      term.startsWith("service:") -> h.ports.any { value in it.service.lowercase() }
      term.startsWith("os:") -> value in h.os.lowercase()
      else -> (listOf(h.address, h.name, h.os) + h.ports.map { "${it.id} ${it.state} ${it.service}" }).any { term in it.lowercase() }
    }
  }

internal class NmapNode(val label: String, val parent: Int, val depth: Int, val open: Int) {
  var angle = 0.0
}

/** Traceroute tree around this phone, with an angle for every node. */
internal fun topology(hosts: List<NmapHost>): List<NmapNode> {
  val nodes = mutableListOf(NmapNode("localhost", -1, 0, 0))
  val index = mutableMapOf<Pair<Int, String>, Int>()
  val openPorts = hosts.associate { h -> h.address to h.ports.count { it.state == "open" } }
  hosts.forEach { h ->
    var parent = 0
    (h.trace.filter { it != h.address } + h.address).forEach { ip ->
      parent = index.getOrPut(parent to ip) {
        nodes.add(NmapNode(ip, parent, nodes[parent].depth + 1, openPorts[ip] ?: 0))
        nodes.lastIndex
      }
    }
  }
  spread(nodes)
  return nodes
}

private fun spread(nodes: List<NmapNode>) {
  val children = nodes.indices.drop(1).groupBy { nodes[it].parent }
  val leaves = nodes.indices.count { it !in children }
  var next = 0
  fun place(i: Int): Double {
    val below = children[i]
    nodes[i].angle = if (below == null) next++ * 2 * Math.PI / leaves else below.map { place(it) }.average()
    return nodes[i].angle
  }
  place(0)
}

internal class NmapScript(val name: String, val categories: List<String>)

/** Reads nmap's scripts/script.db. */
internal fun parseScriptDb(text: String): List<NmapScript> =
  Regex("filename = \"([^\"]+)\\.nse\", categories = \\{([^}]*)\\}").findAll(text).map { m ->
    NmapScript(m.groupValues[1], Regex("\"([^\"]+)\"").findAll(m.groupValues[2]).map { it.groupValues[1] }.toList())
  }.toList()

/** The description block of an .nse file. */
internal fun scriptHelp(text: String): String =
  Regex("description\\s*=\\s*\\[(=*)\\[(.*?)]\\1]", RegexOption.DOT_MATCHES_ALL).find(text)?.groupValues?.get(2)?.trim().orEmpty()

/** The same map with another node in the middle. */
internal fun recenter(nodes: List<NmapNode>, label: String): List<NmapNode> {
  val start = nodes.indexOfFirst { it.label == label }
  if (start <= 0) return nodes
  val links = nodes.indices.drop(1).flatMap { listOf(it to nodes[it].parent, nodes[it].parent to it) }.groupBy({ it.first }, { it.second })
  val order = mutableListOf(start)
  val out = mutableListOf(NmapNode(nodes[start].label, -1, 0, nodes[start].open))
  var i = 0
  while (i < order.size) {
    links[order[i]].orEmpty().filter { it !in order }.forEach {
      order.add(it)
      out.add(NmapNode(nodes[it].label, i, out[i].depth + 1, nodes[it].open))
    }
    i++
  }
  spread(out)
  return out
}

/** Magnifies the area around the focus point. */
internal fun fisheye(x: Float, y: Float, fx: Float, fy: Float, radius: Float): Pair<Float, Float> {
  val d = kotlin.math.hypot(x - fx, y - fy)
  if (d == 0f || d >= radius) return x to y
  val t = d / radius
  val scale = 3f * t / (2f * t + 1f) * radius / d
  return (fx + (x - fx) * scale) to (fy + (y - fy) * scale)
}

internal fun osIcon(os: String): String {
  val o = os.lowercase()
  return when {
    "windows" in o -> "🪟"
    "android" in o -> "🤖"
    "linux" in o -> "🐧"
    "apple" in o || "mac os" in o || "ios " in o -> "🍎"
    "bsd" in o -> "😈"
    "cisco" in o || "router" in o || "openwrt" in o -> "📡"
    else -> "💻"
  }
}

/** Why nmap would refuse these arguments, as Bangla to English; null when they are fine. */
internal fun nmapProblem(args: List<String>, hasTarget: Boolean): Pair<String, String>? {
  val tcp = listOf("-sA", "-b", "-sT", "-sF", "-sI", "-sM", "-sN", "-sS", "-sW", "-sX")
  val scans = args.filter { it in tcp || it in listOf("-sU", "-sY", "-sZ", "-sO") }
  val ports = args.any { it == "-F" || it.startsWith("-p") }
  val noPortScan = args.firstOrNull { it == "-sL" || it == "-sn" }
  val noTargetNeeded = listOf("-iL", "-iR", "--iflist", "-V", "-h", "--script-help", "--script-updatedb", "--resume")
  return when {
    noPortScan != null && (scans.isNotEmpty() || ports) -> {
      val clash = (scans + args.filter { it == "-F" || it.startsWith("-p") }).joinToString()
      "$noPortScan পোর্ট স্ক্যান করে না, তাই $clash এর সাথে চলবে না। $noPortScan অথবা $clash বাদ দিন।" to
        "$noPortScan does no port scan, so it cannot be used with $clash. Remove one side."
    }
    "-F" in args && args.any { it.startsWith("-p") } ->
      "-F আর -p একসাথে চলবে না। একটা বাদ দিন।" to "-F and -p cannot be used together."
    args.count { it in tcp } > 1 ->
      "TCP স্ক্যান একটাই বাছুন: ${args.filter { it in tcp }.joinToString()}" to "Pick only one TCP scan type."
    !hasTarget && args.none { a -> noTargetNeeded.any { a == it } } ->
      "উপরে টার্গেট লিখুন (IP বা ডোমেইন)।" to "Enter a target (IP or domain) above."
    else -> null
  }
}
