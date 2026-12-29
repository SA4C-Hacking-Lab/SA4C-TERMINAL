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

internal class AircrackJob(val id: Long, val title: String) {
  var log by mutableStateOf("")
  var running by mutableStateOf(true)
  var status by mutableStateOf("Running")
  @Volatile var process: Process? = null
  @Volatile var cancelled = false
}

/** Runs aircrack-ng inside the Kali proot via the native `kali` launcher, same shape as SqlmapJobs/MetasploitJobs. */
internal object AircrackJobs {
  val list = mutableStateListOf<AircrackJob>()
  var current by mutableStateOf<AircrackJob?>(null)
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

  fun stop(job: AircrackJob) {
    job.cancelled = true
    job.process?.destroy()
  }

  /** [stdin] (e.g. "1\n") is sent and closed right away, so a target-index prompt never hangs a non-interactive run. */
  fun start(app: Context, title: String, kali: File, shellCommand: String, stdin: String?) {
    val job = AircrackJob(System.currentTimeMillis(), title)
    list.add(0, job)
    current = job
    scope.launch {
      try {
        val code = withContext(Dispatchers.IO) {
          val env = ShellEnv.build(app, native = true)
          val builder = ProcessBuilder(kali.path, "sh", "-c", shellCommand).redirectErrorStream(true).directory(File(app.filesDir, "home"))
          builder.environment().clear()
          env.forEach { builder.environment()[it.substringBefore('=')] = it.substringAfter('=') }
          val p = builder.start()
          job.process = p
          if (job.cancelled) p.destroy()
          if (stdin != null) p.outputStream.write(stdin.toByteArray())
          p.outputStream.close()
          runCatching { p.inputStream.bufferedReader().forEachLine { line -> job.log = (job.log + line + "\n").takeLast(80000) } }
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
