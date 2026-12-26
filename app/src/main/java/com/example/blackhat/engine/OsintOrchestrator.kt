package com.example.blackhat.engine

import android.content.Context
import com.example.blackhat.model.AppSettings
import com.example.blackhat.model.EntrySeverity
import com.example.blackhat.model.OsintReport
import com.example.blackhat.model.OsintToolCatalog
import com.example.blackhat.model.OsintToolId
import com.example.blackhat.model.ReportSection
import com.example.blackhat.model.ScanMode
import com.example.blackhat.model.StatusBadge
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class OsintOrchestrator(context: Context) {

    private fun buildClient(timeoutSeconds: Int): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .writeTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

    private val appContext = context.applicationContext

    suspend fun runTool(
        toolId: OsintToolId,
        target: String,
        settings: AppSettings,
        mode: ScanMode = ScanMode.ACTIVE,
        extraDnsType: String? = null,
    ): OsintReport {
        val client = buildClient(settings.timeoutSeconds)
        val dnsEngine = DomainDnsEngine(client)
        val netEngine = NetworkReconEngine(appContext, client)
        val webEngine = WebIdentityEngine(client, dnsEngine)
        val deepEngine = DeepReconModulesEngine(client, dnsEngine)

        return when (toolId) {
            OsintToolId.DNS_LOOKUP -> dnsEngine.lookupDnsRecords(target, settings.dohProvider, extraDnsType, mode)
            OsintToolId.WHOIS_RDAP -> dnsEngine.lookupWhoisRdap(target)
            OsintToolId.SUBDOMAIN_CT -> dnsEngine.discoverSubdomains(target, mode)
            OsintToolId.DNSSEC_POSTURE -> deepEngine.inspectDnssecAndCaa(target, settings.dohProvider)
            OsintToolId.EMAIL_SEC -> dnsEngine.auditEmailSecurity(target, settings.dohProvider)
            OsintToolId.IP_GEO_ASN -> netEngine.lookupIpGeoAsn(target)
            OsintToolId.BGP_PREFIX -> deepEngine.lookupBgpPrefixIntel(target)
            OsintToolId.PORT_PROBE -> netEngine.probeServicePorts(target, mode = mode)
            OsintToolId.HOST_PING -> netEngine.checkHostLatency(target)
            OsintToolId.MY_IP -> netEngine.lookupMyPublicIp()
            OsintToolId.HTTP_HEADERS -> webEngine.inspectHttpHeaders(target)
            OsintToolId.SSL_INSPECTOR -> webEngine.inspectSslCertificate(target)
            OsintToolId.TECH_STACK -> deepEngine.inspectTechStackAndCookies(target, mode)
            OsintToolId.WEB_METADATA -> webEngine.inspectWebMetadata(target)
            OsintToolId.WAYBACK_ARCHIVE -> deepEngine.lookupWaybackUrls(target, mode)
            OsintToolId.USERNAME_CHECK -> webEngine.checkUsernameFootprint(target)
            OsintToolId.EMAIL_OSINT -> webEngine.checkEmailOsint(target, settings.dohProvider)
            OsintToolId.MAC_OUI -> deepEngine.lookupMacVendor(target)
            OsintToolId.HASH_TOOLKIT -> deepEngine.analyzeHashAndEncoding(target)
        }
    }

    suspend fun runFullDomainRecon(
        rawTarget: String,
        settings: AppSettings,
        mode: ScanMode = ScanMode.ACTIVE,
    ): OsintReport = coroutineScope {
        val start = System.currentTimeMillis()
        val host = TargetUtils.extractHost(rawTarget)
        require(host.isNotEmpty()) { "Please enter a valid domain or host for Recon." }

        val client = buildClient(settings.timeoutSeconds)
        val dnsEngine = DomainDnsEngine(client)
        val netEngine = NetworkReconEngine(appContext, client)
        val webEngine = WebIdentityEngine(client, dnsEngine)
        val deepEngine = DeepReconModulesEngine(client, dnsEngine)

        val ipDef = async { runCatching { netEngine.lookupIpGeoAsn(host) } }
        val dnsDef = async { runCatching { dnsEngine.lookupDnsRecords(host, settings.dohProvider, mode = mode) } }
        val whoisDef = async { runCatching { dnsEngine.lookupWhoisRdap(host) } }
        val emailDef = async { runCatching { dnsEngine.auditEmailSecurity(host, settings.dohProvider) } }
        val sslDef = async { runCatching { webEngine.inspectSslCertificate(host) } }
        val headersDef = async { runCatching { webEngine.inspectHttpHeaders(host) } }

        val bgpDef = if (mode == ScanMode.DEEP) async { runCatching { deepEngine.lookupBgpPrefixIntel(host) } } else null
        val dnssecDef = if (mode == ScanMode.DEEP) async { runCatching { deepEngine.inspectDnssecAndCaa(host, settings.dohProvider) } } else null
        val subDef = if (mode == ScanMode.DEEP) async { runCatching { dnsEngine.discoverSubdomains(host, ScanMode.DEEP) } } else null
        val waybackDef = if (mode == ScanMode.DEEP) async { runCatching { deepEngine.lookupWaybackUrls(host, ScanMode.DEEP) } } else null
        val techDef = if (mode == ScanMode.DEEP) async { runCatching { deepEngine.inspectTechStackAndCookies(host, ScanMode.DEEP) } } else null

        val reports = listOfNotNull(
            ipDef.await().getOrNull(),
            bgpDef?.await()?.getOrNull(),
            dnsDef.await().getOrNull(),
            dnssecDef?.await()?.getOrNull(),
            whoisDef.await().getOrNull(),
            subDef?.await()?.getOrNull(),
            waybackDef?.await()?.getOrNull(),
            sslDef.await().getOrNull(),
            headersDef.await().getOrNull(),
            techDef?.await()?.getOrNull(),
            emailDef.await().getOrNull(),
        )

        if (reports.isEmpty()) {
            throw IllegalStateException("Recon pipeline could not reach $host. Check target or network connection.")
        }

        val combinedSections = mutableListOf<ReportSection>()
        reports.forEach { report ->
            val firstSection = report.sections.firstOrNull()
            if (firstSection != null) {
                combinedSections += ReportSection(
                    title = "${report.toolTitle} — ${firstSection.title}",
                    entries = firstSection.entries.take(10),
                )
            }
        }

        val totalModules = if (mode == ScanMode.DEEP) 11 else 6
        val duration = System.currentTimeMillis() - start
        val title = if (mode == ScanMode.DEEP) "Deep Recon Pipeline" else "Full Passive Recon"
        val raw = buildReportText(title.uppercase(), host, duration, combinedSections)
        OsintReport(
            toolId = OsintToolId.DNS_LOOKUP,
            toolTitle = title,
            target = host,
            timestampMillis = System.currentTimeMillis(),
            durationMs = duration,
            summary = "Aggregated ${reports.size}/$totalModules modules for $host (${mode.labelEn}) in ${duration}ms.",
            badges = listOf(
                StatusBadge("${reports.size}/$totalModules Modules", EntrySeverity.GOOD),
                StatusBadge(mode.labelEn, EntrySeverity.INFO),
                StatusBadge("${duration}ms", EntrySeverity.INFO),
            ),
            sections = combinedSections,
            rawText = raw,
        )
    }

    fun findToolByCommand(cmd: String): OsintToolId? {
        return when (cmd.lowercase()) {
            "dns", "dig", "nslookup", "host" -> OsintToolId.DNS_LOOKUP
            "whois", "rdap" -> OsintToolId.WHOIS_RDAP
            "subdomains", "subdomain", "sublist3r", "crt" -> OsintToolId.SUBDOMAIN_CT
            "dnssec", "caa" -> OsintToolId.DNSSEC_POSTURE
            "emailsec", "spf", "dmarc" -> OsintToolId.EMAIL_SEC
            "ipinfo", "geoip" -> OsintToolId.IP_GEO_ASN
            "bgp", "asn", "prefix" -> OsintToolId.BGP_PREFIX
            "ports", "portscan", "probe", "nmap" -> OsintToolId.PORT_PROBE
            "ping", "rdns", "ptr" -> OsintToolId.HOST_PING
            "myip" -> OsintToolId.MY_IP
            "headers", "http", "curl" -> OsintToolId.HTTP_HEADERS
            "ssl", "tls", "cert", "openssl" -> OsintToolId.SSL_INSPECTOR
            "techstack", "whatweb", "cookies" -> OsintToolId.TECH_STACK
            "webmeta", "robots", "meta" -> OsintToolId.WEB_METADATA
            "wayback", "archive", "cdx" -> OsintToolId.WAYBACK_ARCHIVE
            "user", "username", "sherlock" -> OsintToolId.USERNAME_CHECK
            "email", "gravatar" -> OsintToolId.EMAIL_OSINT
            "mac", "oui" -> OsintToolId.MAC_OUI
            "hash", "hashid", "base64", "encode", "decode" -> OsintToolId.HASH_TOOLKIT
            else -> OsintToolCatalog.tools.firstOrNull { it.cliCommand.equals(cmd, ignoreCase = true) }?.id
        }
    }
}
