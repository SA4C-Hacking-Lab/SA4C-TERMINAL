package com.example.shell

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.io.File
import java.security.MessageDigest

/**
 * Lets Tasker / MacroDroid run a script from ~/.tasker. Off until the user runs `sa4c-tasker enable`,
 * which creates a random token that every request must carry.
 */
class RunScriptReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val dir = File(ShellEnv.filesDir(context), "home/.tasker")
    val script = permitted(dir, intent.getStringExtra("token"), intent.getStringExtra("script")) ?: return
    try {
      val pb = ProcessBuilder("/system/bin/sh", script.absolutePath)
      pb.environment().clear()
      ShellEnv.build(context).forEach { pb.environment()[it.substringBefore('=')] = it.substringAfter('=') }
      pb.redirectErrorStream(true).redirectOutput(File(dir, "last.log")).start()
    } catch (e: Exception) {
      android.util.Log.e("sa4c_tasker", "Script failed to start", e)
    }
  }

  companion object {
    /** The script to run, or null when the token or the name is not acceptable. */
    fun permitted(dir: File, token: String?, name: String?): File? {
      val expected = File(dir, "token").takeIf { it.isFile }?.readText()?.trim() ?: return null
      if (expected.length < 32 || token == null) return null
      if (!MessageDigest.isEqual(expected.toByteArray(), token.toByteArray())) return null
      if (name == null || !Regex("[A-Za-z0-9_-][A-Za-z0-9._-]*").matches(name) || name == "token") return null
      return File(dir, name).takeIf { it.isFile }
    }
  }
}
