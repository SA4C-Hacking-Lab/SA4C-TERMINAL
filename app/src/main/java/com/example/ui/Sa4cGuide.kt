package com.example.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File

private data class Tool(val pkg: String, val cmd: String, val sector: String)

/** Read from apt's package lists, so new tools appear after "sa update" without an app update. */
private fun readTools(filesDir: File): List<Tool> {
  val found = sortedMapOf<String, Tool>()
  val about = Regex("Description: SA4C (\\S+) \\(\\d+-(.+)\\)")
  File(filesDir, "usr/var/lib/apt/lists").listFiles()?.filter { it.name.endsWith("Packages") }?.forEach { list ->
    var pkg = ""
    list.forEachLine { line ->
      if (line.startsWith("Package: ")) pkg = line.substring(9)
      else about.matchEntire(line)?.let { found[pkg] = Tool(pkg, it.groupValues[1], it.groupValues[2]) }
    }
  }
  return found.values.toList()
}

@Composable
private fun FullDialog(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
  Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
    Column(Modifier.fillMaxSize().background(Color.Black).padding(12.dp)) {
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("✕", color = Color.White, fontSize = 22.sp, modifier = Modifier.clickable(onClick = onClose).padding(8.dp))
      }
      content()
    }
  }
}

@Composable
fun Sa4cToolsDialog(onClose: () -> Unit, onRun: (String) -> Unit) {
  val filesDir = LocalContext.current.filesDir
  val tools = remember { runCatching { readTools(filesDir) }.getOrDefault(emptyList()) }
  var query by remember { mutableStateOf("") }
  FullDialog("SA4C Tools (${tools.size})", onClose) {
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search") }, singleLine = true)
    TextButton(onClick = { onRun("sa update") }) { Text("⟳ Update list (sa update)") }
    if (tools.isEmpty()) Text("The list is empty. Run sa update, then open this page again.", color = Color.White)
    LazyColumn {
      tools.filter { it.cmd.contains(query, true) || it.sector.contains(query, true) }.groupBy { it.sector }.toSortedMap().forEach { (sector, list) ->
        item { Text("$sector (${list.size})", color = Color(0xFFFDE047), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp)) }
        items(list) { t ->
          val installed = File(filesDir, "usr/bin/${t.cmd}").exists()
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(t.cmd, color = Color.White, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f).padding(top = 14.dp))
            TextButton(onClick = { onRun(if (installed) "${t.cmd} --help" else "sa install ${t.pkg}") }) { Text(if (installed) "Help" else "Install") }
          }
        }
      }
    }
  }
}

/** assets/commands.txt: "# tab|sector" headings followed by "example|what it does" lines. */
@Composable
fun CommandGuideDialog(onClose: () -> Unit) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val lines = remember { context.assets.open("commands.txt").bufferedReader().readLines().filter { it.isNotBlank() } }
  val bangla = remember {
    context.assets.open("commands_bn.txt").bufferedReader().readLines().filter { '|' in it }
      .associate { it.substringBefore('|') to it.substringAfter('|') }
  }
  var useBangla by remember { mutableStateOf(true) }
  var tab by remember { mutableStateOf("SA4C") }
  var query by remember { mutableStateOf("") }
  val shown = remember(tab, query) {
    var current = ""
    lines.mapNotNull { l ->
      if (l.startsWith("# ")) { current = l.substring(2).substringBefore('|'); if (current == tab) l else null }
      else if (current == tab && l.contains(query, true)) l else null
    }
  }
  FullDialog("Command Guide", onClose) {
    Row { listOf("SA4C", "Linux/Kali").forEach { name -> FilterChip(tab == name, { tab = name }, { Text(name) }, Modifier.padding(end = 8.dp)) } }
    LanguageChips(useBangla) { useBangla = it }
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search commands") }, singleLine = true)
    LazyColumn {
      items(shown) { l ->
        if (l.startsWith("# ")) Text(l.substringAfter('|').let { if (useBangla) bangla[it] ?: it else it }, color = Color(0xFFFDE047), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
        else Column(Modifier.fillMaxWidth().clickable {
          clipboard.setText(AnnotatedString(l.substringBefore('|').replace('¦', '|')))
          Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
        }.padding(vertical = 6.dp)) {
          Text(l.substringBefore('|').replace('¦', '|'), color = Color(0xFF67E8F9), fontFamily = FontFamily.Monospace)
          val english = l.substringAfter('|')
          Text(if (useBangla) bangla[l.substringBefore('|')] ?: english else english, color = Color.White, fontSize = 13.sp)
        }
      }
    }
  }
}
