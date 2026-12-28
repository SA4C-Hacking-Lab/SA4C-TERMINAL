package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

/** Results grouped by name (a tree), raw output and history. [onTarget] puts a found name back as the domain. */
@Composable
internal fun AmassResults(bangla: Boolean, onTarget: (String) -> Unit) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  fun t(bn: String, en: String) = if (bangla) bn else en
  var tab by rememberSaveable { mutableStateOf(0) }
  var query by rememberSaveable { mutableStateOf("") }
  var relation by rememberSaveable { mutableStateOf("") }
  var sorted by rememberSaveable { mutableStateOf(false) }
  var version by remember { mutableStateOf(0) }
  var message by remember { mutableStateOf("") }
  val job = AmassJobs.current
  val all = job?.rows?.toList().orEmpty()
  val shown = all.filter { (relation.isEmpty() || it.relation == relation) && it.text().contains(query, true) }
  val grouped = shown.groupBy { it.name }.toList().let { g -> if (sorted) g.sortedBy { it.first } else g }
  val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
    if (uri != null) runCatching { context.contentResolver.openOutputStream(uri)!!.use { it.write(amassCsv(shown).toByteArray()) } }
      .onFailure { message = it.message.orEmpty() }
  }

  ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
    listOf(t("ফলাফল (${all.size})", "Results (${all.size})"), t("আউটপুট", "Output"), t("ইতিহাস", "History")).forEachIndexed { i, name ->
      Tab(tab == i, { tab = i }, text = { Text(name) })
    }
  }
  if (message.isNotEmpty()) Text(message, color = Color(0xFFFDE047))
  if (tab == 0) {
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t("ফলাফলে খুঁজুন", "Search results")) })
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      FilterChip(relation.isEmpty(), { relation = "" }, { Text(t("সব", "All")) })
      all.map { it.relation }.filter { it.isNotEmpty() }.distinct().forEach { r -> FilterChip(relation == r, { relation = r }, { Text(r) }) }
      FilterChip(sorted, { sorted = !sorted }, { Text("↕ A-Z") })
    }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
      TextButton(onClick = { clipboard.setText(AnnotatedString(grouped.joinToString("\n") { it.first })) }) { Text(t("সব নাম কপি", "Copy names")) }
      TextButton(onClick = { export.launch("amass-results.csv") }) { Text("CSV") }
      TextButton(onClick = {
        nmapPrint(context, "<pre style=\"white-space:pre-wrap\">" + escapeHtml(shown.joinToString("\n") { it.text() }) + "</pre>")
      }) { Text(t("প্রিন্ট", "Print")) }
    }
    grouped.take(300).forEach { (name, rows) ->
      Column(Modifier.fillMaxWidth().background(Color(0xFF0B1020)).padding(8.dp)) {
        SelectionContainer { Text(name + "  " + rows.first().type, color = Color(0xFF22C55E), fontSize = 13.sp) }
        rows.filter { it.relation.isNotEmpty() }.forEach { r ->
          SelectionContainer {
            Text("└─ ${r.relation} → ${r.target}  (${r.targetType})", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
          }
        }
        Row {
          TextButton(onClick = { clipboard.setText(AnnotatedString(name)) }) { Text(t("কপি", "Copy")) }
          if (rows.first().type == "FQDN" || rows.first().type == "Name") {
            TextButton(onClick = { onTarget(name.substringBefore(' ')) }) { Text(t("টার্গেট করো", "Use as target")) }
          }
        }
      }
    }
    if (grouped.size > 300) Text(t("প্রথম ৩০০টা দেখানো হচ্ছে; CSV-তে সব আছে।", "Showing 300; CSV has all."), color = Color(0xFF94A3B8), fontSize = 11.sp)
  }
  if (tab == 1) {
    TextButton(onClick = { clipboard.setText(AnnotatedString(job?.log.orEmpty())) }) { Text(t("কপি", "Copy")) }
    SelectionContainer { Text(job?.log.orEmpty(), color = Color(0xFF94A3B8), fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
  }
  if (tab == 2) {
    val files = remember(version, job?.running) { File(context.filesDir, "amass-runs").listFiles().orEmpty().sortedByDescending { it.name } }
    files.take(50).forEach { file ->
      val title = remember(file, version) { runCatching { file.bufferedReader().use { it.readLine() } }.getOrNull().orEmpty() }
      Text(title, color = Color.White, fontSize = 12.sp, maxLines = 3)
      Row {
        TextButton(onClick = { runCatching { AmassJobs.load(file) }.onSuccess { AmassJobs.current = it; tab = 0 }.onFailure { message = it.message.orEmpty() } }) { Text(t("খুলুন", "Open")) }
        TextButton(onClick = { file.delete(); version++ }) { Text(t("মুছুন", "Delete")) }
      }
    }
  }
}
