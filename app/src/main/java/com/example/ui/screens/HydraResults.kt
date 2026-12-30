package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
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

/** Results (found logins only — already separated from the noise of attempts), output and history of Hydra runs. */
@Composable
internal fun HydraResults(bangla: Boolean) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  fun t(bn: String, en: String) = if (bangla) bn else en
  var tab by rememberSaveable { mutableStateOf(0) }
  var version by remember { mutableStateOf(0) }
  var message by remember { mutableStateOf("") }
  val job = HydraJobs.current
  val hits = job?.hits?.toList().orEmpty()
  val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
    if (uri != null) runCatching { context.contentResolver.openOutputStream(uri)!!.use { it.write(hydraCsv(hits).toByteArray()) } }
      .onFailure { message = it.message.orEmpty() }
  }

  ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
    listOf(t("পাওয়া লগইন (${hits.size})", "Found logins (${hits.size})"), t("আউটপুট", "Output"), t("ইতিহাস", "History")).forEachIndexed { i, name ->
      Tab(tab == i, { tab = i }, text = { Text(name) })
    }
  }
  if (message.isNotEmpty()) Text(message, color = Color(0xFFFDE047))
  if (tab == 0) {
    if (hits.isEmpty()) Text(t("এখনো কোনো লগইন মেলেনি।", "No login found yet."), color = Color(0xFF94A3B8), fontSize = 12.sp)
    Row {
      TextButton(onClick = { clipboard.setText(AnnotatedString(hits.joinToString("\n") { "${it.login}:${it.password}" })) }) { Text(t("কপি", "Copy")) }
      TextButton(onClick = { export.launch("hydra-results.csv") }) { Text("CSV") }
      TextButton(onClick = {
        nmapPrint(context, "<pre style=\"white-space:pre-wrap\">" + escapeHtml(hits.joinToString("\n") {
          "${it.protocol}  ${it.host}:${it.port}  ${it.login} : ${it.password}"
        }) + "</pre>")
      }) { Text(t("প্রিন্ট", "Print")) }
    }
    hits.forEach { h ->
      Column(Modifier.fillMaxWidth().background(Color(0xFF0B1020)).padding(8.dp)) {
        Text("${h.protocol.uppercase()}  ${h.host}:${h.port}", color = Color(0xFF22C55E), fontFamily = FontFamily.Monospace, fontSize = 13.sp)
        SelectionContainer { Text("${h.login}  :  ${h.password}", color = Color.White, fontSize = 13.sp, fontFamily = FontFamily.Monospace) }
        TextButton(onClick = { clipboard.setText(AnnotatedString("${h.login}:${h.password}")) }) { Text(t("কপি", "Copy")) }
      }
    }
  }
  if (tab == 1) {
    TextButton(onClick = { clipboard.setText(AnnotatedString(job?.log.orEmpty())) }) { Text(t("কপি", "Copy")) }
    SelectionContainer { Text(job?.log.orEmpty(), color = Color(0xFF94A3B8), fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
  }
  if (tab == 2) {
    val files = remember(version, job?.running) { File(context.filesDir, "hydra-runs").listFiles().orEmpty().sortedByDescending { it.name } }
    files.take(50).forEach { file ->
      val title = remember(file, version) { runCatching { file.bufferedReader().use { it.readLine() } }.getOrNull().orEmpty().substringAfter('\t') }
      Text(title, color = Color.White, fontSize = 12.sp, maxLines = 3)
      Row {
        TextButton(onClick = { runCatching { HydraJobs.load(file) }.onSuccess { HydraJobs.current = it; tab = 0 }.onFailure { message = it.message.orEmpty() } }) { Text(t("খুলুন", "Open")) }
        TextButton(onClick = { file.delete(); version++ }) { Text(t("মুছুন", "Delete")) }
      }
    }
  }
}
