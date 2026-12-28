package com.example.ui.screens

import android.content.Intent
import android.net.Uri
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

private fun statusColor(code: Int) = Color(if (code < 300) 0xFF22C55E else if (code < 400) 0xFF22D3EE else if (code < 500) 0xFFFDE047 else 0xFFEF4444)

/** Results, output and history of ffuf runs. [onDeeper] puts a found address back as the target. */
@Composable
internal fun FfufResults(bangla: Boolean, onDeeper: (String) -> Unit) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  fun t(bn: String, en: String) = if (bangla) bn else en
  var tab by rememberSaveable { mutableStateOf(0) }
  var query by rememberSaveable { mutableStateOf("") }
  var code by rememberSaveable { mutableStateOf(0) }
  var sort by rememberSaveable { mutableStateOf("found") }
  var version by remember { mutableStateOf(0) }
  var message by remember { mutableStateOf("") }
  val job = FfufJobs.current
  val all = job?.hits?.toList().orEmpty()
  val filtered = all.filter { (code == 0 || it.status == code) && (it.input + " " + it.url).contains(query, true) }
  val shown = when (sort) {
    "status" -> filtered.sortedBy { it.status }
    "size" -> filtered.sortedByDescending { it.length }
    "words" -> filtered.sortedByDescending { it.words }
    "lines" -> filtered.sortedByDescending { it.lines }
    "time" -> filtered.sortedByDescending { it.ms }
    else -> filtered
  }
  val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
    if (uri != null) runCatching { context.contentResolver.openOutputStream(uri)!!.use { it.write(ffufCsv(shown).toByteArray()) } }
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
      FilterChip(code == 0, { code = 0 }, { Text(t("সব", "All")) })
      all.map { it.status }.distinct().sorted().forEach { c -> FilterChip(code == c, { code = c }, { Text("$c") }) }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      listOf("found", "status", "size", "words", "lines", "time").forEach { k -> FilterChip(sort == k, { sort = k }, { Text("↕ $k") }) }
    }
    Row {
      TextButton(onClick = { clipboard.setText(AnnotatedString(shown.joinToString("\n") { it.url })) }) { Text(t("সব URL কপি", "Copy URLs")) }
      TextButton(onClick = { export.launch("ffuf-results.csv") }) { Text("CSV") }
      TextButton(onClick = {
        nmapPrint(context, "<pre style=\"white-space:pre-wrap\">" + escapeHtml(shown.joinToString("\n") { "${it.status}  ${it.length}  ${it.url}" }) + "</pre>")
      }) { Text(t("প্রিন্ট", "Print")) }
    }
    shown.take(300).forEach { h ->
      Column(Modifier.fillMaxWidth().background(Color(0xFF0B1020)).padding(8.dp)) {
        Text("${h.status}  ${h.input}", color = statusColor(h.status), fontFamily = FontFamily.Monospace, fontSize = 13.sp)
        SelectionContainer { Text(h.url + if (h.redirect.isEmpty()) "" else "  → " + h.redirect, color = Color.White, fontSize = 12.sp) }
        Text("size ${h.length} • words ${h.words} • lines ${h.lines} • ${h.ms} ms ${h.type}", color = Color(0xFF94A3B8), fontSize = 11.sp)
        if (h.scraper.isNotEmpty()) SelectionContainer { Text("scraper: " + h.scraper, color = Color(0xFFC4B5FD), fontSize = 11.sp) }
        if (h.resultFile.isNotEmpty()) SelectionContainer { Text("-od file: " + h.resultFile, color = Color(0xFF94A3B8), fontSize = 11.sp) }
        Row {
          TextButton(onClick = { clipboard.setText(AnnotatedString(h.url)) }) { Text(t("কপি", "Copy")) }
          TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(h.url))) }.onFailure { message = it.message.orEmpty() } }) { Text(t("খুলুন", "Open")) }
          TextButton(onClick = { onDeeper(h.url.trimEnd('/') + "/FUZZ") }) { Text(t("ভেতরে খোঁজো", "Fuzz inside")) }
        }
      }
    }
    if (shown.size > 300) Text(t("প্রথম ৩০০টা দেখানো হচ্ছে; CSV-তে সব আছে।", "Showing 300; CSV has all."), color = Color(0xFF94A3B8), fontSize = 11.sp)
  }
  if (tab == 1) {
    TextButton(onClick = { clipboard.setText(AnnotatedString(job?.log.orEmpty())) }) { Text(t("কপি", "Copy")) }
    SelectionContainer { Text(job?.log.orEmpty(), color = Color(0xFF94A3B8), fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
  }
  if (tab == 2) {
    val files = remember(version, job?.running) { File(context.filesDir, "ffuf-runs").listFiles().orEmpty().sortedByDescending { it.name } }
    files.take(50).forEach { file ->
      val title = remember(file, version) { runCatching { file.bufferedReader().use { it.readLine() } }.getOrNull().orEmpty() }
      Text(title, color = Color.White, fontSize = 12.sp, maxLines = 3)
      Row {
        TextButton(onClick = { runCatching { FfufJobs.load(file) }.onSuccess { FfufJobs.current = it; tab = 0 }.onFailure { message = it.message.orEmpty() } }) { Text(t("খুলুন", "Open")) }
        TextButton(onClick = { file.delete(); version++ }) { Text(t("মুছুন", "Delete")) }
      }
    }
  }
}
