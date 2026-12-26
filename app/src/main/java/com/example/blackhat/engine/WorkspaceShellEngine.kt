package com.example.blackhat.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class WorkspaceShellEngine(private val context: Context) {

    val rootWorkspace: File = File(context.filesDir, "blackhatl_home").apply {
        if (!exists()) mkdirs()
    }

    private var currentDir: File = rootWorkspace

    fun promptPath(): String {
        val rel = currentDir.absolutePath.removePrefix(rootWorkspace.absolutePath)
        return if (rel.isEmpty()) "~" else "~$rel"
    }

    fun listWorkspaceFiles(): List<String> =
        currentDir.listFiles()?.map { if (it.isDirectory) "${it.name}/" else it.name }?.sorted() ?: emptyList()

    fun saveTextToFile(relativePath: String, content: String, append: Boolean): File {
        val target = resolveSafePath(relativePath)
        target.parentFile?.mkdirs()
        if (append && target.exists()) {
            target.appendText("\n$content")
        } else {
            target.writeText(content)
        }
        return target
    }

    fun isShellBuiltin(cmd: String): Boolean = cmd in setOf(
        "pwd", "ls", "ll", "cd", "mkdir", "touch", "cat", "head", "tail", "wc", "rm",
        "echo", "neofetch", "sysinfo", "uname", "id", "whoami", "date", "uptime",
        "df", "free", "env", "ip", "ifconfig", "getprop", "pkg", "apt", "which",
        "base64", "hex",
    )

    suspend fun executeBuiltin(parts: List<String>): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val cmd = parts.firstOrNull()?.lowercase(Locale.US).orEmpty()
        val args = parts.drop(1)

        when (cmd) {
            "pwd" -> true to currentDir.absolutePath.replace(rootWorkspace.absolutePath, "/home/blackhatl")
            "ls", "ll" -> {
                val showHidden = args.any { it.contains("a") }
                val targetDir = args.firstOrNull { !it.startsWith("-") }?.let { resolveSafePath(it) } ?: currentDir
                if (!targetDir.exists()) return@withContext false to "ls: cannot access '${args.firstOrNull()}': No such file or directory"
                val files = targetDir.listFiles()?.filter { showHidden || !it.name.startsWith(".") }?.sortedBy { it.name.lowercase() }.orEmpty()
                if (files.isEmpty()) {
                    true to "(empty workspace directory)"
                } else {
                    val fmt = SimpleDateFormat("MMM dd HH:mm", Locale.US)
                    val out = files.joinToString("\n") { f ->
                        val type = if (f.isDirectory) "drwxr-xr-x" else "-rw-r--r--"
                        val size = if (f.isDirectory) "<DIR>" else "${f.length()}B"
                        val ts = fmt.format(Date(f.lastModified()))
                        val name = if (f.isDirectory) "${f.name}/" else f.name
                        "$type  $size\t$ts  $name"
                    }
                    true to out
                }
            }
            "cd" -> {
                val dest = args.firstOrNull()
                if (dest.isNullOrBlank() || dest == "~") {
                    currentDir = rootWorkspace
                    true to "Directory: ${promptPath()}"
                } else {
                    val resolved = resolveSafePath(dest)
                    if (resolved.exists() && resolved.isDirectory) {
                        currentDir = resolved
                        true to "Directory: ${promptPath()}"
                    } else {
                        false to "cd: $dest: No such directory"
                    }
                }
            }
            "mkdir" -> {
                val name = args.firstOrNull { !it.startsWith("-") } ?: return@withContext false to "usage: mkdir <dir>"
                val dir = resolveSafePath(name)
                if (dir.mkdirs() || dir.exists()) true to "Created directory ${dir.name}/"
                else false to "mkdir: failed to create $name"
            }
            "touch" -> {
                val name = args.firstOrNull() ?: return@withContext false to "usage: touch <file>"
                val f = resolveSafePath(name)
                f.parentFile?.mkdirs()
                if (!f.exists()) f.createNewFile()
                true to "Touched ${f.name}"
            }
            "cat" -> {
                val name = args.firstOrNull() ?: return@withContext false to "usage: cat <file>"
                val f = resolveSafePath(name)
                if (!f.exists() || f.isDirectory) false to "cat: $name: No such file"
                else true to f.readText().take(25_000)
            }
            "head" -> {
                val name = args.lastOrNull() ?: return@withContext false to "usage: head <file>"
                val f = resolveSafePath(name)
                if (!f.exists() || f.isDirectory) false to "head: $name: No such file"
                else true to f.readLines().take(20).joinToString("\n")
            }
            "tail" -> {
                val name = args.lastOrNull() ?: return@withContext false to "usage: tail <file>"
                val f = resolveSafePath(name)
                if (!f.exists() || f.isDirectory) false to "tail: $name: No such file"
                else true to f.readLines().takeLast(20).joinToString("\n")
            }
            "wc" -> {
                val name = args.lastOrNull() ?: return@withContext false to "usage: wc <file>"
                val f = resolveSafePath(name)
                if (!f.exists() || f.isDirectory) false to "wc: $name: No such file"
                else {
                    val lines = f.readLines()
                    val words = lines.sumOf { it.trim().split(Regex("\\s+")).count { w -> w.isNotEmpty() } }
                    true to "  ${lines.size} lines  $words words  ${f.length()} bytes  ${f.name}"
                }
            }
            "rm" -> {
                val name = args.lastOrNull { !it.startsWith("-") } ?: return@withContext false to "usage: rm <file>"
                val f = resolveSafePath(name)
                if (!f.exists()) false to "rm: $name: No such file or directory"
                else if (f.canonicalPath == rootWorkspace.canonicalPath) false to "rm: cannot remove root workspace"
                else {
                    val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
                    if (ok) true to "Removed ${f.name}" else false to "rm: failed to remove $name"
                }
            }
            "echo" -> true to args.joinToString(" ")
            "whoami" -> true to "blackhatl-analyst"
            "id" -> true to "uid=${android.os.Process.myUid()}(blackhatl) gid=osint(sa4c) context=sandbox"
            "date" -> true to SimpleDateFormat("EEE MMM dd HH:mm:ss z yyyy", Locale.US).format(Date())
            "neofetch", "sysinfo" -> true to buildNeofetchBanner()
            "pkg", "apt" -> true to buildPkgList()
            "which" -> {
                val q = args.firstOrNull().orEmpty()
                if (q.isEmpty()) false to "usage: which <command>"
                else true to "/usr/local/blackhatl/bin/$q"
            }
            "base64" -> {
                val decode = args.firstOrNull() == "-d"
                val text = (if (decode) args.drop(1) else args.filterNot { it == "-e" }).joinToString(" ")
                if (text.isEmpty()) return@withContext false to "usage: base64 [-d] <text>"
                if (decode) {
                    runCatching {
                        val decoded = String(android.util.Base64.decode(text, android.util.Base64.DEFAULT), Charsets.UTF_8)
                        true to decoded
                    }.getOrElse { false to "base64: invalid input" }
                } else {
                    true to android.util.Base64.encodeToString(text.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
                }
            }
            "hex" -> {
                val decode = args.firstOrNull() == "-d"
                val text = (if (decode) args.drop(1) else args.filterNot { it == "-e" }).joinToString(" ")
                if (text.isEmpty()) return@withContext false to "usage: hex [-d] <text>"
                if (decode) {
                    runCatching {
                        val clean = text.replace(" ", "")
                        val bytes = clean.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                        true to String(bytes, Charsets.UTF_8)
                    }.getOrElse { false to "hex: invalid hex input" }
                } else {
                    true to text.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }
                }
            }
            "uname", "uptime", "df", "free", "env", "ip", "ifconfig", "getprop" -> {
                runAndroidToyboxCommand(cmd, args)
            }
            else -> false to "Unknown builtin: $cmd"
        }
    }

    private fun resolveSafePath(input: String): File {
        val candidate = if (input.startsWith("/")) {
            File(rootWorkspace, input.trimStart('/'))
        } else {
            File(currentDir, input)
        }.canonicalFile
        val rootCanonical = rootWorkspace.canonicalPath
        return if (candidate.path.startsWith(rootCanonical)) candidate else rootWorkspace
    }

    private fun runAndroidToyboxCommand(cmd: String, args: List<String>): Pair<Boolean, String> {
        val safeCommand = when (cmd) {
            "uname" -> listOf("uname", *(args.ifEmpty { listOf("-a") }).toTypedArray())
            "uptime" -> listOf("uptime")
            "df" -> listOf("df", "-h")
            "free" -> listOf("free", "-m")
            "env" -> listOf("env")
            "ip" -> listOf("ip", *(args.ifEmpty { listOf("addr") }).toTypedArray())
            "ifconfig" -> listOf("ip", "addr")
            "getprop" -> if (args.isNotEmpty()) listOf("getprop", args.first()) else listOf("getprop", "ro.build.version.release")
            else -> return false to "Unsupported command"
        }
        return runCatching {
            val proc = ProcessBuilder(safeCommand)
                .redirectErrorStream(true)
                .start()
            val completed = proc.waitFor(3, TimeUnit.SECONDS)
            if (!completed) {
                proc.destroyForcibly()
                return@runCatching false to "$cmd: timed out"
            }
            val output = proc.inputStream.bufferedReader().readText().trim()
            if (output.isEmpty()) true to "(no output)" else true to output.take(12_000)
        }.getOrElse { err ->
            false to "$cmd: unavailable in current Android sandbox (${err.message})"
        }
    }

    private fun buildNeofetchBanner(): String {
        val rt = Runtime.getRuntime()
        val maxMb = rt.maxMemory() / (1024 * 1024)
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
        val kernel = System.getProperty("os.version") ?: "Linux"
        val arch = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        val transport = detectTransport()
        val fileCount = rootWorkspace.listFiles()?.size ?: 0

        return buildString {
            appendLine("   ____  _            _    _   _       _   _     ")
            appendLine("  | __ )| | __ _  ___| | _| | | | __ _| |_| |    ")
            appendLine("  |  _ \\| |/ _` |/ __| |/ / |_| |/ _` | __| |    ")
            appendLine("  | |_) | | (_| | (__|   <|  _  | (_| | |_| |___ ")
            appendLine("  |____/|_|\\__,_|\\___|_|\\_\\_| |_|\\__,_|\\__|_____|")
            appendLine("  ───────────────────────────────────────────────")
            appendLine("  OS       : BlackHatL OSINT Shell (Android ${Build.VERSION.RELEASE})")
            appendLine("  Device   : ${Build.MANUFACTURER} ${Build.MODEL} ($arch)")
            appendLine("  Kernel   : $kernel")
            appendLine("  Network  : $transport")
            appendLine("  JVM Mem  : ${usedMb}MB / ${maxMb}MB")
            appendLine("  Modules  : 19 Live OSINT Engines + Deep Recon")
            appendLine("  Workspace: ~/ ($fileCount item(s))")
        }
    }

    private fun buildPkgList(): String = """
        BlackHatL Installed Recon & Shell Packages (100% Live):
          [dns/dig/nslookup]  DoH DNS Record Inspector (A..DS)
          [whois/rdap]        Live RDAP Registration Lookup
          [subdomains/crt]    crt.sh + HackerTarget CT Enumeration
          [dnssec]            DNSKEY / DS / CAA Validator
          [emailsec]          SPF / DMARC / MX Posture Audit
          [ipinfo/geoip]      GeoIP & ASN Intelligence
          [bgp/asn]           RIPEstat BGP Prefix & Routing Intel
          [ports/nmap]        Async 28-Port Service Reachability
          [ping/rdns]         TCP RTT & Reverse DNS Telemetry
          [myip]              Public IP & Active Link Inspector
          [headers/curl]      HTTP Security Headers & Grade
          [ssl/openssl]       X.509 & TLS Handshake Inspector
          [techstack/whatweb] CDN, Framework, Cookie & Sitemap Audit
          [webmeta/robots]    HTML Meta, robots.txt & security.txt
          [wayback]           Internet Archive Wayback CDX Recon
          [user/sherlock]     Username Footprint across 10 Sites
          [email]             Email MX & Gravatar OSINT
          [mac]               IEEE OUI Hardware Vendor Lookup
          [hash/base64/hex]   Crypto Hash & Encoding Lab
          [shell]             ls, cd, cat, head, tail, wc, rm, | grep, > save, neofetch
    """.trimIndent()

    private fun detectTransport(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "Unknown"
        val active = cm.activeNetwork ?: return "Offline"
        val caps = cm.getNetworkCapabilities(active) ?: return "Connected"
        return buildList {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) add("Wi-Fi")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) add("Cellular")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) add("VPN")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) add("Ethernet")
        }.joinToString(" + ").ifEmpty { "Online" }
    }
}
