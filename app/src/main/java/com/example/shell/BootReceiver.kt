package com.example.shell

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.service.Sa4cSessionService
import java.io.File

/**
 * Runs the executable scripts in ~/.sa4c/boot after the phone starts (opt-in: nothing happens when
 * that folder does not exist). Like Termux:Boot.
 */
class BootReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
    val home = File(context.filesDir, "home")
    val scripts = File(home, ".sa4c/boot").listFiles { f -> f.isFile && f.canExecute() }?.sortedBy { it.name }
    if (scripts.isNullOrEmpty()) return
    try {
      Sa4cSessionService.start(context, scripts.size, false)
    } catch (_: Exception) {}
    val pending = goAsync()
    Thread {
        try {
          for (s in scripts) {
            val pb = ProcessBuilder("/system/bin/sh", s.absolutePath)
            pb.directory(home)
            pb.redirectErrorStream(true)
            pb.redirectOutput(File(home, ".sa4c/boot.log"))
            val env = pb.environment()
            ShellEnv.build(context).forEach { env[it.substringBefore('=')] = it.substringAfter('=') }
            pb.start() // keep running in background; not awaited
          }
        } catch (_: Exception) {
        } finally {
          pending.finish()
        }
      }
      .start()
  }
}
