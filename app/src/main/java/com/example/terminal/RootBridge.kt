package com.example.terminal

import android.os.Build
import com.example.data.OneShotShellProcessRunner
import android.os.SystemClock
import com.example.model.TerminalLineKind
import java.io.File
import java.util.concurrent.TimeUnit

object RootBridge {

  private val suPaths =
    listOf(
      "/system/bin/su",
      "/system/xbin/su",
      "/sbin/su",
      "/su/bin/su",
      "/vendor/bin/su",
      "/debug_ramdisk/su",
      "/data/local/su",
      "/data/local/bin/su",
    )

  private fun waitForProcess(proc: Process, timeout: Long, unit: TimeUnit): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      return proc.waitFor(timeout, unit)
    }
    val startElapsedRealtime = SystemClock.elapsedRealtime()
    val timeoutMillis = unit.toMillis(timeout)
    while (!ProcessTimeoutPolicy.hasTimedOut(
        startElapsedRealtimeMs = startElapsedRealtime,
        nowElapsedRealtimeMs = SystemClock.elapsedRealtime(),
        timeoutMillis = timeoutMillis,
      )
    ) {
      val exited =
        try {
          proc.exitValue()
          true
        } catch (_: IllegalThreadStateException) {
          false
        }
      if (exited) return true
      Thread.sleep(25L)
    }
    return false
  }

  private fun forceStopProcess(proc: Process) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      proc.destroyForcibly()
    } else {
      proc.destroy()
    }
  }

  fun findSuBinary(): String? {
    val direct = suPaths.firstOrNull { path ->
      try {
        val f = File(path)
        f.exists() && f.canExecute()
      } catch (_: Exception) {
        false
      }
    }
    if (direct != null) return direct
    return try {
      val proc = ProcessBuilder("/system/bin/sh", "-c", "command -v su").start()
      val finished = waitForProcess(proc, 1500, TimeUnit.MILLISECONDS)
      if (!finished) {
        forceStopProcess(proc)
        return null
      }
      val out = proc.inputStream.bufferedReader().readText().trim()
      if (proc.exitValue() == 0 && out.isNotBlank()) out else null
    } catch (_: Exception) {
      null
    }
  }

  /**
   * A su executable is only a candidate. Root is confirmed only when an authorized
   * su session successfully reports effective UID 0. The probe is repeated on demand;
   * authorization is never cached as permanent.
   */
  fun probeRootAccess(timeoutSeconds: Long = 5): RootAccessResult {
    val suBin = findSuBinary()
      ?: return RootAccessResult(RootAccessStatus.SU_NOT_FOUND, "No su executable was detected.")

    return try {
      val proc = ProcessBuilder(suBin, "-c", "id -u")
        .redirectErrorStream(true)
        .start()
      val finished = waitForProcess(proc, timeoutSeconds, TimeUnit.SECONDS)
      if (!finished) {
        forceStopProcess(proc)
        return RootAccessResult(RootAccessStatus.TIMED_OUT, "Root authorization probe timed out.")
      }
      val output = proc.inputStream.bufferedReader().use { it.readText() }.trim()
      RootAccessEvaluator.evaluate(
        suFound = true,
        timedOut = false,
        exitCode = proc.exitValue(),
        output = output,
      )
    } catch (e: Exception) {
      RootAccessResult(RootAccessStatus.ERROR, e.message ?: "Root probe failed.")
    }
  }

  /** True only after an authorized su process confirms effective UID 0. */
  fun isDeviceRooted(): Boolean = probeRootAccess().status == RootAccessStatus.ROOT_CONFIRMED

  fun runRootCommand(command: String, workDir: File): Pair<Boolean, List<Pair<String, TerminalLineKind>>> {
    val authorization = probeRootAccess()
    if (!RootCommandAuthorizationPolicy.isAuthorized(authorization)) {
      return false to listOf(
        ("Root command blocked: fresh superuser authorization was not confirmed (" +
          authorization.status + ").") to TerminalLineKind.WARNING
      )
    }

    val suBin = findSuBinary()
      ?: return false to listOf(
        "Root binary (su) is no longer available — command was not executed." to TerminalLineKind.WARNING
      )
    return try {
      val result = OneShotShellProcessRunner.run(
        command = listOf(suBin, "-c", command),
        workDir = workDir,
        environment = System.getenv(),
        timeoutMillis = 12_000L,
      )
      val out = result.output.lineSequence().filter { it.isNotEmpty() }.toList()
      if (result.timedOut) {
        return false to (out.map { it to TerminalLineKind.OUTPUT } + ("su command timed out after 12s" to TerminalLineKind.WARNING))
      }
      if (result.outputTruncated) {
        return false to (out.map { it to TerminalLineKind.OUTPUT } + ("su command output truncated at 1 MiB" to TerminalLineKind.WARNING))
      }
      val exitCode = result.exitCode ?: -1
      val ok = exitCode == 0
      val lines =
        if (out.isEmpty()) listOf("[root exit=$exitCode]" to if (ok) TerminalLineKind.SUCCESS else TerminalLineKind.ERROR)
        else out.map { it to if (ok) TerminalLineKind.OUTPUT else TerminalLineKind.WARNING }
      ok to lines
    } catch (e: Exception) {
      false to listOf("Root execution failed (${e.message}) — check Root authorization." to TerminalLineKind.WARNING)
    }
  }
}
