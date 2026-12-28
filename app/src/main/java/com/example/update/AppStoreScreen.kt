package com.example.update

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AppStoreScreen(onClose: () -> Unit) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var tab by remember { mutableStateOf(0) }
  var items by remember { mutableStateOf<List<AppStore.Item>?>(null) }
  var files by remember { mutableStateOf(AppStore.downloaded(context)) }
  var busy by remember { mutableStateOf<String?>(null) }
  var expanded by remember { mutableStateOf<Int?>(null) }
  var message by remember { mutableStateOf("") }
  LaunchedEffect(Unit) { items = withContext(Dispatchers.IO) { AppStore.catalog(context) } }

  fun fetch(release: AppStore.Release, inSpace: Boolean) {
    busy = release.fileName
    scope.launch {
      val apk = withContext(Dispatchers.IO) { AppStore.download(context, release) }
      busy = null
      files = AppStore.downloaded(context)
      message = if (apk == null) "Download failed" else "Saved to ~/apps"
      if (apk != null) { if (inSpace) Space.install(context, apk) else withContext(Dispatchers.IO) { AppStore.install(context, apk) } }
    }
  }

  Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
    Surface(Modifier.fillMaxSize()) {
      Column(Modifier.systemBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("Other Apps", style = MaterialTheme.typography.headlineSmall)
          TextButton(onClick = onClose) { Text("Close") }
        }
        TabRow(selectedTabIndex = tab) {
          Tab(tab == 0, onClick = { tab = 0; message = "" }, text = { Text("Download") })
          Tab(tab == 1, onClick = { tab = 1; message = ""; files = AppStore.downloaded(context) }, text = { Text("Downloaded") })
        }
        if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.primary)
        if (tab == 0) {
          val list = items
          if (list == null) LinearProgressIndicator(Modifier.fillMaxWidth())
          else if (list.isEmpty()) Text("Could not load apps (${AppStore.error}). Check the internet and reopen.")
          else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.app }) { item ->
              Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                  Text("${item.app}. ${item.name}", style = MaterialTheme.typography.titleMedium)
                  val shown = if (expanded == item.app) item.versions else item.versions.take(1)
                  shown.forEach { release ->
                    Text("Version ${release.label}" + if (release.size > 0) " · ${release.size / 1_048_576} MB" else "")
                    if (busy == release.fileName) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                      Button(enabled = busy == null, onClick = { fetch(release, false) }) { Text("Install on phone") }
                      OutlinedButton(enabled = busy == null, onClick = { fetch(release, true) }) { Text("Install in SA4C Space") }
                    }
                  }
                  if (item.versions.size > 1) TextButton(onClick = { expanded = if (expanded == item.app) null else item.app }) {
                    Text(if (expanded == item.app) "Hide older versions" else "Older versions")
                  }
                }
              }
            }
          }
        } else {
          if (!Space.ready(context)) Button(onClick = { Space.setup(context) }) { Text("Set up SA4C Space") }
          if (files.isEmpty()) Text("Nothing downloaded yet.")
          LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(files, key = { it.name }) { file: File ->
              Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                  Text(file.name.removeSuffix(".apk"))
                  Row {
                    TextButton(onClick = { if (!Space.open(context, file) && !AppStore.launch(context, file)) message = "Not installed yet" }) { Text("Open") }
                    TextButton(onClick = { Space.install(context, file) }) { Text("Install in Space") }
                    TextButton(onClick = { file.delete(); files = AppStore.downloaded(context) }) { Text("Delete") }
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}
