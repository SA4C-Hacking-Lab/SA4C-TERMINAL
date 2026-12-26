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
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.URLEncoder
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

class WebIdentityEngine(
    private val client: OkHttpClient,
    private val dnsEngine: DomainDnsEngine,
) {
    private data class PlatformProbe(
        val name: String,
        val checkUrl: String,
        val profileUrl: String,
        val isJsonApi: Boolean = false,
        val jsonSummaryParser: ((JSONObject) -> String)? = null,
    )

    suspend fun inspectHttpHeaders(rawTarget: String): OsintReport = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val url = TargetUtils.normalizeHttpsUrl(rawTarget)
        require(url.isNotEmpty()) { "Please enter a valid domain or URL." }

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "MultiOSINT/1.0 SecurityHeaderAudit")
            .build()

        client.newCall(req).execute().use { resp ->
            val headers = resp.headers
            val securityHeaderNames = listOf(
                "Strict-Transport-Security",
                "Content-Security-Policy",
                "X-Frame-Options",
                "X-Content-Type-Options",
                "Referrer-Policy",
                "Permissions-Policy",
            )

            var presentCount = 0
            val secEntries = securityHeaderNames.map { headerName ->
                val value = headers[headerName]
                if (value != null) {
                    presentCount++
                    ReportEntry(headerName, value, EntrySeverity.GOOD)
                } else {
                    ReportEntry(headerName, "Missing", EntrySeverity.ALERT)
                }
            }

            val grade = when (presentCount) {
                6 -> "A+"
                5 -> "A"
                4 -> "B"
                3 -> "C"
                2 -> "D"
                else -> "F"
            }

            val overviewEntries = listOf(
                ReportEntry("Final URL", resp.request.url.toString(), EntrySeverity.INFO, resp.request.url.toString()),
                ReportEntry("HTTP Status", "${resp.code} ${resp.message}", if (resp.isSuccessful) EntrySeverity.GOOD else EntrySeverity.WARN),
                ReportEntry("Security Grade", "$grade ($presentCount/6 headers)", if (presentCount >= 4) EntrySeverity.GOOD else EntrySeverity.WARN),
                ReportEntry("Server", headers["Server"] ?: "Hidden / Not disclosed"),
                ReportEntry("X-Powered-By", headers["X-Powered-By"] ?: "Hidden / Not disclosed"),
            )

            val allHeadersEntries = (0 until headers.size).map { idx ->
                ReportEntry(headers.name(idx), headers.value(idx))
            }

            val sections = listOf(
                ReportSection("Response Overview", overviewEntries),
                ReportSection("Security Header Posture", secEntries),
                ReportSection("Raw Response Headers (${headers.size})", allHeadersEntries),
            )

            val duration = System.currentTimeMillis() - start
            val raw = buildReportText("HTTP SECURITY HEADERS", url, duration, sections)
            OsintReport(
                toolId = OsintToolId.HTTP_HEADERS,
                toolTitle = "HTTP Security Headers",
                target = url,
                timestampMillis = System.currentTimeMillis(),
                durationMs = duration,
                summary = "HTTP ${resp.code} • Security Header Grade $grade ($presentCount/6 present).",
                badges = listOf(
                    StatusBadge("Grade $grade", if (presentCount >= 4) EntrySeverity.GOOD else if (presentCount >= 2) EntrySeverity.WARN else EntrySeverity.ALERT),
                    StatusBadge("HTTP ${resp.code}", EntrySeverity.INFO),
                ),
                sections = sections,
                rawText = raw,
            )
        }
    }

    suspend fun inspectSslCertificate(rawTarget: String): OsintReport = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val host = TargetUtils.extractHost(rawTarget)
        require(host.isNotEmpty()) { "Please enter a valid domain or hostname." }

        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val socket = (factory.createSocket() as SSLSocket)

        socket.use { ssl ->
            ssl.soTimeout = 8000
            val params = SSLParameters().apply {
                serverNames = listOf(SNIHostName(host))
            }
            ssl.sslParameters = params
            ssl.connect(InetSocketAddress(host, 443), 8000)
            ssl.startHandshake()

            val session = ssl.session
            val cert = session.peerCertificates.firstOrNull() as? X509Certificate
                ?: throw IllegalStateException("No X.509 certificate presented by $host")

            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }

            val daysRemaining = TimeUnit.MILLISECONDS.toDays(cert.notAfter.time - System.currentTimeMillis())
            val validitySeverity = when {
                daysRemaining < 0 -> EntrySeverity.ALERT
                daysRemaining < 21 -> EntrySeverity.WARN
                else -> EntrySeverity.GOOD
            }

            val sans = runCatching {
                cert.subjectAlternativeNames
                    ?.mapNotNull { it.getOrNull(1)?.toString() }
                    .orEmpty()
            }.getOrDefault(emptyList())

            val certEntries = listOf(
                ReportEntry("Subject", cert.subjectX500Principal.name, EntrySeverity.GOOD),
                ReportEntry("Issuer", cert.issuerX500Principal.name),
                ReportEntry("TLS Protocol", session.protocol, if (session.protocol.contains("1.3")) EntrySeverity.GOOD else EntrySeverity.INFO),
                ReportEntry("Cipher Suite", session.cipherSuite),
                ReportEntry("Valid From", "${fmt.format(cert.notBefore)} UTC"),
                ReportEntry("Expires On", "${fmt.format(cert.notAfter)} UTC ($daysRemaining days left)", validitySeverity),
                ReportEntry("Serial (Hex)", cert.serialNumber.toString(16).uppercase()),
                ReportEntry("SHA-256 Fingerprint", TargetUtils.sha256Hex(cert.encoded)),
            )

            val sanEntries = if (sans.isEmpty()) {
                listOf(ReportEntry("SANs", "None listed"))
            } else {
                sans.take(40).mapIndexed { i, san -> ReportEntry("SAN #${i + 1}", san) }
            }

            val sections = listOf(
                ReportSection("X.509 Certificate Details", certEntries),
                ReportSection("Subject Alternative Names (${sans.size})", sanEntries),
            )

            val duration = System.currentTimeMillis() - start
            val raw = buildReportText("SSL / TLS INSPECTOR", host, duration, sections)
            OsintReport(
                toolId = OsintToolId.SSL_INSPECTOR,
                toolTitle = "SSL / TLS Cert Inspector",
                target = host,
                timestampMillis = System.currentTimeMillis(),
                durationMs = duration,
                summary = "${session.protocol} • Expires in $daysRemaining days • ${sans.size} SANs.",
                badges = listOf(
                    StatusBadge(session.protocol, EntrySeverity.GOOD),
                    StatusBadge("${daysRemaining}d left", validitySeverity),
                ),
                sections = sections,
                rawText = raw,
            )
        }
    }

    suspend fun inspectWebMetadata(rawTarget: String): OsintReport = coroutineScope {
        val start = System.currentTimeMillis()
        val baseUrl = TargetUtils.normalizeHttpsUrl(rawTarget).trimEnd('/')
        val host = TargetUtils.extractHost(rawTarget)
        require(host.isNotEmpty()) { "Please enter a valid domain or URL." }

        val homeDeferred = async(Dispatchers.IO) { fetchText("$baseUrl/") }
        val robotsDeferred = async(Dispatchers.IO) { fetchText("https://$host/robots.txt") }
        val securityTxtDeferred = async(Dispatchers.IO) { fetchText("https://$host/.well-known/security.txt") }

        val home = homeDeferred.await()
        val robots = robotsDeferred.await()
        val secTxt = securityTxtDeferred.await()

        val html = home.second
        val title = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.getOrNull(1)?.replace(Regex("""\s+"""), " ")?.trim().orEmpty()
        val generator = extractMetaContent(html, "generator")
        val description = extractMetaContent(html, "description")

        val metaEntries = listOf(
            ReportEntry("Homepage Status", if (home.first > 0) "HTTP ${home.first}" else "Unreachable", if (home.first in 200..399) EntrySeverity.GOOD else EntrySeverity.WARN),
            ReportEntry("Page Title", title.ifEmpty { "Not found" }),
            ReportEntry("Meta Generator", generator.ifEmpty { "Not disclosed" }),
            ReportEntry("Meta Description", description.ifEmpty { "Not present" }),
        )

        val robotsLines = robots.second.lines().filter { it.isNotBlank() }.take(25)
        val robotsEntries = if (robots.first == 200 && robotsLines.isNotEmpty()) {
            robotsLines.mapIndexed { idx, line -> ReportEntry("Line ${idx + 1}", line.trim()) }
        } else {
            listOf(ReportEntry("robots.txt", "Not found (HTTP ${robots.first})", EntrySeverity.INFO))
        }

        val secLines = secTxt.second.lines().filter { it.isNotBlank() && !it.startsWith("#") }.take(15)
        val secEntries = if (secTxt.first == 200 && secLines.isNotEmpty()) {
            secLines.mapIndexed { idx, line -> ReportEntry("Policy ${idx + 1}", line.trim(), EntrySeverity.GOOD) }
        } else {
            listOf(ReportEntry("security.txt", "Not published at /.well-known/security.txt", EntrySeverity.WARN))
        }

        val sections = listOf(
            ReportSection("HTML & Technology Metadata", metaEntries),
            ReportSection("robots.txt Inspection", robotsEntries),
            ReportSection("security.txt Disclosure", secEntries),
        )

        val duration = System.currentTimeMillis() - start
        val raw = buildReportText("WEB METADATA & ROBOTS", host, duration, sections)
        OsintReport(
            toolId = OsintToolId.WEB_METADATA,
            toolTitle = "Web Footprint & Robots.txt",
            target = host,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "Title: ${title.take(40).ifEmpty { "N/A" }} • robots.txt: ${if (robots.first == 200) "Found" else "Missing"}.",
            badges = listOf(
                StatusBadge(if (robots.first == 200) "robots.txt" else "No robots", EntrySeverity.INFO),
                StatusBadge(if (secTxt.first == 200) "security.txt" else "No security.txt", if (secTxt.first == 200) EntrySeverity.GOOD else EntrySeverity.WARN),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    suspend fun checkUsernameFootprint(rawUsername: String): OsintReport = coroutineScope {
        val start = System.currentTimeMillis()
        val username = TargetUtils.cleanUsername(rawUsername)
        require(username.length >= 2) { "Please enter a username (at least 2 characters)." }

        val encoded = URLEncoder.encode(username, "UTF-8")
        val md5 = TargetUtils.md5Hex(username.lowercase())

        val probes = listOf(
            PlatformProbe(
                name = "GitHub",
                checkUrl = "https://api.github.com/users/$encoded",
                profileUrl = "https://github.com/$encoded",
                isJsonApi = true,
                jsonSummaryParser = { j ->
                    val name = j.optString("name").takeIf { it.isNotEmpty() } ?: username
                    val repos = j.optInt("public_repos", 0)
                    val followers = j.optInt("followers", 0)
                    "$name • $repos repos • $followers followers"
                },
            ),
            PlatformProbe(
                name = "GitLab",
                checkUrl = "https://gitlab.com/api/v4/users?username=$encoded",
                profileUrl = "https://gitlab.com/$encoded",
                isJsonApi = true,
            ),
            PlatformProbe(
                name = "Reddit",
                checkUrl = "https://www.reddit.com/user/$encoded/about.json",
                profileUrl = "https://www.reddit.com/user/$encoded",
                isJsonApi = true,
                jsonSummaryParser = { j ->
                    val data = j.optJSONObject("data")
                    val karma = (data?.optInt("link_karma", 0) ?: 0) + (data?.optInt("comment_karma", 0) ?: 0)
                    "Found • $karma total karma"
                },
            ),
            PlatformProbe(
                name = "Dev.to",
                checkUrl = "https://dev.to/api/users/by_username?url=$encoded",
                profileUrl = "https://dev.to/$encoded",
                isJsonApi = true,
                jsonSummaryParser = { j ->
                    val name = j.optString("name")
                    if (name.isNotEmpty()) "Found • $name" else "Found"
                },
            ),
            PlatformProbe(
                name = "HackerNews",
                checkUrl = "https://hacker-news.firebaseio.com/v0/user/$encoded.json",
                profileUrl = "https://news.ycombinator.com/user?id=$encoded",
                isJsonApi = true,
                jsonSummaryParser = { j ->
                    "Found • ${j.optInt("karma", 0)} karma"
                },
            ),
            PlatformProbe(
                name = "Keybase",
                checkUrl = "https://keybase.io/_/api/1.0/user/lookup.json?username=$encoded",
                profileUrl = "https://keybase.io/$encoded",
                isJsonApi = true,
            ),
            PlatformProbe(
                name = "DockerHub",
                checkUrl = "https://hub.docker.com/v2/users/$encoded/",
                profileUrl = "https://hub.docker.com/u/$encoded",
                isJsonApi = true,
            ),
            PlatformProbe(
                name = "npm",
                checkUrl = "https://www.npmjs.com/~$encoded",
                profileUrl = "https://www.npmjs.com/~$encoded",
            ),
            PlatformProbe(
                name = "PyPI",
                checkUrl = "https://pypi.org/user/$encoded/",
                profileUrl = "https://pypi.org/user/$encoded/",
            ),
            PlatformProbe(
                name = "Gravatar",
                checkUrl = "https://en.gravatar.com/$md5.json",
                profileUrl = "https://en.gravatar.com/$encoded",
                isJsonApi = true,
            ),
        )

        val results = probes.map { probe ->
            async(Dispatchers.IO) {
                evaluatePlatformProbe(probe)
            }
        }.awaitAll()

        val found = results.filter { it.second }
        val notFound = results.filter { !it.second }

        val sections = buildList {
            if (found.isNotEmpty()) {
                add(
                    ReportSection(
                        title = "Matched Profiles (${found.size})",
                        entries = found.map { (probe, _, detail) ->
                            ReportEntry(
                                key = probe.name,
                                value = "$detail\n${probe.profileUrl}",
                                severity = EntrySeverity.GOOD,
                                actionUrl = probe.profileUrl,
                            )
                        },
                    )
                )
            }
            add(
                ReportSection(
                    title = "Not Found / Unavailable (${notFound.size})",
                    entries = notFound.map { (probe, _, detail) ->
                        ReportEntry(probe.name, detail, EntrySeverity.INFO)
                    },
                )
            )
        }

        val duration = System.currentTimeMillis() - start
        val raw = buildReportText("USERNAME FOOTPRINT SCAN", username, duration, sections)
        OsintReport(
            toolId = OsintToolId.USERNAME_CHECK,
            toolTitle = "Username Footprint Scan",
            target = username,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "Found ${found.size} public profiles across ${probes.size} checked platforms.",
            badges = listOf(
                StatusBadge("${found.size} Matches", if (found.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.WARN),
                StatusBadge("${probes.size} Platforms", EntrySeverity.INFO),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    suspend fun checkEmailOsint(rawEmail: String, provider: DohProvider): OsintReport = coroutineScope {
        val start = System.currentTimeMillis()
        val email = rawEmail.trim().lowercase(Locale.US)
        require(TargetUtils.isValidEmail(email)) { "Please enter a valid email address (e.g. user@example.com)." }

        val domain = email.substringAfter("@")
        val md5 = TargetUtils.md5Hex(email)

        val gravatarDeferred = async(Dispatchers.IO) { fetchText("https://en.gravatar.com/$md5.json") }
        val mxDeferred = async { runCatching { dnsEngine.queryDoh(domain, "MX", provider) }.getOrDefault(emptyList()) }
        val txtDeferred = async { runCatching { dnsEngine.queryDoh(domain, "TXT", provider) }.getOrDefault(emptyList()) }

        val gravatar = gravatarDeferred.await()
        val mx = mxDeferred.await()
        val txt = txtDeferred.await()

        val disposableDomains = setOf(
            "mailinator.com", "guerrillamail.com", "10minutemail.com", "temp-mail.org",
            "yopmail.com", "trashmail.com", "sharklasers.com", "getnada.com",
        )
        val isDisposable = domain in disposableDomains

        val gravatarEntries = mutableListOf<ReportEntry>()
        if (gravatar.first == 200) {
            runCatching {
                val entry = JSONObject(gravatar.second).optJSONArray("entry")?.optJSONObject(0)
                val displayName = entry?.optString("displayName").orEmpty()
                val profileUrl = entry?.optString("profileUrl").orEmpty()
                val location = entry?.optString("currentLocation").orEmpty()
                gravatarEntries += ReportEntry("Gravatar Status", "Public Profile Found", EntrySeverity.GOOD, profileUrl.takeIf { it.isNotEmpty() })
                if (displayName.isNotEmpty()) gravatarEntries += ReportEntry("Display Name", displayName)
                if (location.isNotEmpty()) gravatarEntries += ReportEntry("Location", location)
                if (profileUrl.isNotEmpty()) gravatarEntries += ReportEntry("Profile URL", profileUrl, EntrySeverity.GOOD, profileUrl)
            }.onFailure {
                gravatarEntries += ReportEntry("Gravatar Status", "Profile Found (Hash: $md5)", EntrySeverity.GOOD)
            }
        } else {
            gravatarEntries += ReportEntry("Gravatar Status", "No public Gravatar profile", EntrySeverity.INFO)
        }

        val spf = txt.firstOrNull { it.data.contains("v=spf1", ignoreCase = true) }?.data

        val domainEntries = listOf(
            ReportEntry("Email Address", email),
            ReportEntry("Email MD5 (Gravatar)", md5),
            ReportEntry("Domain", domain),
            ReportEntry("Disposable Provider", if (isDisposable) "Yes (Disposable)" else "No (Standard)", if (isDisposable) EntrySeverity.WARN else EntrySeverity.GOOD),
            ReportEntry("MX Mail Servers", if (mx.isEmpty()) "None found" else mx.joinToString("\n") { it.data }, if (mx.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.ALERT),
            ReportEntry("Domain SPF", spf ?: "Not configured", if (spf != null) EntrySeverity.GOOD else EntrySeverity.WARN),
        )

        val sections = listOf(
            ReportSection("Domain & Mail Infrastructure", domainEntries),
            ReportSection("Public Gravatar Intelligence", gravatarEntries),
        )

        val duration = System.currentTimeMillis() - start
        val raw = buildReportText("EMAIL & GRAVATAR OSINT", email, duration, sections)
        OsintReport(
            toolId = OsintToolId.EMAIL_OSINT,
            toolTitle = "Email Domain & Gravatar OSINT",
            target = email,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "MX: ${mx.size} • Gravatar: ${if (gravatar.first == 200) "Found" else "None"} • ${if (isDisposable) "Disposable" else "Standard domain"}.",
            badges = listOf(
                StatusBadge(if (mx.isNotEmpty()) "Valid MX" else "No MX", if (mx.isNotEmpty()) EntrySeverity.GOOD else EntrySeverity.ALERT),
                StatusBadge(if (gravatar.first == 200) "Gravatar Found" else "No Gravatar", if (gravatar.first == 200) EntrySeverity.GOOD else EntrySeverity.INFO),
            ),
            sections = sections,
            rawText = raw,
        )
    }

    private fun evaluatePlatformProbe(probe: PlatformProbe): Triple<PlatformProbe, Boolean, String> {
        return try {
            val req = Request.Builder()
                .url(probe.checkUrl)
                .header("User-Agent", "MultiOSINT/1.0 (+https://github.com/SA4C2589)")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Triple(probe, false, "Not found (HTTP ${resp.code})")
                }
                val body = resp.body?.string().orEmpty()
                if (!probe.isJsonApi) {
                    return Triple(probe, true, "Profile active (HTTP ${resp.code})")
                }
                val trimmed = body.trim()
                if (trimmed == "null" || trimmed == "[]" || trimmed.isEmpty()) {
                    return Triple(probe, false, "Not found")
                }
                if (trimmed.startsWith("[")) {
                    val arr = org.json.JSONArray(trimmed)
                    return if (arr.length() > 0) {
                        Triple(probe, true, "Profile active (${arr.length()} match)")
                    } else {
                        Triple(probe, false, "Not found")
                    }
                }
                val json = JSONObject(trimmed)
                // Keybase returns status.code != 0 or empty them when missing
                if (probe.name == "Keybase") {
                    val them = json.optJSONObject("them")
                    return if (them != null && them.length() > 0) {
                        Triple(probe, true, "Verified Keybase identity")
                    } else {
                        Triple(probe, false, "Not found")
                    }
                }
                val summary = probe.jsonSummaryParser?.invoke(json) ?: "Profile active"
                Triple(probe, true, summary)
            }
        } catch (e: Exception) {
            Triple(probe, false, "Check timeout/error")
        }
    }

    private fun fetchText(url: String): Pair<Int, String> {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "MultiOSINT/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                resp.code to (resp.body?.string().orEmpty())
            }
        } catch (_: Exception) {
            0 to ""
        }
    }

    private fun extractMetaContent(html: String, name: String): String {
        val pattern = Regex(
            """<meta[^>]*name=["']$name["'][^>]*content=["']([^"']+)["'][^>]*>""",
            RegexOption.IGNORE_CASE,
        )
        return pattern.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }
}
