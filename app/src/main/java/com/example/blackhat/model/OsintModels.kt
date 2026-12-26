package com.example.blackhat.model

enum class OsintCategory(
    val titleEn: String,
    val titleBn: String,
    val subtitleEn: String,
    val subtitleBn: String,
) {
    DOMAIN_DNS(
        titleEn = "Domain & DNS Intel",
        titleBn = "ডোমেইন ও ডিএনএস ইন্টেল",
        subtitleEn = "DNS, DNSSEC, WHOIS/RDAP, passive subdomains & email auth",
        subtitleBn = "ডিএনএস, DNSSEC, হু-ইজ/আরডিএপি, সাবডোমেইন ও ইমেইল অডিট",
    ),
    IP_NETWORK(
        titleEn = "IP, BGP & Network Recon",
        titleBn = "আইপি, BGP ও নেটওয়ার্ক রেকন",
        subtitleEn = "GeoIP, BGP/ASN prefixes, service ports & latency probes",
        subtitleBn = "জিও-আইপি, BGP/ASN প্রিফিক্স, সার্ভিস পোর্ট ও ল্যাটেন্সি যাচাই",
    ),
    WEB_SSL(
        titleEn = "Web, Tech & Archive",
        titleBn = "ওয়েব, টেক ও আর্কাইভ",
        subtitleEn = "Security headers, TLS certs, tech stack & Wayback history",
        subtitleBn = "সিকিউরিটি হেডার, TLS, টেক স্ট্যাক ও Wayback আর্কাইভ",
    ),
    IDENTITY_OSINT(
        titleEn = "Identity & Hardware OSINT",
        titleBn = "পরিচয় ও হার্ডওয়্যার ওসিন্ট",
        subtitleEn = "Username tracing, email Gravatar & MAC OUI vendor intel",
        subtitleBn = "ইউজারনেম, ইমেইল গ্র্যাভাটার ও MAC OUI ভেন্ডর অনুসন্ধান",
    ),
    CRYPTO_UTILS(
        titleEn = "Hash & Encoding Lab",
        titleBn = "হ্যাশ ও এনকোডিং ল্যাব",
        subtitleEn = "Digest generation, hash type identification & Base64/Hex",
        subtitleBn = "হ্যাশ জেনারেটর, হ্যাশ টাইপ আইডেন্টিফায়ার ও Base64/Hex",
    ),
}

enum class OsintToolId {
    DNS_LOOKUP,
    WHOIS_RDAP,
    SUBDOMAIN_CT,
    DNSSEC_POSTURE,
    EMAIL_SEC,
    IP_GEO_ASN,
    BGP_PREFIX,
    PORT_PROBE,
    HOST_PING,
    MY_IP,
    HTTP_HEADERS,
    SSL_INSPECTOR,
    TECH_STACK,
    WEB_METADATA,
    WAYBACK_ARCHIVE,
    USERNAME_CHECK,
    EMAIL_OSINT,
    MAC_OUI,
    HASH_TOOLKIT,
}

enum class ScanMode(
    val labelEn: String,
    val labelBn: String,
) {
    PASSIVE("Passive", "প্যাসিভ"),
    ACTIVE("Active", "অ্যাক্টিভ"),
    DEEP("Deep Scan", "ডিপ স্ক্যান"),
}

data class OsintToolMeta(
    val id: OsintToolId,
    val category: OsintCategory,
    val titleEn: String,
    val titleBn: String,
    val descEn: String,
    val descBn: String,
    val cliCommand: String,
    val targetPlaceholderEn: String,
    val targetPlaceholderBn: String,
    val defaultSampleTarget: String,
    val requiresTarget: Boolean = true,
    val supportsScanModes: Boolean = true,
)

enum class EntrySeverity {
    INFO,
    GOOD,
    WARN,
    ALERT,
}

data class StatusBadge(
    val label: String,
    val severity: EntrySeverity,
)

data class ReportEntry(
    val key: String,
    val value: String,
    val severity: EntrySeverity = EntrySeverity.INFO,
    val actionUrl: String? = null,
)

data class ReportSection(
    val title: String,
    val entries: List<ReportEntry>,
)

data class OsintReport(
    val toolId: OsintToolId,
    val toolTitle: String,
    val target: String,
    val timestampMillis: Long,
    val durationMs: Long,
    val summary: String,
    val badges: List<StatusBadge>,
    val sections: List<ReportSection>,
    val rawText: String,
)

sealed interface OsintExecutionState {
    data object Idle : OsintExecutionState
    data class Running(val toolTitle: String, val target: String, val progressText: String) : OsintExecutionState
    data class Success(val report: OsintReport) : OsintExecutionState
    data class Error(val toolTitle: String, val target: String, val message: String) : OsintExecutionState
}

enum class TerminalLineType {
    BANNER,
    COMMAND,
    INFO,
    SUCCESS,
    WARN,
    ERROR,
    OUTPUT,
}

data class TerminalLine(
    val id: Long,
    val timestamp: String,
    val type: TerminalLineType,
    val text: String,
)

enum class DohProvider(val label: String, val endpoint: String) {
    CLOUDFLARE("Cloudflare (1.1.1.1)", "https://cloudflare-dns.com/dns-query"),
    GOOGLE("Google (8.8.8.8)", "https://dns.google/resolve"),
}

enum class AppThemeMode(val titleEn: String, val titleBn: String) {
    CYBER_DARK("Cyber Dark", "সাইবার ডার্ক"),
    TACTICAL_LIGHT("Tactical Light", "ট্যাকটিক্যাল লাইট"),
    SYSTEM("System Default", "সিস্টেম ডিফল্ট"),
}

enum class AppLanguage(val label: String) {
    EN("English"),
    BN("বাংলা"),
}

data class AppSettings(
    val dohProvider: DohProvider = DohProvider.CLOUDFLARE,
    val timeoutSeconds: Int = 10,
    val themeMode: AppThemeMode = AppThemeMode.CYBER_DARK,
    val language: AppLanguage = AppLanguage.BN,
)
