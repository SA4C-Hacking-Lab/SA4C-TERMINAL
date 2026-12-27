package com.example.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.example.terminal.RootBridge
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/** Self-update from the latest published (not pre-release) GitHub release. */
object AppUpdater {
  private const val LATEST = "https://api.github.com/repos/SA4C-Hacking-Lab/SA4C-TERMINAL/releases/latest"

  /** Downloads a newer APK if one exists. Blocking: call off the main thread. */
  fun downloadIfNewer(context: Context): File? = runCatching {
    val release = JSONObject(open(LATEST).inputStream.bufferedReader().use { it.readText() })
    val version = Regex("-(\\d+)-\\d+$").find(release.getString("tag_name"))!!.groupValues[1].toLong()
    @Suppress("DEPRECATION")
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    @Suppress("DEPRECATION")
    val installed = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    if (version <= installed) return@runCatching null
    val assets = release.getJSONArray("assets")
    val asset = (0 until assets.length()).map { assets.getJSONObject(it) }
      .first { it.getString("name") == "SA4C-TERMINAL.apk" }
    val apk = File(context.cacheDir, "update-$version.apk")
    if (apk.length() != asset.getLong("size")) {
      val part = File(context.cacheDir, "update.part")
      open(asset.getString("browser_download_url")).inputStream.use { input ->
        part.outputStream().use { input.copyTo(it) }
      }
      check(part.length() == asset.getLong("size") && part.renameTo(apk))
    }
    apk
  }.getOrNull()

  private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
    connectTimeout = 15_000
    readTimeout = 30_000
    // Same fix as AppStore.open(): Android's default User-Agent gets a silent 403 from GitHub.
    setRequestProperty("User-Agent", "Mozilla/5.0 (compatible; SA4C-Terminal)")
    setRequestProperty("Accept", "application/vnd.github+json")
  }

  /** Silent install on rooted phones. Returns false when root is not available. */
  fun installWithRoot(apk: File): Boolean = runCatching {
    if (!RootBridge.isDeviceRooted()) return@runCatching false
    val process = ProcessBuilder("su", "-c", "pm install -r -S ${apk.length()}")
      .redirectErrorStream(true).start()
    process.outputStream.use { out -> apk.inputStream().use { it.copyTo(out) } }
    process.inputStream.bufferedReader().readText()
    process.waitFor() == 0
  }.getOrDefault(false)

  fun canInstall(context: Context): Boolean =
    Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

  fun openInstallPermission(context: Context) {
    if (Build.VERSION.SDK_INT < 26) return
    context.startActivity(
      Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
  }

  /** Android shows one confirmation for this install. */
  fun install(context: Context, apk: File, ownPackage: Boolean = true) {
    val installer = context.packageManager.packageInstaller
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
    if (ownPackage) params.setAppPackageName(context.packageName)
    val id = installer.createSession(params)
    installer.openSession(id).use { session ->
      session.openWrite("base.apk", 0, apk.length()).use { out ->
        apk.inputStream().use { it.copyTo(out) }
        session.fsync(out)
      }
      val flags = PendingIntent.FLAG_UPDATE_CURRENT or
        (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
      val status = PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java), flags)
      session.commit(status.intentSender)
    }
  }
}

class InstallReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
    if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) return
    @Suppress("DEPRECATION")
    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  }
}
