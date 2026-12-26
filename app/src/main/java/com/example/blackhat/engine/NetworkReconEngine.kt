package com.example.blackhat.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.blackhat.model.EntrySeverity
import com.example.blackhat.model.OsintReport
import com.example.blackhat.model.OsintToolId
import com.example.blackhat.model.ReportEntry
import com.example.blackhat.model.ReportSection
import com.example.blackhat.model.StatusBadge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder

class NetworkReconEngine(
    private val context: Context,
    private val client: OkHttpClient,
) {
    private val commonPorts = listOf(
        21 to "FTP",
        22 to "SSH",
        25 to "SMTP",
        53 to "DNS",
        80 to "HTTP",
        110 to "POP3",
        143 to "IMAP",
        443 to "HTTPS",
        465 to "SMTPS",
        587 to "SMTP-Sub",
        993 to "IMAPS",
        3306 to "MySQL",
        3389 to "RDP",
        5432 to "PostgreSQL",
        8080 to "HTTP-Alt",
        8443 to "HTTPS-Alt",
    )

    suspend fun lookupIpGeoAsn(rawTarget: String): OsintReport = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val host = TargetUtils.extractHost(rawTarget)
        require(host.isNotEmpty()) { "Please enter an IP address or domain name." }

        val resolvedIp = if (TargetUtils.isLikelyIp(host)) {
            host
        } else {
            InetAddress.getByName(host).hostAddress ?: host
        }

        val url = "https://ipwho.is/${URLEncoder.encode(resolvedIp, "UTF-8")}"
        val json = fetchJson(url)
        if (!json.optBoolean("success", false)) {
            throw IllegalStateException(json.optString("message", "IP lookup failed for $resolvedIp"))
        }

        val conn = json.optJSONObject("connection")
        val tz = json.optJSONObject("timezone")

        val locationEntries = listOf(
            ReportEntry("Target Input", host),
            ReportEntry("Resolved IP", json.optString("ip", resolvedIp), EntrySeverity.GOOD),
            ReportEntry("IP Version", json.optString("type", "IPv4")),
            ReportEntry("Country", "${json.optString("country")} (${json.optString("country_code")})"),
            ReportEntry("Region / City", "${json.optString("region")}, ${json.optString("city")}"),
            ReportEntry("Coordinates", "${json.optDouble("latitude")}, ${json.optDouble("longitude")}"),
            ReportEntry("Timezone", "${tz?.optString("id").orEmpty()} (${tz?.optString("utc").orEmpty()})"),
        )

        val asnEntries = listOf(
            ReportEntry("ASN", "AS${conn?.optInt("asn") ?: 0}", EntrySeverity.GOOD),
            ReportEntry("Organization", conn?.optString("org").orEmpty().ifEmpty { "Unknown" }),
            ReportEntry("ISP", conn?.optString("isp").orEmpty().ifEmpty { "Unknown" }),
            ReportEntry("Network Domain", conn?.optString("domain").orEmpty().ifEmpty { "N/A" }),
        )

        val sections = listOf(
            ReportSection("Geolocation Profile", locationEntries),
            ReportSection("Autonomous System & ISP", asnEntries),
        )

        val duration = System.currentTimeMillis() - start
        val raw = buildReportText("IP GEOLOCATION & ASN", resolvedIp, duration, sections)
        OsintReport(
            toolId = OsintToolId.IP_GEO_ASN,
            toolTitle = "IP Geolocation & ASN",
            target = host,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "$resolvedIp • ${json.optString("city")}, ${json.optString("country")} • AS${conn?.optInt("asn") ?: 0}",
            badges = listOf(
                StatusBadge(json.optString("country_code", "IP"), EntrySeverity.GOOD),
                StatusBadge("AS${conn?.optInt("asn") ?: 0}", EntrySeverity.INFO),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    suspend fun lookupMyPublicIp(): OsintReport = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val json = fetchJson("https://ipwho.is/")
        if (!json.optBoolean("success", false)) {
            throw IllegalStateException(json.optString("message", "Unable to detect public IP"))
        }

        val conn = json.optJSONObject("connection")
        val linkTransport = detectActiveTransport()

        val publicEntries = listOf(
            ReportEntry("Public IP", json.optString("ip"), EntrySeverity.GOOD),
            ReportEntry("Country", "${json.optString("country")} (${json.optString("country_code")})"),
            ReportEntry("City / Region", "${json.optString("city")}, ${json.optString("region")}"),
            ReportEntry("ISP", conn?.optString("isp").orEmpty().ifEmpty { "Unknown" }),
            ReportEntry("ASN", "AS${conn?.optInt("asn") ?: 0} • ${conn?.optString("org").orEmpty()}"),
            ReportEntry("Active Link", linkTransport, EntrySeverity.INFO),
        )

        val sections = listOf(ReportSection("Public Network Interface", publicEntries))
        val duration = System.currentTimeMillis() - start
        val ip = json.optString("ip")
        val raw = buildReportText("MY PUBLIC NETWORK INTEL", ip, duration, sections)
        OsintReport(
            toolId = OsintToolId.MY_IP,
            toolTitle = "My Public Network Intel",
            target = ip,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "Public IP $ip via $linkTransport (${conn?.optString("isp").orEmpty()}).",
            badges = listOf(
                StatusBadge(ip, EntrySeverity.GOOD),
                StatusBadge(linkTransport, EntrySeverity.INFO),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    private val deepPorts = commonPorts + listOf(
        23 to "Telnet",
        69 to "TFTP",
        135 to "MS-RPC",
        139 to "NetBIOS",
        445 to "SMB",
        1433 to "MSSQL",
        1521 to "Oracle",
        2049 to "NFS",
        2375 to "Docker",
        5900 to "VNC",
        6379 to "Redis",
        27017 to "MongoDB",
    )

    suspend fun probeServicePorts(
        rawTarget: String,
        timeoutMs: Int = 1500,
        customPorts: List<Int>? = null,
        mode: com.example.blackhat.model.ScanMode = com.example.blackhat.model.ScanMode.ACTIVE,
    ): OsintReport = coroutineScope {
        val start = System.currentTimeMillis()
        val host = TargetUtils.extractHost(rawTarget)
        require(host.isNotEmpty()) { "Please enter a valid host or IP address." }

        val resolvedIp = withContext(Dispatchers.IO) {
            InetAddress.getByName(host).hostAddress ?: host
        }

        val portsToProbe = when {
            !customPorts.isNullOrEmpty() -> customPorts.distinct().take(32).map { port ->
                port to (deepPorts.firstOrNull { it.first == port }?.second ?: "TCP-$port")
            }
            mode == com.example.blackhat.model.ScanMode.PASSIVE -> listOf(80 to "HTTP", 443 to "HTTPS")
            mode == com.example.blackhat.model.ScanMode.DEEP -> deepPorts
            else -> commonPorts
        }

        val probeResults = portsToProbe.map { (port, service) ->
            async(Dispatchers.IO) {
                val t0 = System.currentTimeMillis()
                try {
                    Socket().use { socket ->
                        socket.connect(InetSocketAddress(resolvedIp, port), timeoutMs)
                        val rtt = System.currentTimeMillis() - t0
                        val banner = if (port in listOf(21, 22, 25, 110, 143)) {
                            runCatching {
                                socket.soTimeout = 700
                                BufferedReader(InputStreamReader(socket.getInputStream()))
                                    .readLine()
                                    ?.take(80)
                                    .orEmpty()
                            }.getOrDefault("")
                        } else ""
                        Triple(port, service, Pair(true, if (banner.isNotEmpty()) "${rtt}ms • $banner" else "${rtt}ms"))
                    }
                } catch (_: Exception) {
                    Triple(port, service, Pair(false, "Closed / Filtered"))
                }
            }
        }.awaitAll()

        val openList = probeResults.filter { it.third.first }
        val closedList = probeResults.filter { !it.third.first }

        val sections = buildList {
            add(
                ReportSection(
                    title = "Target Resolution",
                    entries = listOf(
                        ReportEntry("Host", host),
                        ReportEntry("Resolved IP", resolvedIp, EntrySeverity.INFO),
                        ReportEntry("Open Ports", "${openList.size} / ${probeResults.size}", if (openList.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.WARN),
                    ),
                )
            )
            if (openList.isNotEmpty()) {
                add(
                    ReportSection(
                        title = "Reachable Services (${openList.size})",
                        entries = openList.map { (port, svc, info) ->
                            ReportEntry("$port/$svc", "OPEN (${info.second})", EntrySeverity.GOOD)
                        },
                    )
                )
            }
            if (closedList.isNotEmpty()) {
                add(
                    ReportSection(
                        title = "Unreachable / Filtered (${closedList.size})",
                        entries = closedList.map { (port, svc, info) ->
                            ReportEntry("$port/$svc", info.second, EntrySeverity.INFO)
                        },
                    )
                )
            }
        }

        val duration = System.currentTimeMillis() - start
        val raw = buildReportText("SERVICE PORT PROBE", host, duration, sections)
        OsintReport(
            toolId = OsintToolId.PORT_PROBE,
            toolTitle = "Service Port Reachability",
            target = host,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "${openList.size} open service ports detected on $resolvedIp.",
            badges = listOf(
                StatusBadge("${openList.size} Open", if (openList.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.WARN),
                StatusBadge("${probeResults.size} Probed", EntrySeverity.INFO),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    suspend fun checkHostLatency(rawTarget: String): OsintReport = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val host = TargetUtils.extractHost(rawTarget)
        require(host.isNotEmpty()) { "Please enter a valid host or IP address." }

        val addresses = InetAddress.getAllByName(host)
        val primary = addresses.first()
        val canonical = primary.canonicalHostName
        val ipList = addresses.mapNotNull { it.hostAddress }.distinct()

        val probePort = listOf(443, 80, 22, 53).firstOrNull { port ->
            runCatching {
                Socket().use { it.connect(InetSocketAddress(primary, port), 1800) }
                true
            }.getOrDefault(false)
        }

        val rtts = mutableListOf<Long>()
        if (probePort != null) {
            repeat(4) {
                val t0 = System.currentTimeMillis()
                runCatching {
                    Socket().use { it.connect(InetSocketAddress(primary, probePort), 2000) }
                    rtts += (System.currentTimeMillis() - t0)
                }
            }
        }

        val dnsEntries = listOf(
            ReportEntry("Queried Host", host),
            ReportEntry("Canonical / PTR", canonical, EntrySeverity.GOOD),
            ReportEntry("Resolved IPs", ipList.joinToString(", ")),
        )

        val latencyEntries = if (rtts.isNotEmpty()) {
            listOf(
                ReportEntry("Probe Method", "TCP Port $probePort (${rtts.size}/4 replies)", EntrySeverity.GOOD),
                ReportEntry("Minimum RTT", "${rtts.min()} ms"),
                ReportEntry("Average RTT", "${rtts.average().toInt()} ms", EntrySeverity.GOOD),
                ReportEntry("Maximum RTT", "${rtts.max()} ms"),
            )
        } else {
            val icmpOk = runCatching { primary.isReachable(2000) }.getOrDefault(false)
            listOf(
                ReportEntry(
                    key = "Reachability",
                    value = if (icmpOk) "Host responded to ICMP echo" else "No TCP (443/80/22/53) or ICMP response",
                    severity = if (icmpOk) EntrySeverity.GOOD else EntrySeverity.WARN,
                )
            )
        }

        val sections = listOf(
            ReportSection("Host & Reverse DNS", dnsEntries),
            ReportSection("Latency Telemetry", latencyEntries),
        )

        val duration = System.currentTimeMillis() - start
        val avgText = if (rtts.isNotEmpty()) "${rtts.average().toInt()}ms avg" else "Resolved"
        val raw = buildReportText("HOST LATENCY & PTR", host, duration, sections)
        OsintReport(
            toolId = OsintToolId.HOST_PING,
            toolTitle = "Host Latency & Reverse DNS",
            target = host,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "$host -> ${ipList.firstOrNull() ?: host} ($avgText).",
            badges = listOf(
                StatusBadge(avgText, if (rtts.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.WARN),
                StatusBadge("${ipList.size} IP(s)", EntrySeverity.INFO),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    private fun fetchJson(url: String): JSONObject {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "MultiOSINT/1.0")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IllegalStateException("Empty response")
            return JSONObject(body)
        }
    }

    private fun detectActiveTransport(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return "Unknown"
        val active = cm.activeNetwork ?: return "Offline"
        val caps = cm.getNetworkCapabilities(active) ?: return "Connected"
        return buildList {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) add("Wi-Fi")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) add("Cellular")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) add("Ethernet")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) add("VPN")
        }.joinToString(" + ").ifEmpty { "Network" }
    }
}
