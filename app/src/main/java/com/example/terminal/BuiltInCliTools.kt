package com.example.terminal

import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import com.example.model.TerminalLineKind
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLConnection
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

object BuiltInCliTools {

  private val httpClient =
    OkHttpClient.Builder()
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .followRedirects(true)
      .build()

  @Volatile private var activeHttpServer: ServerSocket? = null

  internal fun resolveDownloadTarget(workDir: File, requestedPath: String): File? {
    if (requestedPath.isBlank()) return null
    return runCatching {
      val root = workDir.canonicalFile
      val requested = File(requestedPath)
      val target = (if (requested.isAbsolute) requested else File(root, requestedPath)).canonicalFile
      val rootPrefix = root.path.trimEnd(File.separatorChar) + File.separator
      if (target == root || !target.path.startsWith(rootPrefix)) null else target
    }.getOrNull()
  }

  suspend fun runCurl(args: List<String>, workDir: File): List<Pair<String, TerminalLineKind>> =
    withContext(Dispatchers.IO) {
      if (args.isEmpty() || args.contains("-h") || args.contains("--help")) {
        return@withContext listOf(
          "Usage: curl [-I] [-o file] <url>" to TerminalLineKind.INFO,
          "  -I          Fetch HTTP headers only" to TerminalLineKind.OUTPUT,
          "  -o <file>   Write response body to file" to TerminalLineKind.OUTPUT,
        )
      }
      val headOnly = args.contains("-I") || args.contains("--head")
      val outIndex = args.indexOf("-o")
      val outFileName = if (outIndex != -1) args.getOrNull(outIndex + 1) else null
      val rawUrl =
        args.firstOrNull { !it.startsWith("-") && it != outFileName }
          ?: return@withContext listOf("curl: missing URL" to TerminalLineKind.ERROR)
      val url =
        if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) rawUrl else "https://$rawUrl"

