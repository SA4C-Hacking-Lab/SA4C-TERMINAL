package com.example.update

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun UpdatePrompt() {
  val context = LocalContext.current
  var apk by remember { mutableStateOf<File?>(null) }
  LaunchedEffect(Unit) {
    apk = withContext(Dispatchers.IO) {
      AppUpdater.downloadIfNewer(context)?.takeUnless { AppUpdater.installWithRoot(it) || Power.install(it) }
    }
  }
  val file = apk ?: return
  AlertDialog(
    onDismissRequest = { apk = null },
    title = { Text("Update ready") },
    text = { Text("A new SA4C Terminal is downloaded. Installing it closes running sessions.") },
    confirmButton = {
      TextButton(onClick = {
        if (AppUpdater.canInstall(context)) {
          runCatching { AppUpdater.install(context, file) }
          apk = null
        } else {
          AppUpdater.openInstallPermission(context)
        }
      }) { Text("Install") }
    },
    dismissButton = { TextButton(onClick = { apk = null }) { Text("Later") } },
  )
}
