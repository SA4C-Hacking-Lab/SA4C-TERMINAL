package com.example.blackhat.engine

import com.example.blackhat.model.DohProvider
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
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

class DomainDnsEngine(private val client: OkHttpClient) {

    data class DnsRecord(val type: String, val data: String, val ttl: Int)

    suspend fun queryDoh(domain: String, type: String, provider: DohProvider): List<DnsRecord> =
        withContext(Dispatchers.IO) {
            val encodedName = URLEncoder.encode(domain, "UTF-8")
            val url = "${provider.endpoint}?name=$encodedName&type=$type"
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/dns-json")
                .header("User-Agent", "MultiOSINT/1.0")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val body = resp.body?.string() ?: return@withContext emptyList()
                val json = JSONObject(body)
                val answers = json.optJSONArray("Answer") ?: return@withContext emptyList()
                buildList {
                    for (i in 0 until answers.length()) {
                        val item = answers.optJSONObject(i) ?: continue
                        val data = item.optString("data").trim()
                        val ttl = item.optInt("TTL", 0)
                        if (data.isNotEmpty()) {
                            add(DnsRecord(type = type, data = data, ttl = ttl))
                        }
                    }
                }
            }
        }

    suspend fun lookupDnsRecords(
        rawTarget: String,
        provider: DohProvider,
        specificType: String? = null,
        mode: com.example.blackhat.model.ScanMode = com.example.blackhat.model.ScanMode.ACTIVE,
    ): OsintReport = coroutineScope {
        val start = System.currentTimeMillis()
        val domain = TargetUtils.extractHost(rawTarget)
        require(domain.isNotEmpty()) { "Please enter a valid domain name." }

        val recordTypes = when {
            !specificType.isNullOrBlank() -> listOf(specificType.uppercase())
            mode == com.example.blackhat.model.ScanMode.DEEP -> listOf("A", "AAAA", "MX", "NS", "TXT", "CNAME", "SOA", "CAA", "SRV", "DNSKEY", "DS")
            else -> listOf("A", "AAAA", "MX", "NS", "TXT", "CNAME", "SOA", "CAA")
        }

        val results = recordTypes.map { type ->
            async {
                runCatching { queryDoh(domain, type, provider) }.getOrDefault(emptyList())
            }
        }.awaitAll()

        val sections = mutableListOf<ReportSection>()
        var totalRecords = 0

        recordTypes.zip(results).forEach { (type, records) ->
            if (records.isNotEmpty()) {
                totalRecords += records.size
                sections += ReportSection(
                    title = "$type Records (${records.size})",
                    entries = records.map { rec ->
                        ReportEntry(
                            key = "$type • TTL ${rec.ttl}s",
                            value = rec.data,
                            severity = if (type == "A" || type == "AAAA" || type == "CAA" || type == "DS") {
                                EntrySeverity.GOOD
                            } else {
                                EntrySeverity.INFO
                            },
                        )
                    },
                )
            }
        }

        if (sections.isEmpty()) {
            sections += ReportSection(
                title = "DNS Resolution",
                entries = listOf(
                    ReportEntry(
                        key = "Result",
                        value = "No public DNS records returned for $domain via ${provider.label}.",
                        severity = EntrySeverity.WARN,
                    )
                ),
            )
        }

        val duration = System.currentTimeMillis() - start
        val badges = listOf(
            StatusBadge("$totalRecords Records", if (totalRecords > 0) EntrySeverity.GOOD else EntrySeverity.WARN),
            StatusBadge(mode.labelEn, EntrySeverity.INFO),
            StatusBadge(provider.label.substringBefore(" "), EntrySeverity.INFO),
        )

        val raw = buildReportText("DNS RECORD INSPECTOR (${mode.labelEn.uppercase()})", domain, duration, sections)
        OsintReport(
            toolId = OsintToolId.DNS_LOOKUP,
            toolTitle = "DNS Record Inspector",
            target = domain,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "Resolved $totalRecords DNS records across ${sections.size} types (${mode.labelEn}).",
            badges = badges,
            sections = sections,
            rawText = raw,
        )
    }

    suspend fun lookupWhoisRdap(rawTarget: String): OsintReport = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val host = TargetUtils.extractHost(rawTarget)
        require(host.isNotEmpty()) { "Please enter a valid domain or IP address." }

        val isIp = TargetUtils.isLikelyIp(host)
        val endpoint = if (isIp) {
            "https://rdap.org/ip/${URLEncoder.encode(host, "UTF-8")}"
        } else {
            "https://rdap.org/domain/${URLEncoder.encode(host, "UTF-8")}"
        }

        val req = Request.Builder()
            .url(endpoint)
            .header("Accept", "application/rdap+json, application/json")
            .header("User-Agent", "BlackHatL-OSINT/1.0")
            .build()

        val bodyStr = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("RDAP server returned HTTP ${resp.code} for $host")
            }
            resp.body?.string() ?: throw IllegalStateException("Empty RDAP response")
        }

        val json = JSONObject(bodyStr)
        val overviewEntries = mutableListOf<ReportEntry>()
        val dateEntries = mutableListOf<ReportEntry>()
        val nsEntries = mutableListOf<ReportEntry>()
        val contactEntries = mutableListOf<ReportEntry>()

        json.optString("ldhName").takeIf { it.isNotEmpty() }?.let {
            overviewEntries += ReportEntry("Domain Name", it, EntrySeverity.GOOD)
        }
        json.optString("handle").takeIf { it.isNotEmpty() }?.let {
            overviewEntries += ReportEntry("Registry Handle", it)
        }
        json.optString("name").takeIf { it.isNotEmpty() }?.let {
            overviewEntries += ReportEntry("Network Name", it, EntrySeverity.GOOD)
        }
        json.optString("startAddress").takeIf { it.isNotEmpty() }?.let { startAddr ->
            val endAddr = json.optString("endAddress")
            overviewEntries += ReportEntry("IP Range", "$startAddr - $endAddr")
        }
        json.optString("country").takeIf { it.isNotEmpty() }?.let {
            overviewEntries += ReportEntry("Country", it)
        }

        val statuses = json.optJSONArray("status")
        if (statuses != null && statuses.length() > 0) {
            val statusList = (0 until statuses.length()).mapNotNull { statuses.optString(it).takeIf { s -> s.isNotEmpty() } }
            overviewEntries += ReportEntry("Status", statusList.joinToString(", "), EntrySeverity.INFO)
        }

        val events = json.optJSONArray("events")
        if (events != null) {
            for (i in 0 until events.length()) {
                val ev = events.optJSONObject(i) ?: continue
                val action = ev.optString("eventAction").replaceFirstChar { it.uppercase() }
                val date = ev.optString("eventDate").take(19).replace("T", " ")
                if (action.isNotEmpty() && date.isNotEmpty()) {
                    dateEntries += ReportEntry(action, "$date UTC")
                }
            }
        }

        val nameservers = json.optJSONArray("nameservers")
        if (nameservers != null) {
            for (i in 0 until nameservers.length()) {
                val ns = nameservers.optJSONObject(i)?.optString("ldhName").orEmpty()
                if (ns.isNotEmpty()) {
                    nsEntries += ReportEntry("NS ${i + 1}", ns, EntrySeverity.GOOD)
                }
            }
        }

        val entities = json.optJSONArray("entities")
        if (entities != null) {
            for (i in 0 until entities.length()) {
                val ent = entities.optJSONObject(i) ?: continue
                val rolesArr = ent.optJSONArray("roles")
                val roles = if (rolesArr != null) {
                    (0 until rolesArr.length()).mapNotNull { rolesArr.optString(it) }.joinToString(", ")
                } else "Entity"

                val vcard = ent.optJSONArray("vcardArray")?.optJSONArray(1)
                var fn = ""
                var email = ""
                if (vcard != null) {
                    for (j in 0 until vcard.length()) {
                        val prop = vcard.optJSONArray(j) ?: continue
                        when (prop.optString(0)) {
                            "fn" -> fn = prop.optString(3)
                            "email" -> email = prop.optString(3)
                        }
                    }
                }
                val label = listOfNotNull(
                    fn.takeIf { it.isNotEmpty() },
                    email.takeIf { it.isNotEmpty() },
                ).joinToString(" • ")
                if (label.isNotEmpty()) {
                    contactEntries += ReportEntry(roles.replaceFirstChar { it.uppercase() }, label)
                }
            }
        }

        val sections = buildList {
            if (overviewEntries.isNotEmpty()) add(ReportSection("Registration Summary", overviewEntries))
            if (dateEntries.isNotEmpty()) add(ReportSection("Lifecycle Events", dateEntries))
            if (nsEntries.isNotEmpty()) add(ReportSection("Nameservers", nsEntries))
            if (contactEntries.isNotEmpty()) add(ReportSection("Entities & Contacts", contactEntries))
        }

        val duration = System.currentTimeMillis() - start
        val raw = buildReportText("WHOIS / RDAP LOOKUP", host, duration, sections)
        OsintReport(
            toolId = OsintToolId.WHOIS_RDAP,
            toolTitle = "WHOIS / RDAP Lookup",
            target = host,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "RDAP lookup completed with ${sections.sumOf { it.entries.size }} registration attributes.",
            badges = listOf(
                StatusBadge(if (isIp) "IP RDAP" else "Domain RDAP", EntrySeverity.GOOD),
                StatusBadge("${duration}ms", EntrySeverity.INFO),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    suspend fun discoverSubdomains(
        rawTarget: String,
        mode: com.example.blackhat.model.ScanMode = com.example.blackhat.model.ScanMode.ACTIVE,
    ): OsintReport = coroutineScope {
        val start = System.currentTimeMillis()
        val domain = TargetUtils.extractHost(rawTarget).removePrefix("www.")
        require(domain.contains(".")) { "Please enter a valid domain name (e.g. example.org)." }

        val discovered = linkedSetOf<String>()
        val sources = mutableListOf<String>()

        val crtDeferred = async(Dispatchers.IO) {
            runCatching {
                val encoded = URLEncoder.encode("%.$domain", "UTF-8")
                val req = Request.Builder()
                    .url("https://crt.sh/?q=$encoded&output=json")
                    .header("User-Agent", "BlackHatL-OSINT/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val text = resp.body?.string()?.trim().orEmpty()
                    if (!text.startsWith("[")) throw IllegalStateException("Non-JSON response")
                    val arr = JSONArray(text)
                    val list = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val nameValue = obj.optString("name_value")
                        nameValue.split("\n").forEach { line ->
                            val cleaned = line.trim().lowercase().removePrefix("*.")
                            if (cleaned.endsWith(domain) && !cleaned.contains(" ")) {
                                list += cleaned
                            }
                        }
                        if (list.size >= 200) break
                    }
                    list
                }
            }
        }

        val htDeferred = if (mode != com.example.blackhat.model.ScanMode.PASSIVE) {
            async(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder()
                        .url("https://api.hackertarget.com/hostsearch/?q=${URLEncoder.encode(domain, "UTF-8")}")
                        .header("User-Agent", "BlackHatL-OSINT/1.0")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val text = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful || text.startsWith("error", true) || text.contains("API count exceeded")) {
                            emptyList()
                        } else {
                            text.lines().mapNotNull { line ->
                                val sub = line.substringBefore(",").trim().lowercase()
                                sub.takeIf { it.endsWith(domain) }
                            }
                        }
                    }
                }
            }
        } else null

        val crtRes = crtDeferred.await()
        crtRes.getOrNull()?.let {
            if (it.isNotEmpty()) {
                discovered.addAll(it)
                sources += "crt.sh"
            }
        }
        htDeferred?.await()?.getOrNull()?.let {
            if (it.isNotEmpty()) {
                discovered.addAll(it)
                sources += "HackerTarget"
            }
        }

        // If passive crt.sh failed, still attempt HackerTarget fallback
        if (discovered.isEmpty() && htDeferred == null) {
            runCatching {
                val req = Request.Builder()
                    .url("https://api.hackertarget.com/hostsearch/?q=${URLEncoder.encode(domain, "UTF-8")}")
                    .header("User-Agent", "BlackHatL-OSINT/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (resp.isSuccessful && !text.startsWith("error", true)) {
                        text.lines().forEach { line ->
                            val sub = line.substringBefore(",").trim().lowercase()
                            if (sub.endsWith(domain)) discovered += sub
                        }
                        if (discovered.isNotEmpty()) sources += "HackerTarget"
                    }
                }
            }
        }

        val sorted = discovered.sorted()
        val resolvedIps: Map<String, String> = if (mode == com.example.blackhat.model.ScanMode.DEEP && sorted.isNotEmpty()) {
            sorted.take(20).map { sub ->
                async(Dispatchers.IO) {
                    val ip = runCatching { java.net.InetAddress.getByName(sub).hostAddress.orEmpty() }.getOrDefault("")
                    sub to ip
                }
            }.awaitAll().toMap()
        } else emptyMap()

        val entries = if (sorted.isEmpty()) {
            listOf(
                ReportEntry(
                    key = "Result",
                    value = "No subdomains found in passive CT/DNS logs for $domain.",
                    severity = EntrySeverity.WARN,
                )
            )
        } else {
            sorted.take(120).mapIndexed { index, sub ->
                val ip = resolvedIps[sub]
                val display = if (!ip.isNullOrEmpty()) "$sub  ->  $ip" else sub
                ReportEntry(
                    key = "#${index + 1}",
                    value = display,
                    severity = EntrySeverity.GOOD,
                    actionUrl = "https://$sub",
                )
            }
        }

        val sourceText = if (sources.isEmpty()) "crt.sh / Passive" else sources.joinToString(" + ")
        val sections = listOf(
            ReportSection(
                title = "Enumeration Summary (${mode.labelEn})",
                entries = listOf(
                    ReportEntry("Root Domain", domain),
                    ReportEntry("Intelligence Sources", sourceText),
                    ReportEntry("Unique Subdomains", sorted.size.toString(), if (sorted.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.WARN),
                ),
            ),
            ReportSection(
                title = "Discovered Hosts (${minOf(sorted.size, 120)} shown)",
                entries = entries,
            ),
        )

        val duration = System.currentTimeMillis() - start
        val raw = buildReportText("SUBDOMAIN DISCOVERY (${mode.labelEn.uppercase()})", domain, duration, sections)
        OsintReport(
            toolId = OsintToolId.SUBDOMAIN_CT,
            toolTitle = "Subdomain Discovery (CT)",
            target = domain,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "Discovered ${sorted.size} unique subdomains via $sourceText (${mode.labelEn}).",
            badges = listOf(
                StatusBadge("${sorted.size} Subdomains", if (sorted.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.WARN),
                StatusBadge(mode.labelEn, EntrySeverity.INFO),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    suspend fun auditEmailSecurity(rawTarget: String, provider: DohProvider): OsintReport = coroutineScope {
        val start = System.currentTimeMillis()
        val domain = TargetUtils.extractHost(rawTarget)
        require(domain.contains(".")) { "Please enter a valid domain name." }

        val mxDeferred = async { runCatching { queryDoh(domain, "MX", provider) }.getOrDefault(emptyList()) }
        val txtDeferred = async { runCatching { queryDoh(domain, "TXT", provider) }.getOrDefault(emptyList()) }
        val dmarcDeferred = async { runCatching { queryDoh("_dmarc.$domain", "TXT", provider) }.getOrDefault(emptyList()) }

        val mx = mxDeferred.await()
        val txt = txtDeferred.await()
        val dmarc = dmarcDeferred.await()

        val spfRecords = txt.filter { it.data.contains("v=spf1", ignoreCase = true) }
        val dmarcRecords = dmarc.filter { it.data.contains("v=DMARC1", ignoreCase = true) }

        val spfSeverity = when {
            spfRecords.any { it.data.contains("-all") } -> EntrySeverity.GOOD
            spfRecords.any { it.data.contains("~all") } -> EntrySeverity.INFO
            spfRecords.isNotEmpty() -> EntrySeverity.WARN
            else -> EntrySeverity.ALERT
        }

        val dmarcPolicy = dmarcRecords.firstOrNull()?.data.orEmpty()
        val dmarcSeverity = when {
            dmarcPolicy.contains("p=reject", ignoreCase = true) -> EntrySeverity.GOOD
            dmarcPolicy.contains("p=quarantine", ignoreCase = true) -> EntrySeverity.GOOD
            dmarcPolicy.contains("p=none", ignoreCase = true) -> EntrySeverity.WARN
            dmarcRecords.isEmpty() -> EntrySeverity.ALERT
            else -> EntrySeverity.INFO
        }

        val postureEntries = listOf(
            ReportEntry(
                key = "SPF Record",
                value = spfRecords.firstOrNull()?.data ?: "Missing — domain vulnerable to sender spoofing",
                severity = spfSeverity,
            ),
            ReportEntry(
                key = "DMARC Policy",
                value = dmarcRecords.firstOrNull()?.data ?: "Missing _dmarc.$domain TXT record",
                severity = dmarcSeverity,
            ),
            ReportEntry(
                key = "Mail Exchangers (MX)",
                value = if (mx.isEmpty()) "No MX records configured" else "${mx.size} MX host(s) active",
                severity = if (mx.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.WARN,
            ),
        )

        val mxEntries = mx.mapIndexed { idx, rec ->
            ReportEntry("MX #${idx + 1} (TTL ${rec.ttl}s)", rec.data, EntrySeverity.INFO)
        }

        val sections = buildList {
            add(ReportSection("Anti-Spoofing Posture", postureEntries))
            if (mxEntries.isNotEmpty()) add(ReportSection("Mail Exchanger Hosts", mxEntries))
        }

        val score = listOf(
            if (spfRecords.isNotEmpty()) 1 else 0,
            if (dmarcRecords.isNotEmpty()) 1 else 0,
            if (mx.isNotEmpty()) 1 else 0,
        ).sum()

        val duration = System.currentTimeMillis() - start
        val raw = buildReportText("EMAIL SECURITY AUDIT", domain, duration, sections)
        OsintReport(
            toolId = OsintToolId.EMAIL_SEC,
            toolTitle = "SPF / DMARC / MX Audit",
            target = domain,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "SPF: ${if (spfRecords.isNotEmpty()) "Present" else "Missing"}, DMARC: ${if (dmarcRecords.isNotEmpty()) "Present" else "Missing"}, MX: ${mx.size}.",
            badges = listOf(
                StatusBadge("Score $score/3", if (score == 3) EntrySeverity.GOOD else if (score >= 2) EntrySeverity.WARN else EntrySeverity.ALERT),
                StatusBadge("MX: ${mx.size}", EntrySeverity.INFO),
            ),
            sections = sections,
            rawText = raw,
        )
    }
}

internal fun buildReportText(
    header: String,
    target: String,
    durationMs: Long,
    sections: List<ReportSection>,
): String = buildString {
    appendLine("[$header] Target: $target (${durationMs}ms)")
    appendLine("=".repeat(44))
    sections.forEach { section ->
        appendLine()
        appendLine("## ${section.title}")
        section.entries.forEach { entry ->
            appendLine("  ${entry.key}: ${entry.value}")
        }
    }
}
