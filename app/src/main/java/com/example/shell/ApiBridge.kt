package com.example.shell

import java.io.File

/** What the Termux-style API commands can do on the device. Implemented by the Android layer. */
interface ApiBackend {
  fun clipboardGet(): String

  fun clipboardSet(text: String)

  fun toast(text: String)

  fun vibrate(ms: Int)

  fun batteryJson(): String

  fun notify(title: String, text: String)

  fun open(target: String): Boolean

  fun previewHtml(target: String): Boolean = false

  fun wakeLock(on: Boolean)

  fun setupStorage()

  fun info(): String

  fun apps(args: String): String = "error: not available\n"

  fun shizuku(command: String): String = "error: not available\n"

  fun admin(action: String): String = "error: not available\n"

  fun torch(on: Boolean): Boolean = false

  fun share(text: String) {}
}

/**
 * File based request/response bridge between shell scripts (inside or outside proot, same app UID)
 * and the app. A script drops `<id>.req` into [dir]; the bridge answers with `<id>.resp`. Only the
 * app's own processes can reach [dir], so no network port or token is needed.
 */
class ApiBridge(private val dir: File, private val backend: ApiBackend, private val pollMs: Long = 200) {

  @Volatile private var running = false
  private var thread: Thread? = null

  fun start() {
    if (running) return
    dir.mkdirs()
    running = true
    thread =
      Thread({
          while (running) {
            try {
              dir.listFiles { f -> f.name.endsWith(".req") }?.forEach { handle(it) }
            } catch (_: Exception) {}
            try {
              Thread.sleep(pollMs)
            } catch (_: InterruptedException) {
              return@Thread
            }
          }
        }, "sa4c-api-bridge")
        .apply {
          isDaemon = true
          start()
        }
  }

  fun stop() {
    running = false
    thread?.interrupt()
  }

  private fun handle(req: File) {
    val id = req.name.removeSuffix(".req")
    val line = try { req.readText().trimEnd('\n', '\r') } catch (_: Exception) { "" }
    req.delete()
    val out = try { dispatch(line) } catch (e: Exception) { "error: ${e.message}\n" }
    val tmp = File(dir, "$id.tmp")
    tmp.writeText(out)
    tmp.renameTo(File(dir, "$id.resp"))
  }

  fun dispatch(line: String): String {
    val cmd = line.substringBefore(' ')
    val arg = line.substringAfter(' ', "")
    return when (cmd) {
      "clipboard-get" -> backend.clipboardGet() + "\n"
      "clipboard-set" -> { backend.clipboardSet(unescape(arg)); "" }
      "toast" -> { backend.toast(unescape(arg)); "" }
      "vibrate" -> { backend.vibrate(arg.trim().toIntOrNull()?.coerceIn(10, 5000) ?: 300); "" }
      "battery" -> backend.batteryJson() + "\n"
      "notify" -> { backend.notify(unescape(arg.substringBefore('\u001f')), unescape(arg.substringAfter('\u001f', ""))); "" }
      "open" -> if (backend.open(unescape(arg))) "" else "error: cannot open\n"
      "preview-html" -> if (backend.previewHtml(unescape(arg))) "OK\n" else "error: HTML preview rejected. The file must exist inside ~ (not phone storage), end in .html and be under 2 MB.\n"
      "wake-lock" -> { backend.wakeLock(true); "" }
      "wake-unlock" -> { backend.wakeLock(false); "" }
      "storage-setup" -> { backend.setupStorage(); "Requesting storage permission on the phone screen...\n" }
      "apps" -> backend.apps(arg)
      "shizuku" -> backend.shizuku(arg.replace('\u001e', '\n'))
      "admin" -> backend.admin(arg)
      "info" -> backend.info() + "\n"
      "torch" -> if (backend.torch(arg.trim() == "on")) "" else "error: no flashlight\n"
      "share" -> { backend.share(unescape(arg)); "" }
      else -> "error: unknown command '$cmd'\n"
    }
  }

  /** Request lines are single-line: the client script turns newlines into 0x1E (record separator). */
  private fun unescape(s: String): String = s.replace('\u001e', '\n')
}
