package com.example.shell

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class AndroidApiBackend(
  private val ctx: Context,
  private val onWakeLock: (Boolean) -> Unit,
  private val onSetupStorage: () -> Unit,
) : ApiBackend {

  private val main = Handler(Looper.getMainLooper())

  private fun <T> onMain(default: T, block: () -> T): T {
    if (Looper.myLooper() == Looper.getMainLooper()) return block()
    val ref = AtomicReference(default)
    val latch = CountDownLatch(1)
    main.post {
      try {
        ref.set(block())
      } finally {
        latch.countDown()
      }
    }
    latch.await(3, TimeUnit.SECONDS)
    return ref.get()
  }

  override fun clipboardGet(): String =
    onMain("") {
      val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
      cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString() ?: ""
    }

  override fun clipboardSet(text: String) {
    onMain(Unit) {
      val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
      cm.setPrimaryClip(ClipData.newPlainText("SA4C", text))
    }
  }

  override fun toast(text: String) {
    main.post { Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show() }
  }

  @Suppress("DEPRECATION")
  override fun vibrate(ms: Int) {
    val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      v.vibrate(VibrationEffect.createOneShot(ms.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
    } else {
      v.vibrate(ms.toLong())
    }
  }

  override fun batteryJson(): String {
    val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val plugged = i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
    val temp = (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
    val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
    val st =
      when (status) {
        BatteryManager.BATTERY_STATUS_CHARGING -> "CHARGING"
        BatteryManager.BATTERY_STATUS_FULL -> "FULL"
        BatteryManager.BATTERY_STATUS_DISCHARGING -> "DISCHARGING"
        else -> "UNKNOWN"
      }
    return "{\"percentage\": $pct, \"status\": \"$st\", \"plugged\": ${plugged != 0}, \"temperature\": $temp}"
  }

  override fun notify(title: String, text: String) {
    val channel = "sa4c_api"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
      nm.createNotificationChannel(
        android.app.NotificationChannel(channel, "Shell notifications", android.app.NotificationManager.IMPORTANCE_DEFAULT)
      )
    }
    val n =
      NotificationCompat.Builder(ctx, channel)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(title.ifBlank { "SA4C-TERMINAL" })
        .setContentText(text)
        .setAutoCancel(true)
        .build()
    try {
      NotificationManagerCompat.from(ctx).notify((System.nanoTime() and 0x7fffffff).toInt(), n)
    } catch (_: SecurityException) {}
  }

  override fun open(target: String): Boolean =
    try {
      val uri = if (target.contains("://")) Uri.parse(target) else Uri.fromFile(java.io.File(target))
      val i = Intent(Intent.ACTION_VIEW).setData(uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      ctx.startActivity(i)
      true
    } catch (_: Exception) {
      false
    }

  override fun previewHtml(target: String): Boolean {
    val file = HtmlPreviewPolicy.resolve(ctx.filesDir, target) ?: return false
    return onMain(false) {
      val intent = Intent(ctx, HtmlPreviewActivity::class.java)
        .putExtra(HtmlPreviewActivity.EXTRA_FILE_PATH, file.absolutePath)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      ctx.startActivity(intent)
      true
    }
  }

  override fun wakeLock(on: Boolean) = onWakeLock(on)

  override fun torch(on: Boolean): Boolean =
    try {
      val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
      val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
      if (id != null) cm.setTorchMode(id, on)
      id != null
    } catch (_: Exception) {
      false
    }

  override fun share(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    onMain(Unit) { ctx.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
  }

  override fun setupStorage() = onSetupStorage()

  override fun apps(args: String): String = com.example.update.AppStore.command(ctx, args)

  override fun shizuku(command: String): String = com.example.update.Power.shizuku(command)

  override fun admin(action: String): String = com.example.update.Power.admin(ctx, action)

  override fun info(): String =
    "{\"device\": \"${Build.MANUFACTURER} ${Build.MODEL}\", \"android\": ${Build.VERSION.SDK_INT}, \"abi\": \"${Build.SUPPORTED_ABIS.firstOrNull()}\"}"
}
