package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.compose.ui.unit.dp
import com.example.terminal.RootAccessResult
import com.example.terminal.RootAccessStatus
import com.example.terminal.RootBridge
import com.example.terminal.ShizukuConnectionState
import com.example.terminal.ShizukuRuntimeAdapter
import com.example.terminal.ShizukuRuntimeSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PermissionCenterScreen() {
  var rootResult by remember { mutableStateOf<RootAccessResult?>(null) }
  var checking by remember { mutableStateOf(false) }
  var shizukuSnapshot by remember { mutableStateOf(ShizukuRuntimeSnapshot()) }
  var showShizukuRationale by remember { mutableStateOf(false) }
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
  var notificationsEnabled by remember {
    mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
  }
  val scope = rememberCoroutineScope()
  val shizukuAdapter = remember {
    ShizukuRuntimeAdapter { snapshot -> shizukuSnapshot = snapshot }
  }

  DisposableEffect(shizukuAdapter) {
    shizukuAdapter.start()
    onDispose { shizukuAdapter.stop() }
  }

  fun refreshAndroidPermissionStatus() {
    overlayGranted = Settings.canDrawOverlays(context)
    notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
  }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        refreshAndroidPermissionStatus()
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  fun openPermissionSettings(action: String) {
    val intent = when (action) {
      "overlay" -> Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:${context.packageName}"),
      )
      else -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    }
    try {
      context.startActivity(intent)
    } catch (_: Exception) {
      context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
      )
    }
  }

  fun refreshRootStatus() {
    if (checking) return
    scope.launch {
      checking = true
      rootResult = withContext(Dispatchers.IO) { RootBridge.probeRootAccess() }
      checking = false
    }
  }

  val rootStatus = rootResult?.status
  val rootAvailable = rootStatus == RootAccessStatus.ROOT_CONFIRMED

  if (showShizukuRationale) {
    AlertDialog(
      onDismissRequest = { showShizukuRationale = false },
      title = { Text("About Shizuku authorization") },
      text = {
        Text(
          "Shizuku can provide user-authorized access to supported Android APIs. " +
            "Granting permission does not make SA4C root, and this integration currently " +
            "reports status only; it does not run remote commands. Continue only if you " +
            "want to authorize SA4C in the Shizuku app."
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            showShizukuRationale = false
            shizukuAdapter.requestPermission(rationaleExplained = true)
          },
        ) {
          Text("Continue to Shizuku")
        }
      },
      dismissButton = {
        TextButton(onClick = { showShizukuRationale = false }) {
          Text("Cancel")
        }
      },
    )
  }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text("Permission Center", style = MaterialTheme.typography.headlineSmall)
    Text(
      "Review which execution permissions are actually available on this device.",
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Card(modifier = Modifier.fillMaxWidth().testTag("permission_standard_mode")) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Standard Mode", style = MaterialTheme.typography.titleMedium)
        Text("AVAILABLE", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        Text("Uses the app's normal Android sandbox permissions. This is the current default execution context.")
      }
    }

    Card(modifier = Modifier.fillMaxWidth().testTag("permission_overlay_mode")) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Display Over Other Apps", style = MaterialTheme.typography.titleMedium)
        Text(
          if (overlayGranted) "GRANTED" else "NOT GRANTED",
          color = if (overlayGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
          style = MaterialTheme.typography.labelLarge,
        )
        Text("Allows the optional floating terminal window. Android requires the user to grant this special app access explicitly.")
        if (!overlayGranted) {
          OutlinedButton(onClick = { openPermissionSettings("overlay") }) {
            Text("Open overlay permission settings")
          }
        }
      }
    }

    Card(modifier = Modifier.fillMaxWidth().testTag("permission_notifications_mode")) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Notifications", style = MaterialTheme.typography.titleMedium)
        Text(
          if (notificationsEnabled) "ENABLED" else "DISABLED",
          color = if (notificationsEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
          style = MaterialTheme.typography.labelLarge,
        )
        Text("Controls whether SA4C can show session and task notifications. This status is read from Android; it does not imply notification-list access.")
        if (!notificationsEnabled) {
          OutlinedButton(onClick = { openPermissionSettings("notifications") }) {
            Text("Open notification settings")
          }
        }
      }
    }

    Card(modifier = Modifier.fillMaxWidth().testTag("permission_install_mode")) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Install apps", style = MaterialTheme.typography.titleMedium)
        Text("Lets SA4C install its own updates and other APKs. Android asks you to confirm.")
        OutlinedButton(onClick = { com.example.update.AppUpdater.openInstallPermission(context) }) {
          Text("Open install permission")
        }
      }
    }

    Card(modifier = Modifier.fillMaxWidth().testTag("permission_admin_mode")) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Device admin", style = MaterialTheme.typography.titleMedium)
        Text("Optional. Lets sa-admin lock the screen. Turn it off before uninstalling SA4C.")
        OutlinedButton(onClick = { com.example.update.Power.requestAdmin(context) }) { Text("Turn on") }
        OutlinedButton(onClick = { com.example.update.Power.removeAdmin(context) }) { Text("Turn off") }
      }
    }

    Card(modifier = Modifier.fillMaxWidth().testTag("permission_adb_mode")) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("ADB Mode", style = MaterialTheme.typography.titleMedium)
        Text("NOT CONNECTED", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        Text("An authorized ADB transport has not been integrated yet. USB or wireless debugging is not assumed to be connected.")
      }
    }

    Card(modifier = Modifier.fillMaxWidth().testTag("permission_shizuku_mode")) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Shizuku Mode", style = MaterialTheme.typography.titleMedium)
        val shizukuLabel = when (shizukuSnapshot.state) {
          ShizukuConnectionState.NOT_INSTALLED_OR_UNAVAILABLE -> "SERVICE UNAVAILABLE"
          ShizukuConnectionState.SERVICE_AVAILABLE -> "SERVICE AVAILABLE"
          ShizukuConnectionState.AUTHORIZATION_REQUIRED -> "AUTHORIZATION REQUIRED"
          ShizukuConnectionState.AUTHORIZED -> "AUTHORIZED — NOT CONNECTED"
          ShizukuConnectionState.CONNECTED -> "CONNECTED"
          ShizukuConnectionState.DISCONNECTED -> "DISCONNECTED"
          ShizukuConnectionState.UNSUPPORTED -> "UNSUPPORTED SERVICE VERSION"
          ShizukuConnectionState.ERROR -> "STATUS CHECK ERROR"
        }
        Text(
          shizukuLabel,
          color = if (shizukuSnapshot.state == ShizukuConnectionState.CONNECTED) {
            MaterialTheme.colorScheme.primary
          } else {
            MaterialTheme.colorScheme.onSurfaceVariant
          },
          style = MaterialTheme.typography.labelLarge,
        )
        Text(
          when (shizukuSnapshot.state) {
            ShizukuConnectionState.CONNECTED ->
              "The Shizuku Binder is alive and SA4C authorization is currently granted. No remote commands are enabled by this status."
            ShizukuConnectionState.AUTHORIZATION_REQUIRED ->
              "The service is available, but SA4C has not been authorized. Permission has not been requested automatically."
            ShizukuConnectionState.AUTHORIZED ->
              "Authorization is present, but a live Binder connection has not been confirmed."
            ShizukuConnectionState.UNSUPPORTED ->
              "The installed Shizuku service API version is not supported by this integration."
            ShizukuConnectionState.DISCONNECTED ->
              "The Shizuku service connection was lost. Standard Mode remains available."
            ShizukuConnectionState.ERROR ->
              "Shizuku status could not be checked. Standard Mode remains available."
            else ->
              "Optional Shizuku integration is not currently connected. Standard Mode remains available."
          },
          style = MaterialTheme.typography.bodySmall,
        )
        if (shizukuSnapshot.identity != com.example.terminal.ShizukuServiceIdentity.UNKNOWN) {
          Text(
            "Reported service identity: ${shizukuSnapshot.identity.name}",
            style = MaterialTheme.typography.bodySmall,
          )
        }
        if (shizukuSnapshot.permissionRequestPending) {
          Text(
            "Waiting for the Shizuku authorization response…",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
          )
        }
        if (shizukuSnapshot.state == ShizukuConnectionState.AUTHORIZATION_REQUIRED) {
          OutlinedButton(
            onClick = {
              if (shizukuSnapshot.shouldShowPermissionRationale) {
                showShizukuRationale = true
              } else {
                shizukuAdapter.requestPermission()
              }
            },
            enabled = !shizukuSnapshot.permissionRequestPending,
            modifier = Modifier.testTag("permission_shizuku_request"),
          ) {
            Text(
              if (shizukuSnapshot.permissionRequestPending) {
                "Authorization request pending…"
              } else if (shizukuSnapshot.shouldShowPermissionRationale) {
                "Review authorization explanation"
              } else {
                "Request Shizuku authorization"
              }
            )
          }
        }
      }
    }

    Card(modifier = Modifier.fillMaxWidth().testTag("permission_root_mode")) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Root Mode", style = MaterialTheme.typography.titleMedium)
        when {
          checking -> {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              CircularProgressIndicator()
              Text("Checking superuser authorization…")
            }
          }
          rootResult == null -> Text("Not checked yet. Tap Recheck to request a fresh status check through the installed superuser manager, if available.")
          else -> {
            val label = when (rootStatus) {
              RootAccessStatus.ROOT_CONFIRMED -> "ROOT CONFIRMED (UID 0)"
              RootAccessStatus.SU_NOT_FOUND -> "SU NOT FOUND"
              RootAccessStatus.AUTHORIZATION_DENIED -> "AUTHORIZATION DENIED"
              RootAccessStatus.NOT_ROOT -> "UID 0 NOT CONFIRMED"
              RootAccessStatus.TIMED_OUT -> "CHECK TIMED OUT"
              RootAccessStatus.ERROR -> "CHECK ERROR"
              null -> "UNKNOWN"
            }
            Text(
              label,
              color = if (rootAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
              style = MaterialTheme.typography.labelLarge,
            )
            Text(rootResult?.detail.orEmpty(), style = MaterialTheme.typography.bodyMedium)
            if (!rootAvailable) {
              Text(
                "Root commands remain unavailable. SA4C will not attempt to gain privileges or bypass Android security.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
              )
            }
          }
        }
        OutlinedButton(
          onClick = { refreshRootStatus() },
          enabled = !checking,
          modifier = Modifier.testTag("permission_root_refresh"),
        ) {
          Text(if (checking) "Checking…" else "Recheck Root permission")
        }
      }
    }

    Surface(
      color = MaterialTheme.colorScheme.secondaryContainer,
      shape = MaterialTheme.shapes.medium,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Current mode: Standard", style = MaterialTheme.typography.titleSmall)
        Text(
          "This screen reports permission availability. Root and ADB command routing are not yet connected to the terminal, so unavailable modes cannot be selected here.",
          style = MaterialTheme.typography.bodySmall,
        )
      }
    }

    Button(
      onClick = {
        refreshAndroidPermissionStatus()
        refreshRootStatus()
      },
      enabled = !checking,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("Refresh permission status")
    }
  }
}
