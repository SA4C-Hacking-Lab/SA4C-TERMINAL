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

internal class HydraJob(val id: Long, val title: String, val protocol: String) {
  var log by mutableStateOf("")
  var status by mutableStateOf("Running")
  var running by mutableStateOf(true)
  val hits = mutableStateListOf<HydraHit>()
  @Volatile var process: Process? = null
  @Volatile var cancelled = false
}

/** Runs keep going when the screen is left; found logins are saved as they arrive, so Stop loses nothing. */
internal object HydraJobs {
  val list = mutableStateListOf<HydraJob>()
  var current by mutableStateOf<HydraJob?>(null)
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

  fun stop(job: HydraJob) {
    job.cancelled = true
    job.process?.destroy()
  }

  /** A saved run: first line is "tool\ttitle" style header (protocol kept in the title), rest are hit lines. */
  fun load(file: File): HydraJob {
    val lines = file.readLines()
    val header = lines.firstOrNull().orEmpty()
    val protocol = header.substringBefore('\t', "")
    val title = header.substringAfter('\t', header)
    return HydraJob(file.nameWithoutExtension.toLongOrNull() ?: 0, title, protocol).also { job ->
      job.hits.addAll(lines.drop(1).mapNotNull { hydraHitFromLine(it) })
      job.status = "Saved"
      job.running = false
    }
  }

  fun start(app: Context, title: String, protocol: String, command: List<String>) {
    val job = HydraJob(System.currentTimeMillis(), title, protocol)
    list.add(0, job)
    current = job
    scope.launch {
      try {
        val code = withContext(Dispatchers.IO) {
          val env = ShellEnv.build(app, native = true)
          val builder = ProcessBuilder(command).redirectErrorStream(true).directory(File(app.filesDir, "home"))
          builder.environment().clear()
          env.forEach { builder.environment()[it.substringBefore('=')] = it.substringAfter('=') }
          val saved = File(File(app.filesDir, "hydra-runs").apply { mkdirs() }, "${job.id}.tsv")
          saved.writeText(protocol + "\t" + title.replace('\n', ' ').replace('\t', ' ') + "\n")
          val p = builder.start()
          job.process = p
          if (job.cancelled) p.destroy()
          p.outputStream.close()
          runCatching {
            p.inputStream.bufferedReader().forEachLine { raw ->
              val line = hydraClean(raw)
              val hit = parseHydraHit(line, "hydra", protocol)
              if (hit != null) {
                saved.appendText(hydraHitLine(hit) + "\n")
                job.hits.add(hit)
              }
              if (line.isNotBlank()) job.log = (job.log + line + "\n").takeLast(40000)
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
