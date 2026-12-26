package com.example.blackhat.engine

import com.example.blackhat.model.DohProvider
import com.example.blackhat.model.EntrySeverity
import com.example.blackhat.model.OsintReport
import com.example.blackhat.model.OsintToolId
import com.example.blackhat.model.ReportEntry
import com.example.blackhat.model.ReportSection
import com.example.blackhat.model.ScanMode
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
import java.net.InetAddress
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale

class DeepReconModulesEngine(
    private val client: OkHttpClient,
    private val dnsEngine: DomainDnsEngine,
) {
    suspend fun inspectDnssecAndCaa(rawTarget: String, provider: DohProvider): OsintReport = coroutineScope {
        val start = System.currentTimeMillis()
        val domain = TargetUtils.extractHost(rawTarget)
        require(domain.contains(".")) { "Please enter a valid domain name." }

        val dnskeyDef = async { runCatching { queryRawDoh(domain, "DNSKEY", provider) }.getOrNull() }
        val dsDef = async { runCatching { queryRawDoh(domain, "DS", provider) }.getOrNull() }
        val caaDef = async { runCatching { dnsEngine.queryDoh(domain, "CAA", provider) }.getOrDefault(emptyList()) }
        val aDef = async { runCatching { queryRawDoh(domain, "A", provider) }.getOrNull() }

        val dnskeyJson = dnskeyDef.await()
        val dsJson = dsDef.await()
        val caaRecords = caaDef.await()
        val aJson = aDef.await()

        val adValidated = aJson?.optBoolean("AD", false) == true
        val dnskeys = extractAnswers(dnskeyJson)
        val dsRecords = extractAnswers(dsJson)

        val postureEntries = listOf(
            ReportEntry(
                key = "DNSSEC Authenticated (AD)",
                value = if (adValidated) "VALIDATED (AD=1)" else "Not Validated / Unsigned (AD=0)",
                severity = if (adValidated) EntrySeverity.GOOD else EntrySeverity.WARN,
            ),
            ReportEntry(
                key = "DS Delegation Records",
                value = if (dsRecords.isEmpty()) "None published at parent zone" else "${dsRecords.size} DS record(s)",
                severity = if (dsRecords.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.WARN,
            ),
            ReportEntry(
                key = "DNSKEY Public Keys",
                value = if (dnskeys.isEmpty()) "None found" else "${dnskeys.size} key(s) present",
                severity = if (dnskeys.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.INFO,
            ),
            ReportEntry(
                key = "CAA Certificate Policy",
                value = if (caaRecords.isEmpty()) "No CAA restriction (any CA can issue)" else "${caaRecords.size} CAA rule(s) enforced",
                severity = if (caaRecords.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.WARN,
            ),
        )

        val detailEntries = buildList {
            dsRecords.take(5).forEachIndexed { i, d -> add(ReportEntry("DS #${i + 1}", d, EntrySeverity.GOOD)) }
            caaRecords.forEachIndexed { i, c -> add(ReportEntry("CAA #${i + 1}", c.data, EntrySeverity.GOOD)) }
            dnskeys.take(4).forEachIndexed { i, k -> add(ReportEntry("DNSKEY #${i + 1}", k.take(96))) }
        }

        val sections = buildList {
            add(ReportSection("DNSSEC & Issuance Posture", postureEntries))
            if (detailEntries.isNotEmpty()) add(ReportSection("Cryptographic Records", detailEntries))
        }

        val duration = System.currentTimeMillis() - start
        val raw = buildReportText("DNSSEC & CAA VERIFIER", domain, duration, sections)
        OsintReport(
            toolId = OsintToolId.DNSSEC_POSTURE,
            toolTitle = "DNSSEC & CAA Verifier",
            target = domain,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "DNSSEC: ${if (adValidated) "Validated" else "Unsigned"} • CAA Rules: ${caaRecords.size}.",
            badges = listOf(
                StatusBadge(if (adValidated) "DNSSEC Valid" else "Unsigned", if (adValidated) EntrySeverity.GOOD else EntrySeverity.WARN),
                StatusBadge("CAA: ${caaRecords.size}", if (caaRecords.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.INFO),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    suspend fun lookupBgpPrefixIntel(rawTarget: String): OsintReport = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val input = TargetUtils.extractHost(rawTarget)
        require(input.isNotEmpty()) { "Please enter an IP, domain, or ASN (e.g. 1.1.1.1 or AS13335)." }

        val isAsn = input.uppercase(Locale.US).startsWith("AS") && input.drop(2).all { it.isDigit() }
        val resolvedTarget = if (isAsn || TargetUtils.isLikelyIp(input)) {
            input.uppercase(Locale.US)
        } else {
            InetAddress.getByName(input).hostAddress ?: input
        }

        val summaryEntries = mutableListOf<ReportEntry>()
        val prefixEntries = mutableListOf<ReportEntry>()
        var originAsn = if (isAsn) resolvedTarget else ""

        if (!isAsn) {
            val netJson = fetchJson("https://stat.ripe.net/data/network-info/data.json?resource=${URLEncoder.encode(resolvedTarget, "UTF-8")}")
            val data = netJson.optJSONObject("data")
            val prefix = data?.optString("prefix").orEmpty()
            val asns = data?.optJSONArray("asns")
            val asnList = if (asns != null) (0 until asns.length()).map { "AS${asns.optString(it)}" } else emptyList()
            if (originAsn.isEmpty() && asnList.isNotEmpty()) originAsn = asnList.first()

            summaryEntries += ReportEntry("Queried Input", input)
            summaryEntries += ReportEntry("Resolved Resource", resolvedTarget, EntrySeverity.GOOD)
            summaryEntries += ReportEntry("Announced Prefix", prefix.ifEmpty { "Unknown" }, EntrySeverity.GOOD)
            summaryEntries += ReportEntry("Origin ASN(s)", asnList.joinToString(", ").ifEmpty { "None" }, EntrySeverity.INFO)
        } else {
            summaryEntries += ReportEntry("Autonomous System", originAsn, EntrySeverity.GOOD)
        }

        if (originAsn.isNotEmpty()) {
            val overviewJson = runCatching {
                fetchJson("https://stat.ripe.net/data/as-overview/data.json?resource=${URLEncoder.encode(originAsn, "UTF-8")}")
            }.getOrNull()
            val ovData = overviewJson?.optJSONObject("data")
            ovData?.optString("holder")?.takeIf { it.isNotEmpty() }?.let {
                summaryEntries += ReportEntry("AS Holder", it, EntrySeverity.GOOD)
            }
            ovData?.optBoolean("announced")?.let { announced ->
                summaryEntries += ReportEntry("BGP Announced", if (announced) "Active in Global Table" else "Not Announced", if (announced) EntrySeverity.GOOD else EntrySeverity.WARN)
            }

            val prefixesJson = runCatching {
                fetchJson("https://stat.ripe.net/data/announced-prefixes/data.json?resource=${URLEncoder.encode(originAsn, "UTF-8")}")
            }.getOrNull()
            val prefixesArr = prefixesJson?.optJSONObject("data")?.optJSONArray("prefixes")
            if (prefixesArr != null) {
                val limit = minOf(prefixesArr.length(), 35)
                for (i in 0 until limit) {
                    val item = prefixesArr.optJSONObject(i) ?: continue
                    val pfx = item.optString("prefix")
                    if (pfx.isNotEmpty()) {
                        prefixEntries += ReportEntry("Prefix #${i + 1}", pfx, EntrySeverity.INFO)
                    }
                }
            }
        }

        val sections = buildList {
            add(ReportSection("BGP & ASN Overview", summaryEntries))
            if (prefixEntries.isNotEmpty()) {
                add(ReportSection("Announced Prefixes (${prefixEntries.size} shown)", prefixEntries))
            }
        }

        val duration = System.currentTimeMillis() - start
        val raw = buildReportText("BGP PREFIX & ROUTING INTEL", resolvedTarget, duration, sections)
        OsintReport(
            toolId = OsintToolId.BGP_PREFIX,
            toolTitle = "BGP Prefix & Routing Intel",
            target = resolvedTarget,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "${originAsn.ifEmpty { resolvedTarget }} • ${prefixEntries.size} announced prefix(es) retrieved from RIPEstat.",
            badges = listOf(
                StatusBadge(originAsn.ifEmpty { "BGP" }, EntrySeverity.GOOD),
                StatusBadge("${prefixEntries.size} Prefixes", EntrySeverity.INFO),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    suspend fun inspectTechStackAndCookies(rawTarget: String, mode: ScanMode): OsintReport = coroutineScope {
        val start = System.currentTimeMillis()
        val url = TargetUtils.normalizeHttpsUrl(rawTarget)
        val host = TargetUtils.extractHost(rawTarget)
        require(host.isNotEmpty()) { "Please enter a valid domain or URL." }

        val pageDeferred = async(Dispatchers.IO) { fetchPageWithHeaders(url) }
        val sitemapDeferred = if (mode != ScanMode.PASSIVE) {
            async(Dispatchers.IO) { fetchPageWithHeaders("https://$host/sitemap.xml") }
        } else null

        val page = pageDeferred.await()
        val sitemap = sitemapDeferred?.await()

        val detectedTech = linkedSetOf<String>()
        val headers = page.headers
        val bodyLower = page.body.lowercase(Locale.US)

        headers["Server"]?.let { detectedTech += "Server: $it" }
        headers["X-Powered-By"]?.let { detectedTech += "Powered By: $it" }
        if (headers["CF-RAY"] != null || headers["Server"]?.contains("cloudflare", true) == true) detectedTech += "CDN/WAF: Cloudflare"
        if (headers["X-Vercel-Id"] != null) detectedTech += "Platform: Vercel"
        if (headers["X-Amz-Cf-Id"] != null) detectedTech += "CDN: AWS CloudFront"
        if (headers["X-GitHub-Request-Id"] != null) detectedTech += "Hosting: GitHub"

        val htmlSignatures = listOf(
            "wp-content" to "CMS: WordPress",
            "__next" to "Framework: Next.js",
            "__nuxt" to "Framework: Nuxt.js",
            "react" to "Library: React",
            "vue" to "Library: Vue.js",
            "tailwindcss" to "CSS: Tailwind",
            "bootstrap" to "CSS: Bootstrap",
            "googletagmanager" to "Analytics: Google Tag Manager",
            "gtag(" to "Analytics: Google Analytics",
            "shopify" to "Commerce: Shopify",
        )
        htmlSignatures.forEach { (sig, label) ->
            if (bodyLower.contains(sig)) detectedTech += label
        }

        val techEntries = if (detectedTech.isEmpty()) {
            listOf(ReportEntry("Stack", "Minimal / Custom static markup", EntrySeverity.INFO))
        } else {
            detectedTech.mapIndexed { idx, item ->
                val parts = item.split(": ", limit = 2)
                ReportEntry(parts.getOrElse(0) { "Tech #${idx + 1}" }, parts.getOrElse(1) { item }, EntrySeverity.GOOD)
            }
        }

        val cookieHeaders = page.setCookies
        val cookieEntries = if (cookieHeaders.isEmpty()) {
            listOf(ReportEntry("Set-Cookie", "No session cookies set on landing request", EntrySeverity.GOOD))
        } else {
            cookieHeaders.mapIndexed { idx, rawCookie ->
                val name = rawCookie.substringBefore("=")
                val hasHttpOnly = rawCookie.contains("HttpOnly", ignoreCase = true)
                val hasSecure = rawCookie.contains("Secure", ignoreCase = true)
                val hasSameSite = rawCookie.contains("SameSite", ignoreCase = true)
                val sev = if (hasHttpOnly && hasSecure) EntrySeverity.GOOD else EntrySeverity.WARN
                ReportEntry(
                    key = "Cookie #${idx + 1}: $name",
                    value = "HttpOnly=$hasHttpOnly • Secure=$hasSecure • SameSite=$hasSameSite",
                    severity = sev,
                )
            }
        }

        val sitemapEntries = if (sitemap != null && sitemap.code == 200) {
            val urlCount = Regex("<loc>", RegexOption.IGNORE_CASE).findAll(sitemap.body).count()
            listOf(
                ReportEntry("sitemap.xml", "Found (HTTP 200)", EntrySeverity.GOOD, "https://$host/sitemap.xml"),
                ReportEntry("Indexed <loc> URLs", urlCount.toString(), EntrySeverity.INFO),
            )
        } else {
            listOf(ReportEntry("sitemap.xml", if (sitemap == null) "Skipped in Passive mode" else "Not found (HTTP ${sitemap.code})"))
        }

        val sections = listOf(
            ReportSection("Detected Technology Stack (${detectedTech.size})", techEntries),
            ReportSection("Cookie Security Flags (${cookieHeaders.size})", cookieEntries),
            ReportSection("Sitemap & Crawling", sitemapEntries),
        )

        val duration = System.currentTimeMillis() - start
        val raw = buildReportText("TECH STACK & COOKIE AUDIT", url, duration, sections)
        OsintReport(
            toolId = OsintToolId.TECH_STACK,
            toolTitle = "Tech Stack & Cookie Audit",
            target = url,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "Detected ${detectedTech.size} technologies, ${cookieHeaders.size} cookie(s) • HTTP ${page.code}.",
            badges = listOf(
                StatusBadge("${detectedTech.size} Tech", EntrySeverity.GOOD),
                StatusBadge("HTTP ${page.code}", EntrySeverity.INFO),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    suspend fun lookupWaybackUrls(rawTarget: String, mode: ScanMode): OsintReport = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val domain = TargetUtils.extractHost(rawTarget).removePrefix("www.")
        require(domain.contains(".")) { "Please enter a valid domain (e.g. example.org)." }

        val limit = if (mode == ScanMode.DEEP) 120 else 45
        val cdxUrl = "https://web.archive.org/cdx/search/cdx?url=${URLEncoder.encode("$domain/*", "UTF-8")}&output=json&fl=original,statuscode,timestamp&collapse=urlkey&limit=$limit"

        val req = Request.Builder()
            .url(cdxUrl)
            .header("User-Agent", "BlackHatL-OSINT/1.0")
            .build()

        val body = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Wayback CDX returned HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }

        val arr = JSONArray(body)
        val archivedUrls = mutableListOf<Triple<String, String, String>>()
        // row 0 is header ["original","statuscode","timestamp"]
        for (i in 1 until arr.length()) {
            val row = arr.optJSONArray(i) ?: continue
            val origUrl = row.optString(0)
            val status = row.optString(1)
            val ts = row.optString(2).take(8)
            if (origUrl.isNotEmpty()) {
                archivedUrls += Triple(origUrl, status, ts)
            }
        }

        val interestingKeywords = listOf("api", "admin", "login", "auth", "config", ".json", ".xml", "graphql", "v1", "v2")
        val interesting = archivedUrls.filter { (u, _, _) ->
            interestingKeywords.any { kw -> u.contains(kw, ignoreCase = true) }
        }

        val summaryEntries = listOf(
            ReportEntry("Target Domain", domain),
            ReportEntry("Source", "Internet Archive Wayback CDX (Passive)"),
            ReportEntry("Archived Endpoints", archivedUrls.size.toString(), if (archivedUrls.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.WARN),
            ReportEntry("Notable Paths", interesting.size.toString(), if (interesting.isNotEmpty()) EntrySeverity.INFO else EntrySeverity.INFO),
        )

        val sections = buildList {
            add(ReportSection("Archive Recon Summary", summaryEntries))
            if (interesting.isNotEmpty()) {
                add(
                    ReportSection(
                        title = "Interesting Historical Endpoints (${interesting.size})",
                        entries = interesting.take(35).map { (u, code, ts) ->
                            ReportEntry("HTTP $code • $ts", u, EntrySeverity.GOOD, u)
                        },
                    )
                )
            }
            add(
                ReportSection(
                    title = "Sample Archived URLs (${minOf(archivedUrls.size, 50)} shown)",
                    entries = if (archivedUrls.isEmpty()) {
                        listOf(ReportEntry("Result", "No archived snapshots found for $domain.", EntrySeverity.WARN))
                    } else {
                        archivedUrls.take(50).map { (u, code, ts) ->
                            ReportEntry("HTTP $code • $ts", u, EntrySeverity.INFO, u)
                        }
                    },
                )
            )
        }

        val duration = System.currentTimeMillis() - start
        val raw = buildReportText("WAYBACK ARCHIVE RECON", domain, duration, sections)
        OsintReport(
            toolId = OsintToolId.WAYBACK_ARCHIVE,
            toolTitle = "Wayback Archive URL Recon",
            target = domain,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "Collected ${archivedUrls.size} archived URLs (${interesting.size} notable paths) passively.",
            badges = listOf(
                StatusBadge("${archivedUrls.size} URLs", if (archivedUrls.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.WARN),
                StatusBadge("${interesting.size} Notable", EntrySeverity.INFO),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    suspend fun lookupMacVendor(rawMac: String): OsintReport = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val cleaned = rawMac.trim().uppercase(Locale.US)
        val hexOnly = cleaned.replace(Regex("[:\\-.]"), "")
        require(hexOnly.length >= 6 && hexOnly.all { it in '0'..'9' || it in 'A'..'F' }) {
            "Enter a valid MAC address or 6-hex OUI prefix (e.g. FC:FB:FB:01:FA:21)."
        }
        val formattedPrefix = hexOnly.take(6).chunked(2).joinToString(":")

        val req = Request.Builder()
            .url("https://api.macvendors.com/${URLEncoder.encode(cleaned, "UTF-8")}")
            .header("User-Agent", "BlackHatL-OSINT/1.0")
            .build()

        val vendor = client.newCall(req).execute().use { resp ->
            when {
                resp.isSuccessful -> resp.body?.string()?.trim().orEmpty()
                resp.code == 404 -> "Unknown / Unregistered OUI Vendor"
                else -> throw IllegalStateException("MAC OUI lookup returned HTTP ${resp.code}")
            }
        }

        val isRandomized = hexOnly.getOrNull(1)?.let { it in setOf('2', '6', 'A', 'E') } == true
        val sections = listOf(
            ReportSection(
                title = "IEEE OUI Vendor Identification",
                entries = listOf(
                    ReportEntry("Input MAC", cleaned),
                    ReportEntry("OUI Prefix", formattedPrefix, EntrySeverity.INFO),
                    ReportEntry("Manufacturer / Vendor", vendor, if (vendor.startsWith("Unknown")) EntrySeverity.WARN else EntrySeverity.GOOD),
                    ReportEntry("Locally Administered Bit", if (isRandomized) "Yes (Possible randomized/private MAC)" else "No (Factory Burned-In Address)", if (isRandomized) EntrySeverity.WARN else EntrySeverity.GOOD),
                ),
            )
        )

        val duration = System.currentTimeMillis() - start
        val raw = buildReportText("MAC ADDRESS OUI VENDOR", cleaned, duration, sections)
        OsintReport(
            toolId = OsintToolId.MAC_OUI,
            toolTitle = "MAC Address OUI Vendor",
            target = cleaned,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "$formattedPrefix -> $vendor",
            badges = listOf(
                StatusBadge(formattedPrefix, EntrySeverity.INFO),
                StatusBadge(if (isRandomized) "Randomized?" else "Burned-In", if (isRandomized) EntrySeverity.WARN else EntrySeverity.GOOD),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    fun analyzeHashAndEncoding(rawInput: String): OsintReport {
        val start = System.currentTimeMillis()
        val input = rawInput.trim()
        require(input.isNotEmpty()) { "Enter text, a hash string, or Base64 to analyze." }

        val identifiedTypes = identifyHashFormat(input)
        val decodedBase64 = runCatching {
            val bytes = android.util.Base64.decode(input, android.util.Base64.DEFAULT)
            val str = String(bytes, Charsets.UTF_8)
            if (str.isNotBlank() && str.all { !it.isISOControl() || it == '\n' || it == '\t' }) str else null
        }.getOrNull()

        val encodedBase64 = android.util.Base64.encodeToString(input.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
        val hexEncoded = input.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }

        val digestEntries = listOf(
            ReportEntry("MD5", digest("MD5", input)),
            ReportEntry("SHA-1", digest("SHA-1", input)),
            ReportEntry("SHA-256", digest("SHA-256", input), EntrySeverity.GOOD),
            ReportEntry("SHA-512", digest("SHA-512", input)),
        )

        val transformEntries = buildList {
            add(ReportEntry("Length", "${input.length} characters"))
            add(ReportEntry("Detected Format", identifiedTypes.joinToString(", "), if (identifiedTypes.first() != "Plaintext / Raw String") EntrySeverity.GOOD else EntrySeverity.INFO))
            add(ReportEntry("Base64 Encoded", encodedBase64))
            if (decodedBase64 != null && input.length >= 4) {
                add(ReportEntry("Base64 Decoded", decodedBase64, EntrySeverity.GOOD))
            }
            add(ReportEntry("Hex Encoded", hexEncoded))
        }

        val sections = listOf(
            ReportSection("Format Detection & Encoding", transformEntries),
            ReportSection("Cryptographic Digests (of Input)", digestEntries),
        )

        val duration = System.currentTimeMillis() - start
        val raw = buildReportText("HASH & ENCODING LAB", input.take(40), duration, sections)
        return OsintReport(
            toolId = OsintToolId.HASH_TOOLKIT,
            toolTitle = "Hash, Base64 & Hex Lab",
            target = input.take(48),
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "Format: ${identifiedTypes.first()} • Generated MD5, SHA-1, SHA-256, SHA-512 & Base64.",
            badges = listOf(
                StatusBadge(identifiedTypes.first(), EntrySeverity.GOOD),
                StatusBadge("${input.length} chars", EntrySeverity.INFO),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    private fun identifyHashFormat(s: String): List<String> {
        val hex = s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        return when {
            hex && s.length == 32 -> listOf("MD5", "NTLM", "MD4")
            hex && s.length == 40 -> listOf("SHA-1", "RIPEMD-160")
            hex && s.length == 64 -> listOf("SHA-256", "SHA3-256")
            hex && s.length == 128 -> listOf("SHA-512", "SHA3-512")
            s.startsWith("\$2a\$") || s.startsWith("\$2b\$") || s.startsWith("\$2y\$") -> listOf("bcrypt")
            s.startsWith("\$argon2") -> listOf("Argon2")
            s.startsWith("eyJ") && s.count { it == '.' } == 2 -> listOf("JWT Token")
            else -> listOf("Plaintext / Raw String")
        }
    }

    private fun digest(algo: String, text: String): String =
        MessageDigest.getInstance(algo)
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun queryRawDoh(domain: String, type: String, provider: DohProvider): JSONObject? {
        val url = "${provider.endpoint}?name=${URLEncoder.encode(domain, "UTF-8")}&type=$type"
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/dns-json")
            .header("User-Agent", "BlackHatL-OSINT/1.0")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            JSONObject(body)
        }
    }

    private fun extractAnswers(json: JSONObject?): List<String> {
        val arr = json?.optJSONArray("Answer") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val d = arr.optJSONObject(i)?.optString("data")?.trim().orEmpty()
                if (d.isNotEmpty()) add(d)
            }
        }
    }

    private fun fetchJson(url: String): JSONObject {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "BlackHatL-OSINT/1.0")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IllegalStateException("Empty JSON response")
            return JSONObject(body)
        }
    }

    private data class PageData(
        val code: Int,
        val headers: Map<String, String>,
        val setCookies: List<String>,
        val body: String,
    )

    private fun fetchPageWithHeaders(url: String): PageData {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "BlackHatL-OSINT/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                val map = linkedMapOf<String, String>()
                for (i in 0 until resp.headers.size) {
                    map[resp.headers.name(i)] = resp.headers.value(i)
                }
                PageData(
                    code = resp.code,
                    headers = map,
                    setCookies = resp.headers.values("Set-Cookie"),
                    body = resp.body?.string().orEmpty().take(150_000),
                )
            }
        } catch (_: Exception) {
            PageData(0, emptyMap(), emptyList(), "")
        }
    }
}
