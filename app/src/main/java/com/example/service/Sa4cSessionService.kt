package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R

class Sa4cSessionService : Service() {

  companion object {
    const val CHANNEL_ID = "sa4c_session_channel"
    const val NOTIFICATION_ID = 4041
    const val ACTION_START = "com.example.sa4c.ACTION_START_SERVICE"
    const val ACTION_STOP = "com.example.sa4c.ACTION_STOP_SERVICE"
    const val ACTION_EXIT = "com.example.sa4c.ACTION_EXIT_APP"
    const val EXTRA_SESSION_COUNT = "session_count"
    const val EXTRA_WAKE_LOCK = "wake_lock"

    fun start(context: Context, sessionCount: Int, wakeLock: Boolean) {
      val intent =
        Intent(context, Sa4cSessionService::class.java).apply {
          action = ACTION_START
          putExtra(EXTRA_SESSION_COUNT, sessionCount)
          putExtra(EXTRA_WAKE_LOCK, wakeLock)
        }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        context.startForegroundService(intent)
      } else {
        context.startService(intent)
      }
    }

    fun stop(context: Context) {
      val intent =
        Intent(context, Sa4cSessionService::class.java).apply { action = ACTION_STOP }
      context.startService(intent)
    }
  }

  private var wakeLock: PowerManager.WakeLock? = null
  private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_EXIT) {
      releaseWakeLock()
      stopForeground(STOP_FOREGROUND_REMOVE)
      stopSelf()
      android.os.Process.killProcess(android.os.Process.myPid())
      return START_NOT_STICKY
    }
    if (intent?.action == ACTION_STOP) {
      releaseWakeLock()
      stopForeground(STOP_FOREGROUND_REMOVE)
      stopSelf()
      return START_NOT_STICKY
    }

    val count = intent?.getIntExtra(EXTRA_SESSION_COUNT, 1) ?: 1
    val holdWakeLock = intent?.getBooleanExtra(EXTRA_WAKE_LOCK, true) ?: true

    createChannel()
    val notification = buildNotification(count, holdWakeLock)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
      )
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }

    if (holdWakeLock) {
      acquireWakeLock()
    } else {
      releaseWakeLock()
    }

    return START_STICKY
  }

  @Suppress("DEPRECATION")
  private fun acquireWakeLock() {
    if (wifiLock?.isHeld != true) {
      val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
      wifiLock = wifi.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "SA4C::Wifi").apply {
        setReferenceCounted(false)
        acquire()
      }
    }
    if (wakeLock?.isHeld == true) return
    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
    wakeLock =
      pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SA4C-TERMINAL::SessionWakeLock").apply {
        setReferenceCounted(false)
        acquire() // held until the sessions end or the user turns it off
      }
  }

  private fun releaseWakeLock() {
    if (wifiLock?.isHeld == true) wifiLock?.release()
    wifiLock = null
    try {
      if (wakeLock?.isHeld == true) wakeLock?.release()
    } catch (_: Exception) {
    }
    wakeLock = null
  }

  private fun createChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      val channel =
        NotificationChannel(
            CHANNEL_ID,
            getString(R.string.service_channel_name),
            NotificationManager.IMPORTANCE_LOW,
          )
          .apply { description = "Keeps SA4C-TERMINAL shells and VMs active in the background." }
      nm.createNotificationChannel(channel)
    }
  }

  private fun buildNotification(sessionCount: Int, wakeLockHeld: Boolean): Notification {
    val openIntent =
      PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )
    val stopIntent =
      PendingIntent.getService(
        this,
        1,
        Intent(this, Sa4cSessionService::class.java).apply { action = ACTION_EXIT },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )
    val lockStatus = if (wakeLockHeld) "WakeLock ON" else "WakeLock OFF"
    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_launcher_foreground)
      .setContentTitle(getString(R.string.service_notification_title))
      .setContentText("$sessionCount session(s) running • $lockStatus")
      .setContentIntent(openIntent)
      .setOngoing(true)
      .addAction(0, "Exit app", stopIntent)
      .build()
  }

  override fun onDestroy() {
    releaseWakeLock()
    super.onDestroy()
  }
}
