package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.shell.Distro
import com.example.shell.InstallState
import com.example.shell.InstallSafety
import com.example.shell.LinuxEnvironmentBackup
import com.example.shell.ShellViewModel

@Composable
fun EnvironmentManagerScreen(vm: ShellViewModel, onOpenShell: () -> Unit) {
  val installState by vm.installState.collectAsState()
  val installed = vm.installedDistros.toSet()
  var pendingRemoval by remember { mutableStateOf<Distro?>(null) }
  var pendingBackupDistro by remember { mutableStateOf<Distro?>(null) }
  var pendingImportConfirmation by remember { mutableStateOf<Distro?>(null) }
  var pendingRollbackConfirmation by remember { mutableStateOf<Distro?>(null) }
  var backupBusy by remember { mutableStateOf(false) }
  var backupStatus by remember { mutableStateOf<String?>(null) }
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val backupManager = remember(context, vm.installer) { LinuxEnvironmentBackup(context, vm.installer) }
  val busy = installState is InstallState.Running || backupBusy

  val exportLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/gzip"),
  ) { uri ->
    val distro = pendingBackupDistro
    if (uri != null && distro != null) {
      scope.launch {
        backupBusy = true
        backupStatus = "Creating ${distro.title} backup…"
        try {
          withContext(Dispatchers.IO) { backupManager.export(distro, uri) }
          backupStatus = "${distro.title} backup exported successfully."
        } catch (e: Exception) {
          backupStatus = "Backup export failed: ${e.message ?: "unknown error"}"
        } finally {
          backupBusy = false
          pendingBackupDistro = null
        }
      }
    } else {
      pendingBackupDistro = null
    }
  }

  val importLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    val distro = pendingBackupDistro
    if (uri != null && distro != null) {
      scope.launch {
        backupBusy = true
        backupStatus = "Validating and restoring ${distro.title}…"
        try {
          withContext(Dispatchers.IO) { backupManager.restore(distro, uri) }
          backupStatus = "${distro.title} environment restored. The previous environment is preserved in app storage."
        } catch (e: Exception) {
          backupStatus = "Backup import failed: ${e.message ?: "unknown error"}"
        } finally {
          backupBusy = false
          pendingBackupDistro = null
        }
      }
    } else {
      pendingBackupDistro = null
    }
  }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text("Linux Environment Manager", style = MaterialTheme.typography.headlineSmall)
    Text(
      "Manage isolated PRoot Linux environments. These environments do not grant Android device root access.",
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      style = MaterialTheme.typography.bodyMedium,
    )
    Text(
      "Backups include the selected Linux root filesystem only. Shared home files are not included.",
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      style = MaterialTheme.typography.bodySmall,
    )

    Distro.values().forEach { distro ->
      val isInstalled = distro in installed
      var storageBytes by remember(distro, isInstalled) { mutableStateOf<Long?>(null) }
      LaunchedEffect(distro, isInstalled) {
        storageBytes = if (isInstalled) {
          withContext(Dispatchers.IO) { InstallSafety.directorySizeBytes(vm.installer.rootfsDir(distro)) }
        } else 0L
      }
      Card(Modifier.fillMaxWidth().testTag("environment_${distro.id}")) {
        Column(
          Modifier.fillMaxWidth().padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(distro.title, style = MaterialTheme.typography.titleMedium)
          Text(
            if (isInstalled) "INSTALLED" else "NOT INSTALLED",
            color = if (isInstalled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
          )
          Text("Minimum free space: about ${distro.minFreeMb} MB", style = MaterialTheme.typography.bodySmall)
          Text(
            if (!isInstalled) "Storage used: 0 MB"
            else storageBytes?.let { "Storage used: ${it / (1024L * 1024L)} MB" } ?: "Calculating storage usage…",
            style = MaterialTheme.typography.bodySmall,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isInstalled) {
              Button(onClick = { vm.openOrInstall(distro); onOpenShell() }, enabled = !busy) {
                Text("Open")
              }
              OutlinedButton(onClick = { pendingRemoval = distro }, enabled = !busy) {
                Text("Remove")
              }
            } else {
              Button(onClick = { vm.installLinux(distro); }, enabled = !busy) {
                Text("Install")
              }
            }
          }
          if (isInstalled) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = {
                  pendingBackupDistro = distro
                  exportLauncher.launch("SA4C-${distro.id}-backup.tar.gz")
                },
                enabled = !busy,
              ) { Text("Export backup") }
              OutlinedButton(
                onClick = { pendingImportConfirmation = distro },
                enabled = !busy,
              ) { Text("Import backup") }
            }
            if (backupManager.hasPreviousBackup(distro)) {
              OutlinedButton(
                onClick = { pendingRollbackConfirmation = distro },
                enabled = !busy,
              ) { Text("Restore previous copy") }
            }
          }
        }
      }
    }

    if (backupBusy || backupStatus != null) {
      Card(Modifier.fillMaxWidth().testTag("environment_backup_status")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(if (backupBusy) "Backup operation in progress" else "Backup status", style = MaterialTheme.typography.titleMedium)
          backupStatus?.let { Text(it) }
          if (backupBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          if (!backupBusy) OutlinedButton(onClick = { backupStatus = null }) { Text("Dismiss") }
        }
      }
    }

    when (val state = installState) {
      is InstallState.Running -> {
        Card(Modifier.fillMaxWidth().testTag("environment_install_progress")) {
          Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Installation in progress", style = MaterialTheme.typography.titleMedium)
            Text(state.step)
            if (state.fraction != null) {
              LinearProgressIndicator(progress = state.fraction.coerceIn(0f, 1f), modifier = Modifier.fillMaxWidth())
              Text("${(state.fraction.coerceIn(0f, 1f) * 100).toInt()}%")
            } else {
              LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            OutlinedButton(onClick = { vm.cancelInstall() }) { Text("Cancel") }
          }
        }
      }
      is InstallState.Done -> {
        Text("Installation completed.", color = MaterialTheme.colorScheme.primary)
        OutlinedButton(onClick = { vm.dismissInstallMessage() }) { Text("Dismiss") }
      }
      is InstallState.Failed -> {
        Card(Modifier.fillMaxWidth()) {
          Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Installation failed", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium)
            Text(state.message)
            OutlinedButton(onClick = { vm.dismissInstallMessage() }) { Text("Dismiss") }
          }
        }
      }
      InstallState.Idle -> Unit
    }
  }

  pendingRollbackConfirmation?.let { distro ->
    AlertDialog(
      onDismissRequest = { pendingRollbackConfirmation = null },
      title = { Text("Restore previous ${distro.title} copy?") },
      text = {
        Text("The previously saved environment will become active. The current environment will also be preserved in app storage as a separate copy; neither copy will be deleted.")
      },
      confirmButton = {
        TextButton(
          onClick = {
            pendingRollbackConfirmation = null
            scope.launch {
              backupBusy = true
              backupStatus = "Restoring previous ${distro.title} environment…"
              try {
                withContext(Dispatchers.IO) { backupManager.rollback(distro) }
                backupStatus = "Previous ${distro.title} environment restored. The replaced copy is preserved in app storage."
              } catch (e: Exception) {
                backupStatus = "Rollback failed: ${e.message ?: "unknown error"}"
              } finally {
                backupBusy = false
              }
            }
          },
        ) { Text("Restore previous copy") }
      },
      dismissButton = {
        TextButton(onClick = { pendingRollbackConfirmation = null }) { Text("Cancel") }
      },
    )
  }

  pendingImportConfirmation?.let { distro ->
    AlertDialog(
      onDismissRequest = { pendingImportConfirmation = null },
      title = { Text("Import ${distro.title} backup?") },
      text = {
        Text("The selected backup will replace the current ${distro.title} environment. The current root filesystem will be preserved in app storage so it can be recovered later. Shared home files are not changed.")
      },
      confirmButton = {
        TextButton(
          onClick = {
            pendingBackupDistro = distro
            pendingImportConfirmation = null
            importLauncher.launch(arrayOf("*/*"))
          },
        ) { Text("Choose backup") }
      },
      dismissButton = {
        TextButton(onClick = { pendingImportConfirmation = null }) { Text("Cancel") }
      },
    )
  }

  pendingRemoval?.let { distro ->
    AlertDialog(
      onDismissRequest = { pendingRemoval = null },
      title = { Text("Remove ${distro.title}?") },
      text = { Text("This removes the app-managed ${distro.title} root filesystem and its installed packages. Your shared home files are kept.") },
      confirmButton = {
        TextButton(onClick = { vm.removeLinux(distro); pendingRemoval = null }) { Text("Remove environment") }
      },
      dismissButton = {
        TextButton(onClick = { pendingRemoval = null }) { Text("Cancel") }
      },
    )
  }
}
