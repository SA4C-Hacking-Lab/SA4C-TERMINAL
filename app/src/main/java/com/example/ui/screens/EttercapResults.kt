package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val yellow = Color(0xFFFDE047)
private val gray = Color(0xFF94A3B8)

@Composable
private fun Card(content: @Composable () -> Unit) =
  Column(Modifier.fillMaxWidth().background(Color(0xFF0B1020), RoundedCornerShape(10.dp)).padding(10.dp)) { content() }

@Composable
internal fun EttercapResults(log: String, findings: List<EttercapFinding>, bangla: Boolean) {
  val clipboard = LocalClipboardManager.current
  fun t(bn: String, en: String) = if (bangla) bn else en
  var tab by rememberSaveable { mutableStateOf(0) }

  ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
    listOf(t("ফাইন্ডিংস (${findings.size})", "Findings (${findings.size})"), t("আউটপুট", "Output")).forEachIndexed { i, name ->
      Tab(tab == i, { tab = i }, text = { Text(name) })
    }
  }

  when (tab) {
    0 -> {
      if (findings.isEmpty()) Text(t("কোনো cleartext তথ্য পাওয়া যায়নি (অথবা এখনো চালানো হয়নি)।", "No cleartext info found (or nothing run yet)."), color = gray, fontSize = 12.sp)
      else findings.forEach { f ->
        Card {
          Text("${f.proto}  —  ${f.hostPort}", color = yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
          Text(f.detail, color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        }
      }
    }
    1 -> {
      TextButton(onClick = { clipboard.setText(AnnotatedString(log)) }) { Text(t("কপি", "Copy")) }
      SelectionContainer {
        Text(log.ifBlank { t("এখনো কোনো আউটপুট নেই।", "No output yet.") }, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = gray)
      }
    }
  }
}