      try {
        val builder = Request.Builder().url(url).header("User-Agent", "SA4C-TERMINAL-curl/8.11")
        if (headOnly) builder.head() else builder.get()
        httpClient.newCall(builder.build()).execute().use { resp ->
          val lines = mutableListOf<Pair<String, TerminalLineKind>>()
          lines.add("HTTP/${resp.protocol} ${resp.code} ${resp.message}" to TerminalLineKind.SUCCESS)
          if (headOnly) {
            resp.headers.forEach { (k, v) -> lines.add("$k: $v" to TerminalLineKind.INFO) }
          } else {
            val bodyBytes = resp.body?.bytes() ?: ByteArray(0)
            if (outFileName != null) {
              val dest = resolveDownloadTarget(workDir, outFileName)
              if (dest == null) {
                lines.add("curl: refusing output path outside the working directory" to TerminalLineKind.ERROR)
                return@use lines
              }
              dest.parentFile?.mkdirs()
              // Re-check after creating parents so a pre-existing symlink cannot redirect the write.
              val verifiedDest = resolveDownloadTarget(workDir, outFileName)
              if (verifiedDest == null) {
                lines.add("curl: refusing output path outside the working directory" to TerminalLineKind.ERROR)
                return@use lines
              }
              verifiedDest.writeBytes(bodyBytes)
              lines.add("Saved ${bodyBytes.size} bytes to ${verifiedDest.name}" to TerminalLineKind.SUCCESS)
            } else {
              val text = String(bodyBytes)
              text.lines().take(80).forEach { lines.add(it to TerminalLineKind.OUTPUT) }
              if (text.lines().size > 80) {
                lines.add("... (${text.lines().size - 80} more lines truncated)" to TerminalLineKind.WARNING)
              }
            }
          }
          lines
        }
      } catch (e: Exception) {
        listOf("curl: (${e.javaClass.simpleName}) ${e.message}" to TerminalLineKind.ERROR)
      }
    }

  fun fetchUrlSync(url: String): String {
    val fullUrl = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
    val req = Request.Builder().url(fullUrl).header("User-Agent", "SA4C-Script/1.0").build()
    httpClient.newCall(req).execute().use { resp ->
      return resp.body?.string() ?: ""
    }
  }

  suspend fun runDig(args: List<String>): List<Pair<String, TerminalLineKind>> =
    withContext(Dispatchers.IO) {
      val host = args.firstOrNull { !it.startsWith("-") && !it.startsWith("@") }
        ?: return@withContext listOf("Usage: dig <domain> | nslookup <domain>" to TerminalLineKind.INFO)
      try {
        val start = System.currentTimeMillis()
        val addrs = InetAddress.getAllByName(host)
        val ms = System.currentTimeMillis() - start
        buildList {
          add("; <<>> SA4C DiG 9.20 <<>> $host" to TerminalLineKind.BANNER)
          add(";; ANSWER SECTION:" to TerminalLineKind.INFO)
          addrs.forEach { addr ->
            val recType = if (addr.hostAddress?.contains(":") == true) "AAAA" else "A"
            add("${host.padEnd(28)} IN  ${recType.padEnd(6)} ${addr.hostAddress}" to TerminalLineKind.SUCCESS)
          }
          add(";; Canonical: ${addrs.firstOrNull()?.canonicalHostName ?: host} (${ms}ms)" to TerminalLineKind.OUTPUT)
        }
      } catch (e: Exception) {
        listOf("DNS resolution failed for '$host': ${e.message}" to TerminalLineKind.ERROR)
      }
    }

  suspend fun runWhois(args: List<String>): List<Pair<String, TerminalLineKind>> =
    withContext(Dispatchers.IO) {
      val domain = args.firstOrNull { !it.startsWith("-") }
        ?: return@withContext listOf("Usage: whois <domain>" to TerminalLineKind.INFO)
      try {
        val rawIana = queryWhoisServer("whois.iana.org", domain)
        val referLine = rawIana.lines().firstOrNull { it.startsWith("refer:", ignoreCase = true) }
        val referHost = referLine?.substringAfter(":")?.trim()
        val finalText =
          if (!referHost.isNullOrBlank()) queryWhoisServer(referHost, domain) else rawIana
        finalText.lines().filter { it.isNotBlank() }.take(45).map { it to TerminalLineKind.OUTPUT }
      } catch (e: Exception) {
        listOf("whois error: ${e.message}" to TerminalLineKind.ERROR)
      }
    }

  private fun queryWhoisServer(server: String, query: String): String {
    Socket().use { sock ->
      sock.soTimeout = 5000
      sock.connect(InetSocketAddress(server, 43), 4000)
      sock.getOutputStream().write("$query\r\n".toByteArray())
      sock.getOutputStream().flush()
      return sock.getInputStream().bufferedReader().readText()
    }
  }

  fun runJohnCracker(args: List<String>, workDir: File): List<Pair<String, TerminalLineKind>> {
    val hashArg = args.firstOrNull { !it.startsWith("-") }
      ?: return listOf(
        "Usage: john <hex_hash_or_file> [wordlist_file]" to TerminalLineKind.INFO,
        "Cracks MD5/SHA-256 hashes locally using built-in + custom wordlists." to TerminalLineKind.OUTPUT,
      )
    val hashFile = File(workDir, hashArg)
    val rawTargets =
      if (hashFile.exists() && hashFile.isFile) hashFile.readLines().map { it.trim() }.filter { it.isNotEmpty() }
      else listOf(hashArg.trim())

    val wlArg = args.drop(1).firstOrNull { !it.startsWith("-") }
    val customWords =
      wlArg?.let { File(workDir, it) }?.takeIf { it.exists() }?.readLines() ?: emptyList()
    val defaultWords =
      listOf(
        "123456", "password", "admin", "root", "kali", "toor", "sa4c", "letmein",
        "qwerty", "welcome", "12345678", "secret", "test", "hello", "pass123",
      )
    val words = (customWords + defaultWords).distinct()

    val md5 = MessageDigest.getInstance("MD5")
    val sha256 = MessageDigest.getInstance("SHA-256")
    val out = mutableListOf<Pair<String, TerminalLineKind>>()
    out.add("SA4C John-the-Ripper Local Auditor (${words.size} candidates)" to TerminalLineKind.INFO)

    var cracked = 0
    for (entry in rawTargets) {
      val hasLabel = entry.contains(":")
      val label = if (hasLabel) entry.substringBefore(":").trim() else null
      val targetHash = (if (hasLabel) entry.substringAfterLast(":") else entry).trim().lowercase()
      var found: String? = null
      for (word in words) {
        val bytes = word.toByteArray()
        val m = md5.digest(bytes).joinToString("") { "%02x".format(it) }
        val s = sha256.digest(bytes).joinToString("") { "%02x".format(it) }
        if (m == targetHash || s == targetHash) {
          found = word
          break
        }
      }
      if (found != null) {
        cracked++
        val prefix = if (label != null) "$label ($targetHash)" else targetHash
        out.add("[CRACKED] $prefix -> $found" to TerminalLineKind.SUCCESS)
      } else {
        out.add("[UNRESOLVED] $entry" to TerminalLineKind.WARNING)
      }
    }
    out.add("Session completed: $cracked/${rawTargets.size} hash(es) recovered." to TerminalLineKind.INFO)
    return out
  }

  internal fun resolveHttpTarget(rootDir: File, requestPath: String): File? {
    return runCatching {
      val root = rootDir.canonicalFile
      val decodedPath = java.net.URI(requestPath.substringBefore('?')).path.removePrefix("/")
      val target = if (decodedPath.isBlank()) root else File(root, decodedPath).canonicalFile
      val rootPrefix = root.path.trimEnd(File.separatorChar) + File.separator
      if (target == root || target.path.startsWith(rootPrefix)) target else null
    }.getOrNull()
  }

  fun startHttpServer(port: Int, rootDir: File, onLog: (String) -> Unit): ServerSocket {
    stopHttpServer()
    val server = ServerSocket(port)
    activeHttpServer = server
    Thread {
      while (!server.isClosed) {
        try {
          val client = server.accept()
          Thread {
            client.use { sock ->
              val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
              val reqLine = reader.readLine() ?: return@Thread
              val rawPath = reqLine.split(" ").getOrNull(1) ?: "/"
              val cleanRel = rawPath.substringBefore("?").trimStart('/')
              val target = resolveHttpTarget(rootDir, rawPath)
              val out = sock.getOutputStream()
              if (target == null || !target.exists()) {
                val body = "<h1>404 Not Found - SA4C HTTP Server</h1>".toByteArray()
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                out.write(body)
              } else if (target.isDirectory) {
                val listing =
                  (target.listFiles() ?: emptyArray())
                    .sortedBy { it.name.lowercase() }
                    .joinToString("") { f ->
                      val slash = if (f.isDirectory) "/" else ""
                      "<li><a href=\"/$cleanRel/${f.name}$slash\">${f.name}$slash</a></li>"
                    }
                val html = "<html><body><h2>SA4C-TERMINAL Index: /$cleanRel</h2><ul>$listing</ul></body></html>".toByteArray()
                out.write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${html.size}\r\n\r\n".toByteArray())
                out.write(html)
              } else {
                val mime = URLConnection.guessContentTypeFromName(target.name) ?: "application/octet-stream"
                val bytes = target.readBytes()
                out.write("HTTP/1.1 200 OK\r\nContent-Type: $mime\r\nContent-Length: ${bytes.size}\r\n\r\n".toByteArray())
                out.write(bytes)
              }
              out.flush()
              onLog("[HTTP] $reqLine")
            }
          }.start()
        } catch (_: Exception) {
          break
        }
      }
    }.start()
    return server
  }

  fun stopHttpServer() {
    try {
      activeHttpServer?.close()
    } catch (_: Exception) {
    }
    activeHttpServer = null
  }

  suspend fun runNmap(args: List<String>): List<Pair<String, TerminalLineKind>> =
    coroutineScope {
      val host = args.firstOrNull { !it.startsWith("-") }
      if (host.isNullOrBlank()) {
        return@coroutineScope listOf(
          "Usage: nmap <host> [-p 22,80,443]" to TerminalLineKind.INFO,
          "Scans common TCP ports asynchronously using native sockets." to TerminalLineKind.OUTPUT,
        )
      }
      val pIdx = args.indexOf("-p")
      val ports =
        if (pIdx != -1 && args.getOrNull(pIdx + 1) != null) {
          args[pIdx + 1].split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..65535 }
        } else {
          listOf(21, 22, 23, 25, 53, 80, 110, 143, 443, 445, 3306, 3389, 5432, 5900, 5901, 6379, 8080, 8443)
        }

      val results =
        ports
          .map { port ->
            async(Dispatchers.IO) {
              val start = System.currentTimeMillis()
              try {
                Socket().use { socket ->
                  socket.connect(InetSocketAddress(host, port), 550)
                  val ms = System.currentTimeMillis() - start
                  Triple(port, true, ms)
                }
              } catch (_: Exception) {
                Triple(port, false, 0L)
              }
            }
          }
          .awaitAll()

      val openPorts = results.filter { it.second }
      val lines = mutableListOf<Pair<String, TerminalLineKind>>()
      lines.add("Starting SA4C Nmap 7.95 TCP Connect Scan on $host" to TerminalLineKind.BANNER)
      lines.add("PORT      STATE   SERVICE         LATENCY" to TerminalLineKind.INFO)
      if (openPorts.isEmpty()) {
        lines.add("All ${ports.size} scanned TCP ports are closed or filtered." to TerminalLineKind.WARNING)
      } else {
        openPorts.forEach { (port, _, ms) ->
          val svc = commonPortName(port)
          lines.add("${"$port/tcp".padEnd(10)}open    ${svc.padEnd(16)}${ms}ms" to TerminalLineKind.SUCCESS)
        }
      }
      lines.add("Nmap done: 1 IP target scanned (${openPorts.size} open ports)" to TerminalLineKind.INFO)
      lines
    }

  suspend fun runSshProbe(args: List<String>): List<Pair<String, TerminalLineKind>> =
    withContext(Dispatchers.IO) {
      val target = args.firstOrNull { !it.startsWith("-") }
        ?: return@withContext listOf("Usage: ssh user@host [-p port]" to TerminalLineKind.INFO)
      val hostPart = target.substringAfter("@").substringBefore(":")
      val pIdx = args.indexOf("-p")
      val port = if (pIdx != -1) args.getOrNull(pIdx + 1)?.toIntOrNull() ?: 22 else 22
      try {
        Socket().use { socket ->
          socket.soTimeout = 2000
          socket.connect(InetSocketAddress(hostPart, port), 2000)
          val banner = socket.getInputStream().bufferedReader().readLine() ?: "SSH endpoint reachable"
          listOf(
            "Connected to $hostPart:$port" to TerminalLineKind.SUCCESS,
            "Remote banner: $banner" to TerminalLineKind.INFO,
          )
        }
      } catch (e: Exception) {
        listOf("ssh: connect to host $hostPart port $port: ${e.message}" to TerminalLineKind.ERROR)
      }
    }

  fun runSqlite(args: List<String>, workDir: File): List<Pair<String, TerminalLineKind>> {
    if (args.size < 2) {
      return listOf("Usage: sqlite3 <dbfile> \"<SQL query>\"" to TerminalLineKind.INFO)
    }
    val dbFile = File(workDir, args[0])
    val sql = args.drop(1).joinToString(" ")
    return try {
      val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
      db.use {
        val trimmed = sql.trim()
        if (trimmed.startsWith("select", ignoreCase = true) || trimmed.startsWith("pragma", ignoreCase = true)) {
          val cursor = it.rawQuery(trimmed, null)
          cursor.use { c ->
            val cols = c.columnNames
            val out = mutableListOf<Pair<String, TerminalLineKind>>()
            out.add(cols.joinToString(" | ") to TerminalLineKind.INFO)
            while (c.moveToNext()) {
              val row = (0 until c.columnCount).joinToString(" | ") { idx -> c.getString(idx) ?: "NULL" }
              out.add(row to TerminalLineKind.OUTPUT)
            }
            out
          }
        } else {
          it.execSQL(trimmed)
          listOf("SQLite executed successfully on ${dbFile.name}" to TerminalLineKind.SUCCESS)
        }
      }
    } catch (e: Exception) {
      listOf("sqlite3 error: ${e.message}" to TerminalLineKind.ERROR)
    }
  }

  fun runJq(args: List<String>, workDir: File): List<Pair<String, TerminalLineKind>> {
    if (args.isEmpty()) return listOf("Usage: jq <file.json>" to TerminalLineKind.INFO)
    val file = File(workDir, args.last())
    if (!file.exists()) return listOf("jq: error: Could not open ${file.name}" to TerminalLineKind.ERROR)
    return try {
      val raw = file.readText().trim()
      val formatted =
        if (raw.startsWith("[")) JSONArray(raw).toString(2)
        else JSONObject(raw).toString(2)
      formatted.lines().map { it to TerminalLineKind.OUTPUT }
    } catch (e: Exception) {
      listOf("jq parse error: ${e.message}" to TerminalLineKind.ERROR)
    }
  }

  fun runZip(args: List<String>, workDir: File): List<Pair<String, TerminalLineKind>> {
    if (args.size < 2) return listOf("Usage: zip <archive.zip> <file1> [file2...]" to TerminalLineKind.INFO)
    val archive = File(workDir, args[0])
    val targets = args.drop(1).map { File(workDir, it) }.filter { it.exists() }
    if (targets.isEmpty()) return listOf("zip: no valid input files found" to TerminalLineKind.ERROR)
    return try {
      ZipOutputStream(FileOutputStream(archive)).use { zos ->
        targets.forEach { file ->
          zos.putNextEntry(ZipEntry(file.name))
          FileInputStream(file).use { it.copyTo(zos) }
          zos.closeEntry()
        }
      }
      listOf("Created ${archive.name} (${targets.size} entries)" to TerminalLineKind.SUCCESS)
    } catch (e: Exception) {
      listOf("zip error: ${e.message}" to TerminalLineKind.ERROR)
    }
  }

  fun runUnzip(args: List<String>, workDir: File): List<Pair<String, TerminalLineKind>> {
    val archive = args.firstOrNull()?.let { File(workDir, it) }
    if (archive == null || !archive.exists()) return listOf("Usage: unzip <archive.zip>" to TerminalLineKind.INFO)
    return try {
      var count = 0
      ZipInputStream(FileInputStream(archive)).use { zis ->
        var entry = zis.nextEntry
        while (entry != null) {
          val outFile = File(workDir, entry.name).canonicalFile
          if (outFile.canonicalPath.startsWith(workDir.canonicalPath)) {
            if (entry.isDirectory) outFile.mkdirs()
            else {
              outFile.parentFile?.mkdirs()
              FileOutputStream(outFile).use { zis.copyTo(it) }
              count++
            }
          }
          zis.closeEntry()
          entry = zis.nextEntry
        }
      }
      listOf("Extracted $count file(s) from ${archive.name}" to TerminalLineKind.SUCCESS)
    } catch (e: Exception) {
      listOf("unzip error: ${e.message}" to TerminalLineKind.ERROR)
    }
  }

  fun runHash(algo: String, args: List<String>, workDir: File): List<Pair<String, TerminalLineKind>> {
    val fileName = args.firstOrNull() ?: return listOf("Usage: ${algo.lowercase()}sum <file>" to TerminalLineKind.INFO)
    val file = File(workDir, fileName)
    if (!file.exists()) return listOf("File not found: $fileName" to TerminalLineKind.ERROR)
    val digest = MessageDigest.getInstance(algo).digest(file.readBytes())
    val hex = digest.joinToString("") { "%02x".format(it) }
    return listOf("$hex  $fileName" to TerminalLineKind.OUTPUT)
  }

  fun runBase64(args: List<String>, workDir: File): List<Pair<String, TerminalLineKind>> {
    val decode = args.contains("-d") || args.contains("--decode")
    val target = args.firstOrNull { !it.startsWith("-") }
      ?: return listOf("Usage: base64 [-d] <text_or_file>" to TerminalLineKind.INFO)
    val file = File(workDir, target)
    val inputBytes = if (file.exists() && file.isFile) file.readBytes() else target.toByteArray()
    return try {
      val result =
        if (decode) String(Base64.decode(inputBytes, Base64.DEFAULT))
        else Base64.encodeToString(inputBytes, Base64.NO_WRAP)
      listOf(result to TerminalLineKind.OUTPUT)
    } catch (e: Exception) {
      listOf("base64 error: ${e.message}" to TerminalLineKind.ERROR)
    }
  }

  fun openTcpSocket(host: String, port: Int): Socket {
    val sock = Socket()
    sock.soTimeout = 0
    sock.connect(InetSocketAddress(host, port), 4000)
    return sock
  }

  private fun commonPortName(port: Int): String =
    when (port) {
      21 -> "ftp"
      22 -> "ssh"
      23 -> "telnet"
      25 -> "smtp"
      53 -> "domain"
      80 -> "http"
      110 -> "pop3"
      143 -> "imap"
      443 -> "https"
      445 -> "microsoft-ds"
      3306 -> "mysql"
      3389 -> "ms-wbt-server"
      5432 -> "postgresql"
      5900, 5901 -> "vnc"
      6379 -> "redis"
      8080 -> "http-proxy"
      8443 -> "https-alt"
      else -> "unknown"
    }
}
