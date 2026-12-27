package com.example.update

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import rikka.shizuku.Shizuku

/** Commands through Shizuku (adb level) and the optional device admin. */
object Power {
  fun shizukuReady(): Boolean = runCatching {
    Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
  }.getOrDefault(false)

  private fun process(command: String): Process {
    val method = Shizuku::class.java.getDeclaredMethod(
      "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
    method.isAccessible = true
    return method.invoke(null, arrayOf("sh", "-c", "$command 2>&1"), null, null) as Process
  }

  /** The bridge waits 10 s, so the command is stopped after 8 s. */
  fun shizuku(command: String): String {
    if (command.isBlank()) return "usage: sa-shizuku <command>\n"
    if (!shizukuReady()) return "error: start Shizuku and allow SA4C in Permission Center\n"
    return runCatching {
      val running = process(command)
      val out = StringBuffer()
      val reader = thread { runCatching { running.inputStream.bufferedReader().forEachLine { out.appendLine(it) } } }
      reader.join(TimeUnit.SECONDS.toMillis(8))
      if (reader.isAlive) out.appendLine("(stopped after 8 seconds)")
      running.destroy()
      out.toString()
    }.getOrElse { "error: ${it.message}\n" }
  }

  /** Silent self-update when Shizuku is allowed. */
  fun install(apk: File): Boolean = runCatching {
    if (!shizukuReady()) return@runCatching false
    val running = process("pm install -r -S ${apk.length()}")
    running.outputStream.use { out -> apk.inputStream().use { it.copyTo(out) } }
    running.inputStream.bufferedReader().readText()
    running.waitFor() == 0
  }.getOrDefault(false)

  private fun component(context: Context) = ComponentName(context, SpaceAdmin::class.java)

  private fun manager(context: Context) =
    context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager

  fun requestAdmin(context: Context) {
    context.startActivity(
      Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component(context))
        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Lets the sa-admin command lock the screen.")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  }

  fun removeAdmin(context: Context) = manager(context).removeActiveAdmin(component(context))

  fun admin(context: Context, raw: String): String {
    val args = raw.trim().split(" ")
    val dpm = manager(context)
    val admin = component(context)
    val active = dpm.isAdminActive(admin)
    fun needsAdmin() = "error: run 'sa-admin on' first and confirm on the phone screen\n"
    fun denied(e: Exception) = "error: this phone's Android version refuses this without full device-owner status (${e.javaClass.simpleName})\n"
    return when (args[0]) {
      "status" -> buildString {
        append(if (active) "Device admin: on\n" else "Device admin: off\n")
        if (active) append(if (dpm.getCameraDisabled(admin)) "Camera: disabled\n" else "Camera: enabled\n")
      }
      "on" -> { requestAdmin(context); "Confirm on the phone screen.\n" }
      "off" -> { removeAdmin(context); "Device admin turned off.\n" }
      "lock" -> if (!active) needsAdmin() else { dpm.lockNow(); "" }
      "require-pin" -> {
        if (!active) return needsAdmin()
        val length = args.getOrNull(1)?.toIntOrNull()
        if (length == null || length !in 4..16) return "usage: sa-admin require-pin <4-16>\n"
        runCatching {
          @Suppress("DEPRECATION") dpm.setPasswordQuality(admin, DevicePolicyManager.PASSWORD_QUALITY_NUMERIC)
          @Suppress("DEPRECATION") dpm.setPasswordMinimumLength(admin, length)
        }.fold({ "A PIN of at least $length digits is now required. Set it in Android's lock-screen settings if not set yet.\n" }, ::denied)
      }
      "clear-password-policy" -> {
        if (!active) return needsAdmin()
        runCatching {
          @Suppress("DEPRECATION") dpm.setPasswordQuality(admin, DevicePolicyManager.PASSWORD_QUALITY_UNSPECIFIED)
        }.fold({ "Lock-screen requirement removed.\n" }, ::denied)
      }
      "camera" -> {
        if (!active) return needsAdmin()
        val on = when (args.getOrNull(1)) { "off" -> true; "on" -> false; else -> return "usage: sa-admin camera on|off\n" }
        runCatching { dpm.setCameraDisabled(admin, on) }
          .fold({ "Camera ${if (on) "disabled" else "enabled"}.\n" }, ::denied)
      }
      "protect" -> {
        if (!active) return needsAdmin()
        val pkg = args.getOrNull(1) ?: return "usage: sa-admin protect <package.name>\n"
        runCatching { dpm.setUninstallBlocked(admin, pkg, true) }
          .fold({ "$pkg can no longer be uninstalled.\n" },
            { "error: this phone only allows uninstall-blocking for a full device owner, not a regular admin app\n" })
      }
      "unprotect" -> {
        if (!active) return needsAdmin()
        val pkg = args.getOrNull(1) ?: return "usage: sa-admin unprotect <package.name>\n"
        runCatching { dpm.setUninstallBlocked(admin, pkg, false) }
          .fold({ "$pkg can be uninstalled again.\n" }, ::denied)
      }
      "encrypt-status" -> when (dpm.storageEncryptionStatus) {
        DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE, DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER -> "Storage is encrypted.\n"
        DevicePolicyManager.ENCRYPTION_STATUS_ACTIVATING -> "Encryption is in progress.\n"
        DevicePolicyManager.ENCRYPTION_STATUS_UNSUPPORTED -> "This phone does not support admin-requested encryption (it may already be encrypted by default).\n"
        else -> "Storage is not encrypted.\n"
      }
      "encrypt" -> {
        if (!active) return needsAdmin()
        runCatching { @Suppress("DEPRECATION") dpm.setStorageEncryption(admin, true) }
          .fold({ "Requested. Most modern phones are already encrypted by default; check with sa-admin encrypt-status.\n" }, ::denied)
      }
      else -> "usage: sa-admin status|on|off|lock|require-pin N|clear-password-policy|camera on|off|protect PKG|unprotect PKG|encrypt|encrypt-status\n"
    }
  }
}
