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

internal class AmassJob(val id: Long, val title: String) {
  var log by mutableStateOf("")
  var status by mutableStateOf("Running")
  var running by mutableStateOf(true)
  val hits = mutableStateListOf<AmassHit>()
  @Volatile var process: Process? = null
  @Volatile var cancelled = false
}

/** Runs keep going when the screen is left; names are saved as they arrive, so Stop loses nothing. */
internal object AmassJobs {
  val list = mutableStateListOf<AmassJob>()
  var current by mutableStateOf<AmassJob?>(null)
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

  fun stop(job: AmassJob) {
    job.cancelled = true
    job.process?.destroy()
  }

  /** A saved run: the first line is the command, the rest are amass's JSON lines. */
  fun load(file: File): AmassJob {
    val lines = file.readLines()
    return AmassJob(file.nameWithoutExtension.toLongOrNull() ?: 0, lines.firstOrNull().orEmpty()).also { job ->
      job.hits.addAll(lines.drop(1).mapNotNull { parseAmassHit(it) })
      job.status = "Saved"
      job.running = false
    }
  }

  fun start(app: Context, title: String, command: List<String>) {
    val job = AmassJob(System.currentTimeMillis(), title)
    list.add(0, job)
    current = job
    scope.launch {
      try {
        val code = withContext(Dispatchers.IO) {
          val env = ShellEnv.build(app, native = true)
          val home = File(app.filesDir, "home")
          val jsonOut = File(File(app.filesDir, "amass-runs").apply { mkdirs() }, "${job.id}.out.jsonl")
          val fullCommand = command + listOf("-json", jsonOut.path, "-nocolor")
          val builder = ProcessBuilder(fullCommand).redirectErrorStream(true).directory(home)
          builder.environment().clear()
          env.forEach { builder.environment()[it.substringBefore('=')] = it.substringAfter('=') }
          val saved = File(File(app.filesDir, "amass-runs").apply { mkdirs() }, "${job.id}.jsonl")
          saved.writeText(title.replace('\n', ' ') + "\n")
          val p = builder.start()
          job.process = p
          if (job.cancelled) p.destroy()
          p.outputStream.close()
          // amass -json writes one object per line as it finds names, so poll the file while the process runs.
          var readSoFar = 0L
          runCatching {
            val reader = Thread {
              p.inputStream.bufferedReader().forEachLine { line ->
                if (line.isNotBlank()) job.log = (job.log + line + "\n").takeLast(60000)
              }
            }
            reader.start()
            while (p.isAlive || readSoFar < (jsonOut.takeIf { it.exists() }?.length() ?: 0L)) {
              if (!p.isAlive && readSoFar >= (jsonOut.takeIf { it.exists() }?.length() ?: 0L)) break
              if (jsonOut.exists()) {
                val text = jsonOut.readText()
                if (text.length.toLong() > readSoFar) {
                  val fresh = text.substring(readSoFar.toInt())
                  readSoFar = text.length.toLong()
                  fresh.lines().forEach { raw ->
                    val hit = parseAmassHit(raw)
                    if (hit != null) {
                      saved.appendText(raw.trim() + "\n")
                      job.hits.add(hit)
                    }
                  }
                }
              }
              if (!p.isAlive) break
              Thread.sleep(400)
            }
            reader.join(2000)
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
