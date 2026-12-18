package com.example.ui.screens

import android.Manifest
import android.content.Intent
import java.io.File
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.data.SafEntry
import com.example.shell.HtmlPreviewActivity
import com.example.model.DeviceTelemetry
import com.example.model.WorkspaceFile
import com.example.ui.theme.AmberRoot
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PhosphorEmerald

@Composable
fun WorkspaceScreen(
  subPath: String,
  files: List<WorkspaceFile>,
  editingFilePath: String?,
  editingContent: String,
  telemetry: DeviceTelemetry,
  darkTheme: Boolean,
  showExtraKeys: Boolean,
  fontSize: Float,
  backgroundServiceEnabled: Boolean,
  safTreeUri: String?,
  safEntries: List<SafEntry>,
  onNavigateUp: () -> Unit,
  onOpenFile: (WorkspaceFile) -> Unit,
  onDeleteEntry: (WorkspaceFile) -> Unit,
  onUpdateEditingContent: (String) -> Unit,
  onSaveFile: () -> Unit,
  onCloseEditor: () -> Unit,
  onCreateFile: (String) -> Unit,
  onCreateFolder: (String) -> Unit,
  onRunScriptInTerminal: (String) -> Unit,
  onToggleDarkTheme: (Boolean) -> Unit,
  onToggleExtraKeys: (Boolean) -> Unit,
  onFontSizeChange: (Float) -> Unit,
  onToggleBackgroundService: (Boolean) -> Unit,
  onSafFolderPicked: (Uri) -> Unit,
  onImportSafEntry: (SafEntry) -> Unit,
  onExportFileToSaf: (WorkspaceFile) -> Unit,
) {
  var showCreateDialog by remember { mutableStateOf<Boolean?>(null) }
  var createInput by remember { mutableStateOf("") }
  val context = LocalContext.current

  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) onToggleBackgroundService(true)
    }

  val safFolderPickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
      if (uri != null) onSafFolderPicked(uri)
    }

  if (editingFilePath != null) {
    BackHandler { onCloseEditor() }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(onClick = onCloseEditor) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to files")
          }
          Text(
            text = "~/$editingFilePath",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          if (editingFilePath.endsWith(".html", ignoreCase = true) || editingFilePath.endsWith(".htm", ignoreCase = true)) {
            IconButton(onClick = {
              onSaveFile()
              val htmlFile = File(File(context.filesDir, "home"), editingFilePath)
              context.startActivity(
                Intent(context, HtmlPreviewActivity::class.java)
                  .putExtra(HtmlPreviewActivity.EXTRA_FILE_PATH, htmlFile.absolutePath)
              )
            }) {
              Icon(Icons.Default.Visibility, contentDescription = "Preview HTML", tint = CyberCyan)
            }
          }
          if (editingFilePath.endsWith(".sh") || editingFilePath.endsWith(".py")) {
            IconButton(
              onClick = {
                onSaveFile()
                onRunScriptInTerminal(runCommand(editingFilePath))
              }
            ) {
              Icon(Icons.Default.PlayArrow, contentDescription = "Run script", tint = PhosphorEmerald)
            }
          }
          Button(onClick = onSaveFile, modifier = Modifier.testTag("save_file_button")) {
            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Save")
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      OutlinedTextField(
        value = editingContent,
        onValueChange = onUpdateEditingContent,
        textStyle =
          TextStyle(
            fontFamily = JetBrainsMonoFamily,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurface,
          ),
        modifier = Modifier.fillMaxSize().testTag("code_editor_field"),
      )
    }
    return
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
    contentPadding = PaddingValues(vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Hardware Telemetry Card
    item {
      val usedRam = (telemetry.totalRamMb - telemetry.availRamMb).coerceAtLeast(0L)
      val ramRatio =
        if (telemetry.totalRamMb > 0) usedRam.toFloat() / telemetry.totalRamMb.toFloat() else 0f
      val usedDisk = (telemetry.totalStorageGb - telemetry.freeStorageGb).coerceAtLeast(0.0)
      val diskRatio =
        if (telemetry.totalStorageGb > 0) (usedDisk / telemetry.totalStorageGb).toFloat() else 0f

      Card(
        shape = RoundedCornerShape(16.dp),
        colors =
          CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
      ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
          Text(
            text = "Device & Sandbox Diagnostics",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = "${telemetry.cpuArch} (${telemetry.cores} cores) • Android ${telemetry.androidVersion} (API ${telemetry.apiLevel})",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.secondary,
          )
          Text(
            text = if (telemetry.isRooted) "Privilege Mode: ROOTED (su ready)" else "Privilege Mode: Standard (Unrooted Sandbox)",
            style = MaterialTheme.typography.labelSmall,
            color = if (telemetry.isRooted) AmberRoot else PhosphorEmerald,
          )
          Spacer(modifier = Modifier.height(10.dp))
          Text(
            text = "Memory: ${usedRam}MB / ${telemetry.totalRamMb}MB",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(4.dp))
          LinearProgressIndicator(
            progress = { ramRatio.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp),
          )
          Spacer(modifier = Modifier.height(8.dp))
          Text(
            text = String.format(java.util.Locale.US, "Storage: %.1f GB free / %.1f GB total", telemetry.freeStorageGb, telemetry.totalStorageGb),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(4.dp))
          LinearProgressIndicator(
            progress = { diskRatio.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = MaterialTheme.colorScheme.secondary,
          )
        }
      }
    }

    // SAF External Folder Mount Card (Zero-Permission Phone Storage Bridge)
    item {
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, CyberCyan.copy(alpha = 0.45f)),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "External Phone Storage Bridge (SAF)",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text =
                  if (safTreeUri == null) "Mount Downloads, Documents, or SD card into ~/shared"
                  else "Mounted: ${safEntries.size} item(s) • Import to ~/shared or export files",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            FilledTonalButton(
              onClick = { safFolderPickerLauncher.launch(null) },
              modifier = Modifier.testTag("saf_mount_button"),
            ) {
              Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(if (safTreeUri == null) "Mount" else "Change")
            }
          }

          if (safEntries.isNotEmpty()) {
            safEntries.take(6).forEach { entry ->
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    text = if (entry.isDirectory) "📁 ${entry.name}" else entry.name,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                  )
                  if (!entry.isDirectory) {
                    IconButton(
                      onClick = { onImportSafEntry(entry) },
                      modifier = Modifier.size(32.dp),
                    ) {
                      Icon(
                        Icons.Default.Download,
                        contentDescription = "Import ${entry.name} to ~/shared",
                        tint = PhosphorEmerald,
                        modifier = Modifier.size(18.dp),
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }
    }

    // File Explorer Header
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          if (subPath.isNotEmpty()) {
            IconButton(onClick = onNavigateUp) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Parent folder")
            }
          }
          Text(
            text = if (subPath.isEmpty()) "Files: ~/" else "Files: ~/$subPath",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        Row {
          IconButton(
            onClick = {
              createInput = ""
              showCreateDialog = true
            },
            modifier = Modifier.testTag("create_file_button"),
          ) {
            Icon(Icons.Default.NoteAdd, contentDescription = "New file")
          }
          IconButton(
            onClick = {
              createInput = ""
              showCreateDialog = false
            },
            modifier = Modifier.testTag("create_folder_button"),
          ) {
            Icon(Icons.Default.CreateNewFolder, contentDescription = "New folder")
          }
        }
      }
    }

    items(files, key = { it.relativePath }) { file ->
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth().clickable { onOpenFile(file) },
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              imageVector = if (file.isDirectory) Icons.Default.Folder else Icons.Default.Description,
              contentDescription = null,
              tint =
                if (file.isDirectory) AmberRoot
                else CyberCyan,
            )
            Column {
              Text(
                text = file.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = if (file.isDirectory) "${file.sizeBytes} items" else "${file.sizeBytes} bytes",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          if (!file.isDirectory && (file.name.endsWith(".sh") || file.name.endsWith(".py"))) {
            IconButton(
              onClick = {
                onRunScriptInTerminal(runCommand(file.relativePath))
              }
            ) {
              Icon(Icons.Default.PlayArrow, contentDescription = "Run script", tint = PhosphorEmerald)
            }
          }
          if (!file.isDirectory && safTreeUri != null) {
            IconButton(onClick = { onExportFileToSaf(file) }) {
              Icon(
                Icons.Default.Upload,
                contentDescription = "Export ${file.name} to external folder",
                tint = CyberCyan,
              )
            }
          }
          IconButton(onClick = { onDeleteEntry(file) }) {
            Icon(
              Icons.Default.DeleteOutline,
              contentDescription = "Delete ${file.name}",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    // Settings & Background Service Card
    item {
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = "Terminal & Background Engine",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
              Text("Keep Sessions Alive (WakeLock Service)", style = MaterialTheme.typography.bodyMedium)
              Text(
                text = "Runs foreground service notification so shells & servers stay active",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = backgroundServiceEnabled,
              onCheckedChange = { wantEnable ->
                if (wantEnable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                  val granted =
                    ContextCompat.checkSelfPermission(
                      context,
                      Manifest.permission.POST_NOTIFICATIONS,
                    ) == PackageManager.PERMISSION_GRANTED
                  if (granted) onToggleBackgroundService(true)
                  else notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                  onToggleBackgroundService(wantEnable)
                }
              },
              modifier = Modifier.testTag("background_service_switch"),
            )
          }
          OutlinedButton(
            onClick = {
              try {
                context.startActivity(
                  Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
              } catch (_: Exception) {
              }
            },
            modifier = Modifier.fillMaxWidth().testTag("battery_optimization_button"),
          ) {
            Text("OEM Battery Optimization Settings (Keep SSH/HTTP Alive)")
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text("Cyber Obsidian Dark Mode", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = darkTheme, onCheckedChange = onToggleDarkTheme)
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text("Show SA4C Extra Keys Bar", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = showExtraKeys, onCheckedChange = onToggleExtraKeys)
          }
          Column {
            Text(
              text = "Terminal Font Size: ${fontSize.toInt()}sp",
              style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
              value = fontSize,
              onValueChange = onFontSizeChange,
              valueRange = 10f..20f,
              steps = 9,
            )
          }
        }
      }
    }
  }

  if (showCreateDialog != null) {
    val isFile = showCreateDialog == true
    AlertDialog(
      onDismissRequest = { showCreateDialog = null },
      title = { Text(if (isFile) "New File in ~/$subPath" else "New Folder in ~/$subPath") },
      text = {
        OutlinedTextField(
          value = createInput,
          onValueChange = { createInput = it },
          singleLine = true,
          label = { Text(if (isFile) "Filename (e.g. exploit.py)" else "Folder name") },
        )
      },
      confirmButton = {
        Button(
          onClick = {
            if (isFile) onCreateFile(createInput) else onCreateFolder(createInput)
            showCreateDialog = null
          }
        ) {
          Text("Create")
        }
      },
      dismissButton = {
        TextButton(onClick = { showCreateDialog = null }) { Text("Cancel") }
      },
    )
  }
}

/** Shell command that runs a workspace script. Python runs in Alpine, where $HOME is /sa4c-home. */
private fun runCommand(path: String): String {
  fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"
  return if (path.endsWith(".py")) "alpine python3 " + quote("/sa4c-home/$path")
  else "sh \"\$HOME\"/" + quote(path)
}
