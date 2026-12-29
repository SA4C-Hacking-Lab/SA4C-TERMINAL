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
private val red = Color(0xFFF87171)

@Composable
private fun Mono(text: String, color: Color = gray) = Text(text, color = color, fontFamily = FontFamily.Monospace, fontSize = 12.sp)

@Composable
private fun Card(content: @Composable () -> Unit) =
  Column(Modifier.fillMaxWidth().background(Color(0xFF0B1020), RoundedCornerShape(10.dp)).padding(10.dp)) { content() }

/**
 * Search / Options / Info / Payloads / Targets / Output / Sessions. [onPick] is called with a module
 * path chosen from search results; [onPickPayload] and [onPickTarget] set PAYLOAD/TARGET the same way.
 * Every tab here reads whatever msfconsole just printed for the module in use, so none of it is
 * written per-module — the same six tabs work for any of the thousands of modules in msfconsole.
 */
@Composable
internal fun MetasploitResults(
  log: String,
  searchHits: List<MsfSearchHit>,
  options: List<MsfOption>,
  payloads: List<MsfSearchHit>,
  targets: List<MsfTarget>,
  info: MsfInfo?,
  bangla: Boolean,
  onPick: (String, String) -> Unit,
  onPickPayload: (String) -> Unit,
  onPickTarget: (String) -> Unit,
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  fun t(bn: String, en: String) = if (bangla) bn else en
  var tab by rememberSaveable { mutableStateOf(0) }
  val failure = parseMsfFailure(log)

  ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
    listOf(
      t("সার্চ ফলাফল (${searchHits.size})", "Search results (${searchHits.size})"),
      t("অপশন (${options.size})", "Options (${options.size})"),
      t("তথ্য", "Info"),
      t("পেলোড (${payloads.size})", "Payloads (${payloads.size})"),
      t("টার্গেট (${targets.size})", "Targets (${targets.size})"),
      t("আউটপুট", "Output"),
      t("সেশন (${MetasploitJobs.sessions.size})", "Sessions (${MetasploitJobs.sessions.size})"),
    ).forEachIndexed { i, name -> Tab(tab == i, { tab = i }, text = { Text(name) }) }
  }

  when (tab) {
    0 -> {
      if (searchHits.isEmpty()) Mono(t("এখনো সার্চ করা হয়নি, বা কিছু পাওয়া যায়নি।", "Nothing searched yet, or no matches."))
      else searchHits.take(100).forEach { h ->
        Card {
          Text(h.module, color = cyan, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold)
          Mono(listOfNotNull(
            h.rank.takeIf { it.isNotEmpty() }?.let { t("র‍্যাংক: $it", "rank: $it") },
            h.disclosureDate.takeIf { it != "-" }?.let { t("প্রকাশ: $it", "disclosed: $it") },
            t("Check: ${h.check}", "Check: ${h.check}"),
          ).joinToString("  •  "))
          if (h.description.isNotEmpty()) Mono(h.description, Color.White.copy(alpha = 0.8f))
          Row {
            val kind = h.module.substringBefore('/')
            val path = h.module.substringAfter('/')
            TextButton(onClick = { onPick(kind, path) }) { Text(t("বেছে নিন", "Use this")) }
            TextButton(onClick = { clipboard.setText(AnnotatedString(h.module)) }) { Text(t("কপি", "Copy")) }
          }
        }
      }
    }
    1 -> {
      if (options.isEmpty()) Mono(t("আগে একটা মডিউল বেছে নিয়ে অপশন দেখুন।", "Pick a module first to see its options."))
      else options.forEach { o ->
        Card {
          Row {
            Text(o.name, color = if (o.required) yellow else Color.White, fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (o.required) Text("  " + t("আবশ্যক", "required"), color = yellow, fontSize = 11.sp)
          }
          if (o.current.isNotEmpty()) Mono(t("বর্তমান মান: ", "current: ") + o.current, green)
          if (o.description.isNotEmpty()) Mono(o.description)
        }
      }
    }
    2 -> {
      if (info == null || info.name.isEmpty()) Mono(t("আগে একটা মডিউল বেছে নিয়ে \"তথ্য\" চাপুন।", "Pick a module first and tap \"Info\"."))
      else Card {
        Text(info.name, color = cyan, fontWeight = FontWeight.Bold)
        listOfNotNull(
          info.platform.takeIf { it.isNotEmpty() }?.let { "Platform: $it" },
          info.rank.takeIf { it.isNotEmpty() }?.let { t("র‍্যাংক: $it", "Rank: $it") },
          info.privileged.takeIf { it.isNotEmpty() }?.let { t("প্রিভিলেজড: $it", "Privileged: $it") },
          info.disclosureDate.takeIf { it.isNotEmpty() }?.let { t("প্রকাশ: $it", "Disclosed: $it") },
        ).forEach { Mono(it) }
        if (info.description.isNotEmpty()) { Text(t("বর্ণনা", "Description"), color = Color.White, fontWeight = FontWeight.Bold); Mono(info.description) }
      }
    }
    3 -> {
      if (payloads.isEmpty()) Mono(t("আগে একটা মডিউল বেছে নিয়ে \"পেলোড দেখুন\" চাপুন।", "Pick a module first and tap \"Show payloads\"."))
      else payloads.take(100).forEach { p ->
        Card {
          Text(p.module, color = cyan, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold)
          if (p.description.isNotEmpty()) Mono(p.description)
          Row {
            TextButton(onClick = { onPickPayload(p.module) }) { Text(t("বেছে নিন", "Use this")) }
            TextButton(onClick = { clipboard.setText(AnnotatedString(p.module)) }) { Text(t("কপি", "Copy")) }
          }
        }
      }
    }
    4 -> {
      if (targets.isEmpty()) Mono(t("আগে একটা মডিউল বেছে নিয়ে \"টার্গেট দেখুন\" চাপুন (সব এক্সপ্লয়েটে একাধিক টার্গেট থাকে না)।", "Pick a module first and tap \"Show targets\" (not every exploit has more than one)."))
      else targets.forEach { tg ->
        Card {
          Text("${tg.id}  —  ${tg.name}", color = Color.White, fontSize = 13.sp)
          TextButton(onClick = { onPickTarget(tg.id) }) { Text(t("বেছে নিন", "Use this")) }
        }
      }
    }
    5 -> {
      failure?.let { Text("⚠ " + it, color = red, fontSize = 12.sp) }
      Row {
        TextButton(onClick = { clipboard.setText(AnnotatedString(log)) }) { Text(t("কপি", "Copy")) }
        TextButton(onClick = { nmapPrint(context, "<pre style=\"white-space:pre-wrap\">" + escapeHtml(log) + "</pre>") }) { Text(t("প্রিন্ট", "Print")) }
      }
      SelectionContainer {
        Text(log.ifBlank { t("এখনো কোনো আউটপুট নেই।", "No output yet.") }, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = gray)
      }
    }
    6 -> {
      if (MetasploitJobs.sessions.isEmpty()) Mono(t("এখনো কোনো সেশন খোলেনি।", "No sessions opened yet."))
      else MetasploitJobs.sessions.forEach { s ->
        Card {
          Text(t("সেশন ${s.id} — ${s.kind}", "Session ${s.id} — ${s.kind}"), color = green, fontWeight = FontWeight.Bold)
          Mono(s.info)
        }
      }
      if (MetasploitJobs.sessions.isNotEmpty()) {
        Text(
          t("msfconsole বন্ধ হলেও সেশন টার্গেটে চালু থাকে; এটাতে যুক্ত হতে টার্মিনালে \"kali sh -c 'msfconsole -q -x \\\"sessions -i <id>\\\"'\" লিখুন।",
            "A session stays open on the target even after msfconsole closes; to attach, run \"kali sh -c 'msfconsole -q -x \\\"sessions -i <id>\\\"'\" in the terminal."),
          color = gray, fontSize = 11.sp,
        )
      }
    }
  }
}
