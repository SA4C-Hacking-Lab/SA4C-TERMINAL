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

internal class MetasploitJob(val id: Long, val title: String) {
  var log by mutableStateOf("")
  var running by mutableStateOf(true)
  var status by mutableStateOf("Running")
  @Volatile var process: Process? = null
  @Volatile var cancelled = false
}

/**
 * Runs msfconsole non-interactively against a resource script (`-r file.rc`), the same way
 * SqlmapJobs runs sqlmap: one process, one growing text log, parsed afterwards. msfconsole lives
 * inside the Kali proot, so the command goes through the native `kali` launcher rather than a
 * plain native binary — the launcher itself still runs natively, proot only takes over inside it.
 */
internal object MetasploitJobs {
  val list = mutableStateListOf<MetasploitJob>()
  var current by mutableStateOf<MetasploitJob?>(null)

  // Opened sessions persist on the target even after `exit -y` closes this console, so the app
  // remembers them across runs until the person clears the list — they are not tied to one job.
  val sessions = mutableStateListOf<MsfSession>()

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

  fun stop(job: MetasploitJob) {
    job.cancelled = true
    job.process?.destroy()
  }

  /** [kali] is the path to the native `kali` launcher script; [resource] is the msfconsole commands to run, one per line. */
  fun start(app: Context, title: String, kali: File, resource: String) {
    val job = MetasploitJob(System.currentTimeMillis(), title)
    list.add(0, job)
    current = job
    scope.launch {
      try {
        val code = withContext(Dispatchers.IO) {
          val home = File(app.filesDir, "home")
          // sa4c-distro only binds $HOME into the Kali rootfs (at /sa4c-home) and $SA4C_PREFIX
          // (at /sa4c-prefix) -- app.filesDir itself is NOT visible inside the chroot. The .rc file
          // must live under home/ and be referenced by its in-container path, or msfconsole can't
          // find it (every search/run then fails, regardless of the query).
          val rcDir = File(home, ".msf-runs").apply { mkdirs() }
          val rc = File(rcDir, "${job.id}.rc")
          rc.writeText(resource + "\n")
          val env = ShellEnv.build(app, native = true)
          val cmd = "msfconsole -q -r '/sa4c-home/.msf-runs/${job.id}.rc'"
          val builder = ProcessBuilder(kali.path, "sh", "-c", cmd).redirectErrorStream(true).directory(home)
          builder.environment().clear()
          env.forEach { builder.environment()[it.substringBefore('=')] = it.substringAfter('=') }
          val p = builder.start()
          job.process = p
          if (job.cancelled) p.destroy()
          p.outputStream.close()
          runCatching { p.inputStream.bufferedReader().forEachLine { line -> job.log = (job.log + line + "\n").takeLast(80000) } }
          val exit = p.waitFor()
          rc.delete()
          exit
        }
        sessions.addAll(parseMsfSessions(job.log).filter { s -> sessions.none { it.id == s.id } })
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
