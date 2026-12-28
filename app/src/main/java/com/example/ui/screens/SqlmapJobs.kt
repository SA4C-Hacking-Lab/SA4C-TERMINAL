package com.example.ui.screens

import android.content.Context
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

internal class SqlmapJob(val id: Long, val title: String) {
  var log by mutableStateOf("")
  var running by mutableStateOf(true)
  var status by mutableStateOf("Running")
  @Volatile var process: Process? = null
  @Volatile var cancelled = false
}

/** Runs live here (native only — sqlmap needs no Android root), so a scan keeps going when the screen is left. */
internal object SqlmapJobs {
  val list = mutableStateListOf<SqlmapJob>()
  var result by mutableStateOf<SqlmapScan?>(null)
  var current by mutableStateOf<SqlmapJob?>(null)
  private var opened by mutableStateOf("")
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
  val output: String get() = current?.log ?: opened

  fun open(scan: SqlmapScan?, text: String) {
    result = scan
    current = null
    opened = text
  }

  fun stop(job: SqlmapJob) {
    job.cancelled = true
    job.process?.destroy()
  }

  fun start(app: Context, id: Long, title: String, command: List<String>) {
    val job = SqlmapJob(id, title)
    list.add(0, job)
    current = job
    scope.launch {
      try {
        val code = withContext(Dispatchers.IO) {
          val env = ShellEnv.build(app, native = true)
          val builder = ProcessBuilder(command).redirectErrorStream(true).directory(File(app.filesDir, "home"))
          builder.environment().clear()
          env.forEach { builder.environment()[it.substringBefore('=')] = it.substringAfter('=') }
          builder.environment()["PYTHONUNBUFFERED"] = "1"
          val p = builder.start()
          job.process = p
          if (job.cancelled) p.destroy()
          p.outputStream.close()
          runCatching { p.inputStream.bufferedReader().forEachLine { line -> job.log = (job.log + line + "\n").takeLast(60000) } }
          p.waitFor()
        }
        result = runCatching { parseSqlmap(job.title, job.log) }.getOrNull() ?: result
        job.status = if (job.cancelled) "Cancelled" else if (code == 0) "Done" else "Failed ($code)"
      } catch (e: Exception) {
        job.log += "\n" + e.message
        job.status = "Failed"
      } finally {
        job.running = false
        job.process = null
      }
    }
  }
}
