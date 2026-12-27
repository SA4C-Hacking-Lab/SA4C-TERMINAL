package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private val cyan = Color(0xFF22D3EE)
private val green = Color(0xFF22C55E)
private val gray = Color(0xFF94A3B8)
private val yellow = Color(0xFFFDE047)

private fun portColor(state: String) = if (state == "open") green else if ("filtered" in state) yellow else gray

@Composable
private fun Mono(text: String, color: Color = gray) = Text(text, color = color, fontFamily = FontFamily.Monospace, fontSize = 12.sp)

@Composable
private fun Card(content: @Composable () -> Unit) =
  Column(Modifier.fillMaxWidth().background(Color(0xFF0B1020), RoundedCornerShape(10.dp)).padding(10.dp)) { content() }

private fun title(h: NmapHost) = osIcon(h.os) + " " + h.address + if (h.name.isEmpty()) "" else "  (${h.name})"

/** The result tabs of Zenmap: Output, Ports/Hosts, Services, Host details, Topology and Scans. */
@Composable
internal fun NmapResults(scan: NmapScan?, log: String, folder: File, bangla: Boolean, onOpen: (NmapScan, String) -> Unit) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  fun t(bn: String, en: String) = if (bangla) bn else en
  var tab by rememberSaveable { mutableStateOf(0) }
  var query by rememberSaveable { mutableStateOf("") }
  var service by rememberSaveable { mutableStateOf("") }
  var selected by rememberSaveable { mutableStateOf("") }
  var order by rememberSaveable { mutableStateOf("port") }
  val comments = remember { context.getSharedPreferences("sa4c-nmap-comments", 0) }
  var message by remember { mutableStateOf("") }
  var version by remember { mutableStateOf(0) }
  var first by remember { mutableStateOf<File?>(null) }
  var differences by remember { mutableStateOf<List<String>?>(null) }
  var exporting by remember { mutableStateOf<File?>(null) }
  val files = remember(scan, version) { folder.listFiles().orEmpty().filter { it.extension == "xml" }.sortedByDescending { it.lastModified() } }

  fun output(file: File) = File(folder, file.nameWithoutExtension + ".txt").let { if (it.exists()) it.readText() else "" }
  fun load(file: File) = runCatching { parseNmap(file.readText()) }.onFailure { message = it.message.orEmpty() }.getOrNull()

  val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) runCatching {
      val text = context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
      val opened = parseNmap(text)
      folder.mkdirs()
      File(folder, "${System.currentTimeMillis()}.xml").writeText(text)
      version++
      onOpen(opened, "")
    }.onFailure { message = it.message.orEmpty() }
  }
  val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/xml")) { uri ->
    val file = exporting
    if (uri != null && file != null) runCatching {
      context.contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
    }.onFailure { message = it.message.orEmpty() }
  }
  val saveLog = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
    if (uri != null) runCatching { context.contentResolver.openOutputStream(uri)!!.use { it.write(log.toByteArray()) } }
      .onFailure { message = it.message.orEmpty() }
  }

  val saveAll = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
    if (uri != null) runCatching {
      ZipOutputStream(context.contentResolver.openOutputStream(uri)!!).use { zip ->
        files.forEach { zip.putNextEntry(ZipEntry(it.name)); zip.write(it.readBytes()); zip.closeEntry() }
      }
    }.onFailure { message = it.message.orEmpty() }
  }

  ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
    listOf("Output", "Ports / Hosts", "Services", "Host details", "Topology", "Scans").forEachIndexed { i, name ->
      Tab(tab == i, { tab = i }, text = { Text(name) })
    }
  }
  if (message.isNotEmpty()) Mono(message, yellow)
  if (tab in 1..4) {
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
      label = { Text(t("খুঁজুন (open:22  service:http  os:linux)", "Search (open:22  service:http  os:linux)")) })
    if (scan == null) Mono(t("এখনো কোনো ফলাফল নেই।", "No results yet."))
    else Text(t("${scan.hosts.size}টি ডিভাইস চালু", "${scan.hosts.size} host(s) up") + "  " + scan.started, color = yellow, fontSize = 12.sp)
  }
  val found = scan?.hosts.orEmpty().filter { matchesHost(it, query) }
  if (tab in 1..3 && found.size > 1) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      FilterChip(found.none { it.address == selected }, { selected = "" }, { Text(t("সব হোস্ট", "All hosts")) })
      found.forEach { h -> FilterChip(selected == h.address, { selected = h.address }, { Text(osIcon(h.os) + " " + h.address) }) }
    }
  }
  // Topology always shows every host; the other views follow the selection.
  val hosts = if (tab == 4 || found.none { it.address == selected }) found else found.filter { it.address == selected }

  when (tab) {
    0 -> {
      Row {
        TextButton(onClick = { clipboard.setText(AnnotatedString(log)) }) { Text(t("কপি", "Copy")) }
        TextButton(onClick = { saveLog.launch("nmap-output.txt") }) { Text(t("সেভ", "Save")) }
        TextButton(onClick = { nmapPrint(context, "<pre style=\"white-space:pre-wrap\">" + escapeHtml(log) + "</pre>") }) { Text(t("প্রিন্ট", "Print")) }
      }
      SelectionContainer {
        Text(buildAnnotatedString {
          log.lineSequence().forEach { line ->
            val color = when {
              line.startsWith("Nmap scan report") -> cyan
              "/tcp" in line || "/udp" in line || "/sctp" in line -> portColor(line.trim().split(Regex("\\s+")).getOrElse(1) { "" })
              else -> gray
            }
            withStyle(SpanStyle(color = color)) { append(line + "\n") }
          }
        }, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
      }
    }
    1 -> {
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("port", "state", "service").forEach { k -> FilterChip(order == k, { order = k }, { Text("↕ $k") }) }
      }
      hosts.forEach { h ->
      Card {
        Text(title(h), color = cyan, fontWeight = FontWeight.Bold)
        val sorted = when (order) { "state" -> h.ports.sortedBy { it.state }; "service" -> h.ports.sortedBy { it.service }; else -> h.ports }
        sorted.forEach { p ->
          Mono("${p.id}  ${p.state}  ${p.service}  [${p.reason}]", portColor(p.state))
          p.scripts.forEach { Mono("  $it") }
        }
      }
    }
    }
    2 -> {
      val names = hosts.flatMap { it.ports }.map { it.name }.filter { it.isNotEmpty() }.distinct().sorted()
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        names.forEach { n -> FilterChip(service == n, { service = n }, { Text(n) }) }
      }
      hosts.forEach { h ->
        h.ports.filter { it.name == service }.forEach { p -> Mono("${title(h)}  ${p.id}  ${p.state}  ${p.service}", portColor(p.state)) }
      }
    }
    3 -> hosts.forEach { h ->
      var open by rememberSaveable(h.address) { mutableStateOf(false) }
      Card {
        Text((if (open) "▼ " else "▶ ") + title(h), Modifier.fillMaxWidth().clickable { open = !open }, color = cyan, fontWeight = FontWeight.Bold)
        if (h.os.isNotEmpty()) Mono(h.os, green)
        if (open) {
          SelectionContainer { Column { h.details.forEach { Mono("${it.first}: ${it.second}") } } }
          var note by remember(h.address) { mutableStateOf(comments.getString(h.address, "").orEmpty()) }
          OutlinedTextField(note, { note = it; comments.edit().putString(h.address, it).apply() }, Modifier.fillMaxWidth(), label = { Text(t("মন্তব্য", "Comment")) })
        }
      }
    }
    4 -> if (hosts.isNotEmpty()) NmapTopology(hosts, bangla, selected) { selected = it }
    5 -> {
      Row {
        TextButton(onClick = { importer.launch(arrayOf("*/*")) }) { Text(t("XML খুলুন", "Open XML")) }
        TextButton(onClick = { onOpen(mergeScans(files.asReversed().mapNotNull { load(it) }), "") }, enabled = files.isNotEmpty()) {
          Text(t("সব একত্র করুন", "Combine all"))
        }
        TextButton(onClick = { saveAll.launch("nmap-scans.zip") }, enabled = files.isNotEmpty()) { Text(t("সব সেভ", "Save all")) }
      }
      differences?.let { d -> Card { if (d.isEmpty()) Mono(t("কোনো পার্থক্য নেই।", "No differences.")) else d.forEach { Mono(it, yellow) } } }
      OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t("সেভ করা স্ক্যানে খুঁজুন", "Search saved scans")) })
      files.forEach { file ->
        val saved = remember(file) { runCatching { parseNmap(file.readText()) }.getOrNull() }
        val shown = query.isBlank() || saved?.command?.contains(query.trim(), true) == true || saved?.hosts?.any { matchesHost(it, query) } == true
        if (shown) Card {
          Mono("${saved?.started.orEmpty()}  •  ${saved?.hosts?.size ?: 0} host(s)", cyan)
          Mono(saved?.command ?: file.name)
          Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick = { load(file)?.let { onOpen(it, output(file)); tab = 1 } }) { Text(t("খুলুন", "Open")) }
            TextButton(onClick = { exporting = file; export.launch(file.name) }) { Text(t("এক্সপোর্ট", "Export")) }
            TextButton(onClick = {
              val old = first
              if (old == null || old == file) { first = file; message = t("এবার অন্য স্ক্যানে তুলনা চাপুন।", "Now tap Compare on another scan.") }
              else {
                val pair = listOf(old, file).sortedBy { it.lastModified() }.mapNotNull { load(it) }
                if (pair.size == 2) differences = diffScans(pair[0], pair[1])
                first = null
                message = ""
              }
            }) { Text(t("তুলনা", "Compare")) }
            TextButton(onClick = { file.delete(); File(folder, file.nameWithoutExtension + ".txt").delete(); if (first == file) first = null; version++ }) { Text(t("মুছুন", "Remove")) }
          }
        }
      }
    }
  }
}
