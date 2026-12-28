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

internal class FfufJob(val id: Long, val title: String) {
  var log by mutableStateOf("")
  var progress by mutableStateOf("")
  var status by mutableStateOf("Running")
  var running by mutableStateOf(true)
  val hits = mutableStateListOf<FfufHit>()
  @Volatile var process: Process? = null
  @Volatile var cancelled = false
}

internal fun decodeBase64(text: String) = String(android.util.Base64.decode(text, android.util.Base64.DEFAULT))

/** Runs keep going when the screen is left; matches are saved as they arrive, so Stop loses nothing. */
internal object FfufJobs {
  val list = mutableStateListOf<FfufJob>()
  var current by mutableStateOf<FfufJob?>(null)
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

  fun stop(job: FfufJob) {
    job.cancelled = true
    job.process?.destroy()
  }

  /** A saved run: the first line is the command, the rest are ffuf's JSON lines. */
  fun load(file: File): FfufJob {
    val lines = file.readLines()
    return FfufJob(file.nameWithoutExtension.toLongOrNull() ?: 0, lines.firstOrNull().orEmpty()).also { job ->
      job.hits.addAll(lines.drop(1).mapNotNull { parseFfufHit(it, ::decodeBase64) })
      job.status = "Saved"
      job.running = false
    }
  }

  fun start(app: Context, title: String, command: List<String>) {
    val job = FfufJob(System.currentTimeMillis(), title)
    list.add(0, job)
    current = job
    scope.launch {
      try {
        val code = withContext(Dispatchers.IO) {
          val env = ShellEnv.build(app, native = true)
          val builder = ProcessBuilder(command).redirectErrorStream(true).directory(File(app.filesDir, "home"))
          builder.environment().clear()
          env.forEach { builder.environment()[it.substringBefore('=')] = it.substringAfter('=') }
          val saved = File(File(app.filesDir, "ffuf-runs").apply { mkdirs() }, "${job.id}.jsonl")
          saved.writeText(title.replace('\n', ' ') + "\n")
          val p = builder.start()
          job.process = p
          if (job.cancelled) p.destroy()
          p.outputStream.close()
          runCatching {
            p.inputStream.bufferedReader().forEachLine { raw ->
              val line = ffufClean(raw)
              val hit = parseFfufHit(line, ::decodeBase64)
              if (hit != null) {
                saved.appendText(line.substring(line.indexOf("{\"input\"")) + "\n")
                job.hits.add(hit)
                job.log = (job.log + "[${hit.status}] ${hit.input}  size=${hit.length} words=${hit.words}  ${hit.url}\n").takeLast(60000)
              } else if (":: Progress:" in line) job.progress = line.trim()
              else if (line.isNotBlank()) job.log = (job.log + line + "\n").takeLast(60000)
            }
          }
          p.waitFor()
        }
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
