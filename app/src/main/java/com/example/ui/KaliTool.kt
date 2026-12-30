package com.example.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.shell.ShellEnv
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The `kali` launcher is an app helper in files/sa4c/bin, not part of the native files/usr tree. */
fun kaliLauncher(context: Context): File = File(ShellEnv.filesDir(context), "sa4c/bin/kali")

/**
 * Asks inside Kali whether [command] exists. null = still checking.
 * Runs again when the screen is opened again or [recheck] changes.
 */
@Composable
fun rememberKaliHas(command: String, kaliReady: Boolean, recheck: Int = 0): Boolean? {
  val context = LocalContext.current.applicationContext
  var found by remember { mutableStateOf<Boolean?>(null) }
  LaunchedEffect(command, kaliReady, recheck) {
    found = null
    if (!kaliReady) return@LaunchedEffect
    found = withContext(Dispatchers.IO) {
      runCatching {
        val env = ShellEnv.build(context, native = true)
        val builder = ProcessBuilder(kaliLauncher(context).path, "sh", "-c", "command -v $command >/dev/null 2>&1")
          .redirectErrorStream(true)
        builder.environment().clear()
        env.forEach { builder.environment()[it.substringBefore('=')] = it.substringAfter('=') }
        val p = builder.start()
        p.outputStream.close()
        p.inputStream.use { it.readBytes() }
        p.waitFor() == 0
      }.getOrDefault(false)
    }
  }
  return found
}
