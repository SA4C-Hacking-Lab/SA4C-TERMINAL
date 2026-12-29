package com.example.ui.screens

import android.content.Context
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.example.shell.ShellEnv
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class KaliJob(val id: Long, val title: String) {
  var log by mutableStateOf("")
  var running by mutableStateOf(true)
  var status by mutableStateOf("Running")
  @Volatile var process: Process? = null
  @Volatile var cancelled = false
}

/**
 * One shared runner for any Kali-proot text tool driven by a single shell command and a growing
 * log (tshark, ettercap -T) — the same shape as AircrackJobs/MetasploitJobs, factored out so a
 * third and fourth tool don't duplicate it. [group] keeps each tool's job list separate from the
 * others while still sharing the runner.
 */
internal object KaliJobs {
  private val groups = mutableMapOf<String, Pair<SnapshotStateList<KaliJob>, MutableState<KaliJob?>>>()
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

  fun listFor(group: String) = groups.getOrPut(group) { mutableStateListOf<KaliJob>() to mutableStateOf<KaliJob?>(null) }.first
  fun currentFor(group: String) = groups.getOrPut(group) { mutableStateListOf<KaliJob>() to mutableStateOf<KaliJob?>(null) }.second

  fun stop(job: KaliJob) {
    job.cancelled = true
    job.process?.destroy()
  }

  /** [stdin], if given, is written and closed right away so a tool's interactive prompt never hangs a non-interactive run. */
  fun start(app: Context, group: String, title: String, kali: File, shellCommand: String, stdin: String? = null) {
    val (list, current) = groups.getOrPut(group) { mutableStateListOf<KaliJob>() to mutableStateOf<KaliJob?>(null) }
    val job = KaliJob(System.currentTimeMillis(), title)
    list.add(0, job)
    current.value = job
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
          runCatching { p.inputStream.bufferedReader().forEachLine { line -> job.log = (job.log + line + "\n").takeLast(100000) } }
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
