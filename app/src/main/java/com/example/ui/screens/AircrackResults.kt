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
private fun Card(content: @Composable () -> Unit) =
  Column(Modifier.fillMaxWidth().background(Color(0xFF0B1020), RoundedCornerShape(10.dp)).padding(10.dp)) { content() }

/** Networks / Output / Crack. [onPick] is called with a listed AP's bssid when the person taps it. */
@Composable
internal fun AircrackResults(log: String, aps: List<AircrackAp>, crack: AircrackCrackResult?, bangla: Boolean, onPick: (AircrackAp) -> Unit) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  fun t(bn: String, en: String) = if (bangla) bn else en
  var tab by rememberSaveable { mutableStateOf(0) }

  ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
    listOf(t("নেটওয়ার্ক (${aps.size})", "Networks (${aps.size})"), t("আউটপুট", "Output"), t("ক্র্যাক ফলাফল", "Crack result")).forEachIndexed { i, name ->
      Tab(tab == i, { tab = i }, text = { Text(name) })
    }
  }

  when (tab) {
    0 -> {
      if (aps.isEmpty()) Text(t("এখনো কোনো নেটওয়ার্ক তালিকাভুক্ত হয়নি — আগে ফাইল দেখুন।", "No networks listed yet — view the file first."), color = gray, fontSize = 12.sp)
      else aps.forEach { ap ->
        Card {
          Text(ap.essid.ifBlank { t("(নাম লুকানো)", "(hidden)") }, color = cyan, fontWeight = FontWeight.Bold)
          Text(ap.bssid, color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
          Text(ap.encryption, color = if (ap.hasHandshake) green else gray, fontSize = 12.sp)
          Row {
            TextButton(onClick = { onPick(ap) }) { Text(t("এটা বেছে নিন", "Use this one")) }
            TextButton(onClick = { clipboard.setText(AnnotatedString(ap.bssid)) }) { Text(t("কপি", "Copy")) }
          }
        }
      }
    }
    1 -> {
      TextButton(onClick = { clipboard.setText(AnnotatedString(log)) }) { Text(t("কপি", "Copy")) }
      SelectionContainer {
        Text(log.ifBlank { t("এখনো কোনো আউটপুট নেই।", "No output yet.") }, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = gray)
      }
    }
    2 -> {
      when {
        crack == null -> Text(t("এখনো ক্র্যাক চালানো হয়নি।", "Nothing cracked yet."), color = gray, fontSize = 12.sp)
        crack.found -> Card {
          Text(t("🔓 কী পাওয়া গেছে!", "🔓 Key found!"), color = green, fontWeight = FontWeight.Bold)
          SelectionContainer { Text(crack.key, color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 15.sp) }
          TextButton(onClick = { clipboard.setText(AnnotatedString(crack.key)) }) { Text(t("কপি", "Copy")) }
        }
        crack.notInDictionary -> Text(t("এই ওয়ার্ডলিস্টে পাসওয়ার্ড পাওয়া যায়নি।", "Passphrase not in this dictionary."), color = yellow, fontSize = 13.sp)
        else -> Text(t("এখনো চলছে বা শেষ হয়নি — আউটপুট ট্যাব দেখুন।", "Still running or inconclusive — check the Output tab."), color = gray, fontSize = 12.sp)
      }
    }
  }
}
