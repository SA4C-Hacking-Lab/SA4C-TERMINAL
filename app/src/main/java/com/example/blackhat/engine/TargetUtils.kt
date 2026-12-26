package com.example.blackhat.engine

import java.security.MessageDigest
import java.util.Locale

object TargetUtils {
    private val IPV4_REGEX = Regex(
        """^((25[0-5]|2[0-4]\d|[01]?\d\d?)\.){3}(25[0-5]|2[0-4]\d|[01]?\d\d?)$"""
    )

    private val EMAIL_REGEX = Regex(
        """^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$"""
    )

    fun extractHost(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val withoutScheme = trimmed
            .removePrefix("https://")
            .removePrefix("http://")
        val hostPort = withoutScheme.substringBefore("/").substringBefore("?").substringBefore("#")
        // Handle IPv6 brackets if any, else strip :port
        return if (hostPort.startsWith("[")) {
            hostPort.substringAfter("[").substringBefore("]")
        } else {
            hostPort.substringBefore(":")
        }.lowercase(Locale.US).trim()
    }

    fun normalizeHttpsUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun isIpv4(input: String): Boolean = IPV4_REGEX.matches(input.trim())

    fun isLikelyIp(input: String): Boolean {
        val s = input.trim()
        return isIpv4(s) || (s.contains(":") && !s.contains(" "))
    }

    fun isValidEmail(input: String): Boolean = EMAIL_REGEX.matches(input.trim())

    fun cleanUsername(raw: String): String =
        raw.trim().removePrefix("@").replace(Regex("""[^A-Za-z0-9._-]"""), "")

    fun md5Hex(input: String): String = digestHex("MD5", input)

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString(":") { "%02X".format(it) }

    private fun digestHex(algo: String, input: String): String =
        MessageDigest.getInstance(algo)
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
