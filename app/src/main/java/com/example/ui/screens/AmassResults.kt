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

private fun tagColor(tag: String) = Color(
  when (tag) {
    "dns" -> 0xFF22C55E
    "cert" -> 0xFF22D3EE
    "archive" -> 0xFFA78BFA
    "api", "scrape" -> 0xFFFDE047
    "axfr", "brute" -> 0xFFF97316
    else -> 0xFF94A3B8
  },
)

/** Results, output and history of amass runs. [onDeeper] puts a found name back as the target domain. */
@Composable
internal fun AmassResults(bangla: Boolean, onDeeper: (String) -> Unit) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  fun t(bn: String, en: String) = if (bangla) bn else en
  var tab by rememberSaveable { mutableStateOf(0) }
  var query by rememberSaveable { mutableStateOf("") }
  var tagFilter by rememberSaveable { mutableStateOf("") }
  var sort by rememberSaveable { mutableStateOf("found") }
  var version by remember { mutableStateOf(0) }
  var message by remember { mutableStateOf("") }
  val job = AmassJobs.current
  val all = job?.hits?.toList().orEmpty()
  val filtered = all.filter { (tagFilter.isEmpty() || it.tag == tagFilter) && it.name.contains(query, true) }
  val shown = when (sort) {
    "name" -> filtered.sortedBy { it.name }
    "tag" -> filtered.sortedBy { it.tag }
    "ip" -> filtered.sortedByDescending { it.addrs.size }
    else -> filtered
  }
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
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t("নামে খুঁজুন", "Search names")) })
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      FilterChip(tagFilter.isEmpty(), { tagFilter = "" }, { Text(t("সব", "All")) })
      all.map { it.tag }.distinct().filter { it.isNotEmpty() }.sorted().forEach { g -> FilterChip(tagFilter == g, { tagFilter = g }, { Text(g) }) }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      listOf("found", "name", "tag", "ip").forEach { k -> FilterChip(sort == k, { sort = k }, { Text("↕ $k") }) }
    }
    Row {
      TextButton(onClick = { clipboard.setText(AnnotatedString(shown.joinToString("\n") { it.name })) }) { Text(t("সব নাম কপি", "Copy names")) }
      TextButton(onClick = { export.launch("amass-results.csv") }) { Text("CSV") }
      TextButton(onClick = {
        nmapPrint(context, "<pre style=\"white-space:pre-wrap\">" + escapeHtml(shown.joinToString("\n") { "${it.name}  ${it.addrs.joinToString(", ") { a -> a.ip }}" }) + "</pre>")
      }) { Text(t("প্রিন্ট", "Print")) }
    }
    shown.take(300).forEach { h ->
      Column(Modifier.fillMaxWidth().background(Color(0xFF0B1020)).padding(8.dp)) {
        SelectionContainer { Text(h.name, color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 13.sp) }
        if (h.tag.isNotEmpty() || h.sources.isNotEmpty()) {
          Text(listOfNotNull(h.tag.takeIf { it.isNotEmpty() }, h.sources.takeIf { it.isNotEmpty() }?.joinToString(",")).joinToString("  •  "), color = tagColor(h.tag), fontSize = 11.sp)
        }
        if (h.addrs.isNotEmpty()) {
          Text(h.addrs.joinToString("   ") { a -> a.ip + (if (a.asn != 0L) " (AS${a.asn}${if (a.desc.isNotEmpty()) " ${a.desc}" else ""})" else "") }, color = Color(0xFF94A3B8), fontSize = 11.sp)
        }
        Row {
          TextButton(onClick = { clipboard.setText(AnnotatedString(h.name)) }) { Text(t("কপি", "Copy")) }
          TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://" + h.name))) }.onFailure { message = it.message.orEmpty() } }) { Text(t("খুলুন", "Open")) }
          TextButton(onClick = { onDeeper(h.name) }) { Text(t("এটাতে আরও খোঁজো", "Enumerate this")) }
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
    val files = remember(version, job?.running) { File(context.filesDir, "amass-runs").listFiles().orEmpty().filter { it.name.endsWith(".jsonl") && !it.name.endsWith(".out.jsonl") }.sortedByDescending { it.name } }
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
