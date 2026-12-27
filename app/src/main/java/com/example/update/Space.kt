package com.example.update

import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/** A Shelter-like separate space built on an Android work profile. */
object Space {
  const val ACTION = "com.sa4c.liton.SPACE"

  fun ready(context: Context) =
    context.packageManager.resolveActivity(Intent(ACTION), PackageManager.MATCH_DEFAULT_ONLY) != null

  /** One-time Android setup wizard. */
  fun setup(context: Context) {
    val intent = Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)
      .putExtra(DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
        ComponentName(context, SpaceAdmin::class.java))
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }.onFailure {
      Toast.makeText(context, "This phone cannot create a separate space", Toast.LENGTH_LONG).show()
    }
  }

  fun install(context: Context, apk: File) {
    if (!ready(context)) return setup(context)
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", apk)
    send(context, Intent(ACTION).setDataAndType(uri, "application/vnd.android.package-archive")
      .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
  }

  fun open(context: Context, apk: File): Boolean {
    val name = context.packageManager.getPackageArchiveInfo(apk.path, 0)?.packageName ?: return false
    if (!ready(context)) return false
    send(context, Intent(ACTION).putExtra("package", name))
    return true
  }

  private fun send(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
  }
}

class SpaceAdmin : DeviceAdminReceiver() {
  override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
    val manager = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    val admin = ComponentName(context, SpaceAdmin::class.java)
    manager.setProfileName(admin, "SA4C Space")
    context.packageManager.setComponentEnabledSetting(
      ComponentName(context, SpaceActivity::class.java),
      PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
    val filter = IntentFilter(Space.ACTION).apply {
      addCategory(Intent.CATEGORY_DEFAULT)
      addDataType("application/vnd.android.package-archive")
    }
    val plain = IntentFilter(Space.ACTION).apply { addCategory(Intent.CATEGORY_DEFAULT) }
    listOf(filter, plain).forEach {
      manager.addCrossProfileIntentFilter(admin, it, DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED)
    }
    manager.setProfileEnabled(admin)
  }
}

/** Runs inside the space. Disabled in the main profile. */
class SpaceActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val target = intent.getStringExtra("package")
    val uri = intent.data
    if (target != null) {
      val launch = packageManager.getLaunchIntentForPackage(target)
      if (launch != null) startActivity(launch)
      else Toast.makeText(this, "Not installed in the space yet", Toast.LENGTH_LONG).show()
      finish()
    } else if (uri != null) {
      setContentView(TextView(this).apply {
        text = "Installing in SA4C Space. Confirm the Android dialog, then press Back."
        setPadding(48, 96, 48, 48)
      })
      if (!AppUpdater.canInstall(this)) {
        AppUpdater.openInstallPermission(this)
        Toast.makeText(this, "Allow it, then tap Install again", Toast.LENGTH_LONG).show()
        finish()
        return
      }
      Thread {
        runCatching {
          val apk = File(cacheDir, "space.apk")
          contentResolver.openInputStream(uri)!!.use { i -> apk.outputStream().use { i.copyTo(it) } }
          AppUpdater.install(this, apk, ownPackage = false)
        }
      }.start()
    } else finish()
  }
}
