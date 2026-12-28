package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.shell.Sa4cArea
import com.example.shell.Sa4cFiles
import java.io.File
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pick one file from the phone, home, the native prefix or any installed Linux system. */
@Composable
internal fun Sa4cFilePicker(bangla: Boolean, onDismiss: () -> Unit, onPick: (File) -> Unit) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  fun t(bn: String, en: String) = if (bangla) bn else en
  val files = remember { context.filesDir.canonicalFile }
  val areas = remember { Sa4cFiles.areas(files) + Sa4cArea("phone", t("ফোন", "Phone"), Environment.getExternalStorageDirectory()) }
  var area by remember { mutableStateOf(areas.first()) }
  var path by remember { mutableStateOf("") }
  var query by remember { mutableStateOf("") }
  var message by remember { mutableStateOf("") }
  var version by remember { mutableStateOf(0) }
  val copies = remember { File(files, "home/wordlists") }

  val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { version++ }
  val system = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) runCatching {
      copies.mkdirs()
      val name = context.contentResolver.query(uri, arrayOf("_display_name"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
      val file = File(copies, (name ?: "picked-${System.currentTimeMillis()}.txt").replace('/', '_'))
      context.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
      onPick(file)
    }.onFailure { message = it.message.orEmpty() }
  }

  fun dirNow() = Sa4cFiles.resolve(area.dir, path, Sa4cFiles.androidLink)

  fun choose(file: File) {
    if (!file.name.endsWith(".gz")) return onPick(file)
    message = t("ফাইল খোলা হচ্ছে…", "Unpacking…")
    scope.launch {
      withContext(Dispatchers.IO) {
        runCatching {
          copies.mkdirs()
          File(copies, file.name.removeSuffix(".gz")).also { out ->
            GZIPInputStream(file.inputStream()).use { input -> out.outputStream().use { input.copyTo(it) } }
          }
        }
      }.onSuccess { onPick(it) }.onFailure { message = it.message.orEmpty() }
    }
  }

  val allowed = area.id != "phone" || version < 0 ||
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
  val entries = remember(area, path, version, allowed) {
    runCatching {
      val dir = dirNow()
      dir.list().orEmpty().map { name ->
        val real = if (area.id == "phone") File(dir, name) else Sa4cFiles.resolve(area.dir, "$path/$name", Sa4cFiles.androidLink)
        name to real
      }.sortedWith(compareBy({ !it.second.isDirectory }, { it.first.lowercase() }))
    }.getOrDefault(emptyList())
  }
  val shown = entries.filter { it.first.contains(query, true) }

  fun go(to: String) {
    path = to
    query = ""
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    confirmButton = { TextButton(onClick = onDismiss) { Text(t("বন্ধ", "Close")) } },
    dismissButton = { TextButton(onClick = { system.launch(arrayOf("*/*")) }) { Text(t("সিস্টেম পিকার", "System picker")) } },
    title = { Text(t("ফাইল বাছুন", "Choose a file"), fontSize = 16.sp) },
    text = {
      Column {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          areas.forEach { a -> FilterChip(a.id == area.id, { area = a; go("") }, { Text(a.title) }) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
          TextButton(enabled = path.isNotEmpty(), onClick = { go(path.substringBeforeLast('/', "")) }) { Text("⬆") }
          listOf("usr/share/wordlists", "usr/share/seclists", "usr/share/dirb/wordlists", "Download").forEach { shortcut ->
            val there = runCatching { Sa4cFiles.resolve(area.dir, shortcut, Sa4cFiles.androidLink).isDirectory }.getOrDefault(false)
            if (there) TextButton(onClick = { go(shortcut) }) { Text(shortcut.substringAfterLast('/')) }
          }
        }
        Text("/$path", fontSize = 11.sp)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t("খুঁজুন", "Search")) })
        if (!allowed) TextButton(onClick = { permission.launch(Manifest.permission.READ_EXTERNAL_STORAGE) }) { Text(t("ফোনের ফাইল দেখার অনুমতি দিন", "Allow access to phone files")) }
        if (message.isNotEmpty()) Text(message, fontSize = 12.sp)
        Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
          shown.take(300).forEach { (name, file) ->
            val folder = file.isDirectory
            Text((if (folder) "📁 " else "📄 ") + name, Modifier.fillMaxWidth().clickable {
              if (folder) go(if (path.isEmpty()) name else "$path/$name") else choose(file)
            }.padding(vertical = 8.dp), fontSize = 13.sp)
          }
          if (shown.size > 300) Text(t("আরও আছে, নাম লিখে খুঁজুন", "More files; search by name"), fontSize = 11.sp)
        }
      }
    },
  )
}
