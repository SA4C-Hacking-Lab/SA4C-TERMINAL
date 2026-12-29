package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val cyan = Color(0xFF22D3EE)
private val gray = Color(0xFF94A3B8)

@Composable
private fun Card(content: @Composable () -> Unit) =
  Column(Modifier.fillMaxWidth().background(Color(0xFF0B1020), RoundedCornerShape(10.dp)).padding(10.dp)) { content() }

/** Packets / Report / Output. [reportLabel] names which -z report (if any) produced the current job's log. */
@Composable
internal fun WiresharkResults(log: String, packets: List<TsharkPacket>, reportLabel: String?, bangla: Boolean) {
  val clipboard = LocalClipboardManager.current
  fun t(bn: String, en: String) = if (bangla) bn else en
  var tab by rememberSaveable { mutableStateOf(0) }

  ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
    listOf(t("প্যাকেট (${packets.size})", "Packets (${packets.size})"), t("রিপোর্ট", "Report"), t("আউটপুট", "Output")).forEachIndexed { i, name ->
      Tab(tab == i, { tab = i }, text = { Text(name) })
    }
  }

  when (tab) {
    0 -> {
      if (packets.isEmpty()) Text(t("এখনো কোনো প্যাকেট তালিকাভুক্ত হয়নি।", "No packets listed yet."), color = gray, fontSize = 12.sp)
      else packets.take(500).forEach { p ->
        Card {
          Row { Text("#${p.no}  ", color = gray, fontFamily = FontFamily.Monospace, fontSize = 11.sp); Text(p.proto, color = cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
          Text("${p.src} → ${p.dst}", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
          Text(p.info, color = gray, fontSize = 11.sp)
        }
      }
      if (packets.size > 500) Text(t("আরও আছে — পুরোটা আউটপুট ট্যাবে।", "There's more — see the Output tab for all of it."), color = gray, fontSize = 11.sp)
    }
    1 -> {
      if (reportLabel == null) Text(t("আগে একটা রিপোর্ট চালান।", "Run a report first."), color = gray, fontSize = 12.sp)
      else {
        Text(reportLabel, color = cyan, fontWeight = FontWeight.Bold)
        SelectionContainer { Text(log.ifBlank { t("কোনো আউটপুট নেই।", "No output.") }, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Color.White) }
      }
    }
    2 -> {
      TextButton(onClick = { clipboard.setText(AnnotatedString(log)) }) { Text(t("কপি", "Copy")) }
      SelectionContainer {
        Text(log.ifBlank { t("এখনো কোনো আউটপুট নেই।", "No output yet.") }, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = gray)
      }
    }
  }
}
