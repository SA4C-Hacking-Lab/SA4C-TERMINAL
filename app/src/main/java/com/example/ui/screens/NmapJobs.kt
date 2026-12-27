package com.example.ui.screens

import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.shell.ShellEnv
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class NmapJob(val id: Long, val title: String, val root: Boolean) {
  var log by mutableStateOf("")
  var running by mutableStateOf(true)
  var status by mutableStateOf("Running")
  @Volatile var process: Process? = null
  @Volatile var cancelled = false
}

private fun shellQuote(a: String) = "'" + a.replace("'", "'\\''") + "'"

/** Scans live here, so several can run at once and they continue when the screen is left. */
internal object NmapJobs {
  val list = mutableStateListOf<NmapJob>()
  var result by mutableStateOf<NmapScan?>(null)
  var current by mutableStateOf<NmapJob?>(null)
  var combine by mutableStateOf(true)
  private var opened by mutableStateOf("")
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
  val output: String get() = current?.log ?: opened

  fun open(scan: NmapScan?, text: String) {
    result = scan
    current = null
    opened = text
  }

  private fun pidFile(context: Context, job: NmapJob) = File(context.cacheDir, "nmap-${job.id}.pid")

  fun stop(context: Context, job: NmapJob) {
    job.cancelled = true
    val pid = pidFile(context, job)
    if (job.root && pid.exists()) runCatching { ProcessBuilder("su", "-c", "kill " + pid.readText().trim().toInt()).start() }
    job.process?.destroy()
  }

  fun start(app: Context, id: Long, title: String, command: List<String>, root: Boolean, report: File?, xmlCopy: String) {
    val job = NmapJob(id, title, root)
    list.add(0, job)
    current = job
    if (!combine && report != null) result = null
    scope.launch {
      try {
        var scan: NmapScan? = null
        val code = withContext(Dispatchers.IO) {
          val env = ShellEnv.build(app, native = true)
          val full = if (!root) command else {
            val exports = env.joinToString(" ") { "export " + it.substringBefore('=') + "=" + shellQuote(it.substringAfter('=')) + ";" }
            val pid = pidFile(app, job).apply { writeText("") }
            listOf("su", "-c", exports + " echo $$ > " + shellQuote(pid.path) + "; cd \"$" + "HOME\"; exec " + command.joinToString(" ") { shellQuote(it) })
          }
          val builder = ProcessBuilder(full).redirectErrorStream(true).directory(File(app.filesDir, "home"))
          builder.environment().clear()
          env.forEach { builder.environment()[it.substringBefore('=')] = it.substringAfter('=') }
          builder.environment()["DEBIAN_FRONTEND"] = "noninteractive"
          val p = builder.start()
          job.process = p
          if (job.cancelled) p.destroy()
          p.outputStream.close()
          runCatching { p.inputStream.bufferedReader().forEachLine { line -> job.log = (job.log + line + "\n").takeLast(40000) } }
          val exit = p.waitFor()
          if (report != null && report.length() > 0L) {
            val text = report.readText()
            if (xmlCopy.isNotEmpty()) {
              val copy = File(xmlCopy).let { if (it.isAbsolute) it else File(File(app.filesDir, "home"), xmlCopy) }
              runCatching { copy.writeText(text) }.onFailure { job.log += "XML: " + it.message + "\n" }
            }
            scan = runCatching {
              parseNmap(text).also {
                val folder = File(app.filesDir, "nmap-scans").apply { mkdirs() }
                File(folder, "$id.xml").writeText(text)
                File(folder, "$id.txt").writeText(job.log)
              }
            }.getOrNull()
          }
          exit
        }
        scan?.let { new ->
          val old = result
          result = if (combine && old != null) mergeScans(listOf(old, new)) else new
        }
        job.status = if (job.cancelled) "Cancelled" else if (code == 0) "Done" else "Failed ($code)"
      } catch (e: Exception) {
        job.log += "\n" + e.message
        job.status = "Failed"
      } finally {
        report?.delete()
        pidFile(app, job).delete()
        job.running = false
        job.process = null
      }
    }
  }
}

private var printing: WebView? = null

internal fun escapeHtml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/** Opens Android's print dialog (which also saves PDF). Needs the activity's context. */
internal fun nmapPrint(context: Context, body: String) {
  val web = WebView(context)
  printing = web
  web.webViewClient = object : WebViewClient() {
    override fun onPageFinished(view: WebView, url: String?) {
      val manager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
      manager.print("Nmap", view.createPrintDocumentAdapter("Nmap"), PrintAttributes.Builder().build())
    }
  }
  web.loadDataWithBaseURL(null, "<html><head><meta charset=\"utf-8\"></head><body>$body</body></html>", "text/html", "utf-8", null)
}
