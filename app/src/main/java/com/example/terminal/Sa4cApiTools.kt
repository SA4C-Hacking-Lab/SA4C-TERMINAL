package com.example.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import com.example.model.TerminalLineKind
import java.net.NetworkInterface

object Sa4cApiTools {

  fun batteryStatus(context: Context): List<Pair<String, TerminalLineKind>> {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
      ?: return listOf("Battery telemetry unavailable" to TerminalLineKind.WARNING)
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
    val pct = (level * 100) / scale
    val status =
      when (intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
        BatteryManager.BATTERY_STATUS_CHARGING -> "CHARGING"
        BatteryManager.BATTERY_STATUS_FULL -> "FULL"
        BatteryManager.BATTERY_STATUS_DISCHARGING -> "DISCHARGING"
        else -> "UNKNOWN"
      }
    val tempC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0
    val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
    return listOf(
      "{" to TerminalLineKind.INFO,
      "  \"percentage\": $pct," to TerminalLineKind.SUCCESS,
      "  \"status\": \"$status\"," to TerminalLineKind.OUTPUT,
      "  \"temperature_c\": $tempC," to TerminalLineKind.OUTPUT,
      "  \"voltage_mv\": $voltageMv" to TerminalLineKind.OUTPUT,
      "}" to TerminalLineKind.INFO,
    )
  }

  fun networkInfo(context: Context): List<Pair<String, TerminalLineKind>> {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val active = cm.activeNetwork
    val caps = active?.let { cm.getNetworkCapabilities(it) }
    val transport =
      when {
        caps == null -> "OFFLINE"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
        else -> "CONNECTED"
      }

    val lines = mutableListOf<Pair<String, TerminalLineKind>>()
    lines.add("Active Transport: $transport" to TerminalLineKind.SUCCESS)
    try {
      val interfaces = NetworkInterface.getNetworkInterfaces().toList()
      interfaces.forEach { iface ->
        val addrs = iface.inetAddresses.toList().filter { !it.isLoopbackAddress }
        if (addrs.isNotEmpty()) {
          addrs.forEach { addr ->
            lines.add("  ${iface.name.padEnd(10)} ${addr.hostAddress}" to TerminalLineKind.OUTPUT)
          }
        }
      }
    } catch (e: Exception) {
      lines.add("Interface scan error: ${e.message}" to TerminalLineKind.WARNING)
    }
    return lines
  }

  fun sensorList(context: Context): List<Pair<String, TerminalLineKind>> {
    val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    val sensors = sm.getSensorList(Sensor.TYPE_ALL)
    if (sensors.isEmpty()) return listOf("No hardware sensors reported." to TerminalLineKind.WARNING)
    return buildList {
      add("Hardware Sensors (${sensors.size}):" to TerminalLineKind.INFO)
      sensors.forEach { s ->
        add("  [${s.type.toString().padStart(2)}] ${s.name} (${s.vendor})" to TerminalLineKind.OUTPUT)
      }
    }
  }

  fun clipboardGet(context: Context): List<Pair<String, TerminalLineKind>> {
    var text = ""
    val latch = java.util.concurrent.CountDownLatch(1)
    Handler(Looper.getMainLooper()).post {
      val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
      text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString() ?: ""
      latch.countDown()
    }
    latch.await(1, java.util.concurrent.TimeUnit.SECONDS)
    return if (text.isEmpty()) {
      listOf("(clipboard empty)" to TerminalLineKind.WARNING)
    } else {
      text.lines().map { it to TerminalLineKind.OUTPUT }
    }
  }

  fun clipboardSet(context: Context, text: String): List<Pair<String, TerminalLineKind>> {
    Handler(Looper.getMainLooper()).post {
      val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
      cm.setPrimaryClip(ClipData.newPlainText("SA4C-API", text))
    }
    return listOf("Copied ${text.length} chars to Android clipboard." to TerminalLineKind.SUCCESS)
  }

  fun vibrate(context: Context, durationMs: Long): List<Pair<String, TerminalLineKind>> {
    val ms = durationMs.coerceIn(20L, 2000L)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
      vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    } else {
      @Suppress("DEPRECATION")
      val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
      } else {
        @Suppress("DEPRECATION")
        v.vibrate(ms)
      }
    }
    return listOf("Vibrated for ${ms}ms" to TerminalLineKind.SUCCESS)
  }

  fun showToast(context: Context, message: String): List<Pair<String, TerminalLineKind>> {
    Handler(Looper.getMainLooper()).post {
      Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
    return listOf("Toast displayed: $message" to TerminalLineKind.SUCCESS)
  }
}
