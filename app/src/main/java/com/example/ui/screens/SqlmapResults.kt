package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val cyan = Color(0xFF22D3EE)
private val green = Color(0xFF22C55E)
private val gray = Color(0xFF94A3B8)
private val yellow = Color(0xFFFDE047)

@Composable
private fun Mono(text: String, color: Color = gray) = Text(text, color = color, fontFamily = FontFamily.Monospace, fontSize = 12.sp)

@Composable
private fun Card(content: @Composable () -> Unit) =
  Column(Modifier.fillMaxWidth().background(Color(0xFF0B1020), RoundedCornerShape(10.dp)).padding(10.dp)) { content() }

/** Output / Summary / Dumps — lighter than NmapResults since sqlmap gives no XML report to parse. */
@Composable
internal fun SqlmapResults(scan: SqlmapScan?, log: String, bangla: Boolean) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  fun t(bn: String, en: String) = if (bangla) bn else en
  var tab by rememberSaveable { mutableStateOf(0) }
  var openDb by rememberSaveable { mutableStateOf("") }

  ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
    listOf(t("আউটপুট", "Output"), t("সারাংশ", "Summary"), t("ডাম্প", "Dumps")).forEachIndexed { i, name ->
      Tab(tab == i, { tab = i }, text = { Text(name) })
    }
  }

  when (tab) {
    0 -> {
      Row {
        TextButton(onClick = { clipboard.setText(AnnotatedString(log)) }) { Text(t("কপি", "Copy")) }
        TextButton(onClick = { nmapPrint(context, "<pre style=\"white-space:pre-wrap\">" + escapeHtml(log) + "</pre>") }) { Text(t("প্রিন্ট", "Print")) }
      }
      SelectionContainer {
        Text(log.ifBlank { t("এখনো কোনো আউটপুট নেই।", "No output yet.") }, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = gray)
      }
    }
    1 -> {
      if (scan == null) {
        Mono(t("এখনো কোনো ফলাফল নেই।", "No results yet."))
      } else {
        Card {
          if (scan.dbms.isNotEmpty()) Mono(t("DBMS: ", "DBMS: ") + scan.dbms, cyan)
          if (scan.currentUser.isNotEmpty()) Mono(t("বর্তমান ইউজার: ", "Current user: ") + scan.currentUser)
          if (scan.currentDb.isNotEmpty()) Mono(t("বর্তমান ডাটাবেস: ", "Current database: ") + scan.currentDb)
          scan.isDba?.let { Mono(t("DBA: ", "DBA: ") + if (it) t("হ্যাঁ", "yes") else t("না", "no"), if (it) green else gray) }
          if (scan.dbms.isEmpty() && scan.currentUser.isEmpty() && scan.currentDb.isEmpty() && scan.isDba == null) {
            Mono(t("এখনো কোনো তথ্য পাওয়া যায়নি — আউটপুট ট্যাব দেখুন।", "No facts parsed yet — check the Output tab."))
          }
        }
        if (scan.databases.isNotEmpty()) {
          Text(t("ডাটাবেস (${scan.databases.size})", "Databases (${scan.databases.size})"), color = yellow, fontWeight = FontWeight.Bold)
          scan.databases.forEach { dbName ->
            val tables = scan.tables[dbName].orEmpty()
            Card {
              Text(
                (if (openDb == dbName) "▼ " else "▶ ") + dbName,
                Modifier.fillMaxWidth().clickable { openDb = if (openDb == dbName) "" else dbName },
                color = cyan, fontWeight = FontWeight.Bold,
              )
              if (openDb == dbName) {
                if (tables.isEmpty()) Mono(t("টেবিলের তালিকা নেই — --tables দিয়ে স্ক্যান করুন।", "No table list — scan with --tables."))
                else tables.forEach { Mono("• $it") }
              }
            }
          }
        }
      }
    }
    2 -> {
      if (scan == null || scan.dumps.isEmpty()) {
        Mono(t("কোনো ডাম্প নেই — Enumeration ট্যাবে --dump বেছে নিন।", "No dumps — pick --dump in the Enumeration tab."))
      } else {
        scan.dumps.forEach { d ->
          Card {
            Text("${d.database}.${d.table}", color = cyan, fontWeight = FontWeight.Bold)
            Row {
              TextButton(onClick = { clipboard.setText(AnnotatedString(d.block)) }) { Text(t("কপি", "Copy")) }
            }
            SelectionContainer { Mono(d.block) }
          }
        }
      }
    }
  }
}
