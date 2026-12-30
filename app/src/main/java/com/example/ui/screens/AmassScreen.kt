package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.shell.NativeBootstrap
import com.example.shell.ShellEnv
import com.example.ui.LanguageChips
import java.io.File

/** Splits a command line, keeping quoted parts together — same approach as Nmap/Sqlmap's. */
private fun amassWords(text: String) = Regex("\"([^\"]*)\"|'([^']*)'|(\\S+)").findAll(text)
  .map { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty() }.toList()

private fun amassQuoted(a: String) = if (a.none { it.isWhitespace() }) a else if ('"' in a) "'$a'" else "\"$a\""

/** Amass (subdomain/attack-surface enumeration) with a touch interface, running natively on the phone. */
@Composable
fun AmassScreen(onTerminal: (String) -> Unit) {
  val context = LocalContext.current
  val prefix = remember { NativeBootstrap.prefix(ShellEnv.filesDir(context)) }
  val amass = remember { File(prefix, "bin/amass") }
  var bangla by rememberSaveable { mutableStateOf(true) }
  var domain by rememberSaveable { mutableStateOf("") }
  var profile by rememberSaveable { mutableStateOf(-1) }
  var tab by rememberSaveable { mutableStateOf(0) }
  var extra by rememberSaveable { mutableStateOf("") }
  val chosen = remember { mutableStateMapOf<String, String>() }
  val running = AmassJobs.list.any { it.running }
  var manual by rememberSaveable { mutableStateOf<String?>(null) }
  val prefs = remember { context.getSharedPreferences("sa4c-amass", 0) }
  var recent by remember { mutableStateOf(prefs.getString("domains", "").orEmpty().lines().filter { it.isNotEmpty() }) }
  fun t(bn: String, en: String) = if (bangla) bn else en

  fun arguments(): List<String> {
    val base = if (profile >= 0) amassProfiles.getOrNull(profile)?.options.orEmpty().flatMap { (f, v) -> listOf(f to v) } else emptyList()
    val merged = LinkedHashMap<String, String>()
    base.forEach { (f, v) -> merged[f] = v }
    chosen.forEach { (f, v) -> merged[f] = v }
    return merged.flatMap { (flag, value) ->
      if (!flag.contains("§")) listOf(flag)
      else if (value.isBlank()) emptyList()
      else flag.split(" ").map { it.replace("§", value) }
    }
  }

  fun domainArgs(): List<String> = if (domain.isBlank()) emptyList() else listOf("-d", domain.trim())

  fun scan() {
    val typed = manual?.let { amassWords(it).let { w -> if (w.firstOrNull() == "amass") w.drop(1) else w } }
    val args = typed ?: (listOf("enum") + domainArgs() + arguments() + amassWords(extra))
    if (typed == null && domain.isNotBlank()) {
      recent = (listOf(domain.trim()) + recent).distinct().take(8)
      prefs.edit().putString("domains", recent.joinToString("\n")).apply()
    }
    val title = "amass " + args.joinToString(" ")
    val command = listOf(amass.path) + args
    AmassJobs.start(context.applicationContext, title, command)
  }

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text("🌐 Amass", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    LanguageChips(bangla) { bangla = it }

    if (!amass.canExecute()) {
      Text(t("Amass এখনো ইনস্টল করা নেই। ইন্টারনেট থেকে ডাউনলোড হবে।", "Amass is not installed yet. It will be downloaded."), color = Color.White)
      Button(
        enabled = !running,
        onClick = {
          val apt = File(prefix, "bin/apt-get").path
          val sh = File(prefix, "bin/sh").path
          AmassJobs.start(context.applicationContext, "install amass", listOf(sh, "-c", "\"$apt\" update && \"$apt\" install -y amass"))
        },
      ) { Text(t("অনুমতি দিন ও ইনস্টল করুন", "Allow and install")) }
    } else {
      OutlinedTextField(domain, { domain = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t("ডোমেইন (যেমন example.com)", "Domain (e.g. example.com)")) })
      if (recent.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          recent.forEach { r -> FilterChip(domain == r, { domain = r }, { Text(r) }) }
        }
      }
      Text(t("প্রোফাইল", "Profile"), color = Color.White)
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(profile == -1, { profile = -1 }, { Text(t("কোনোটি না", "None")) })
        amassProfiles.forEachIndexed { i, p -> FilterChip(profile == i, { profile = i }, { Text(p.name) }) }
      }

      ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
        amassGroups.forEachIndexed { i, g -> Tab(tab == i, { tab = i }, text = { Text(g.first) }) }
      }
      amassGroups[tab].second.forEach { o ->
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(o.flag in chosen, { on -> if (on) chosen[o.flag] = "" else chosen.remove(o.flag) })
          Column {
            Text(t(o.bn, o.en), color = Color.White, fontSize = 13.sp)
            Text(o.flag.replace("§", "…"), color = Color(0xFF67E8F9), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
          }
        }
        if (o.needsValue && o.flag in chosen) {
          OutlinedTextField(chosen[o.flag].orEmpty(), { chosen[o.flag] = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(t("মান লিখুন", "Value")) })
        }
      }
      OutlinedTextField(extra, { extra = it }, Modifier.fillMaxWidth(), label = { Text(t("অতিরিক্ত আর্গুমেন্ট", "Extra arguments")) })
      OutlinedTextField(
        manual ?: ("amass " + (listOf("enum") + domainArgs() + arguments() + amassWords(extra)).joinToString(" ") { amassQuoted(it) }),
        { manual = it }, Modifier.fillMaxWidth(),
        label = { Text(t("কমান্ড (নিজে বদলানো যায়)", "Command (editable)")) },
      )
      if (manual != null) TextButton(onClick = { manual = null }) { Text(t("↺ অপশন থেকে কমান্ড বানাও", "↺ Build from options")) }
      val problem = manual?.let { amassProblem(amassWords(it)) } ?: amassProblem(listOf("enum") + domainArgs() + arguments())
      problem?.let { Text("⚠ " + t(it.first, it.second), color = Color(0xFFFDE047), fontSize = 13.sp) }
      Button(onClick = { scan() }, enabled = problem == null, modifier = Modifier.fillMaxWidth()) {
        Text(if (running) t("▶ আরেকটি স্ক্যান শুরু", "▶ Start another scan") else t("▶ স্ক্যান শুরু", "▶ Start scan"))
      }
      Text(
        t("passive দ্রুত ও নিরাপদ; brute/active ধীর কিন্তু গভীর — টাইমআউট সেট করুন বড় ডোমেইনের জন্য।",
          "passive is fast and quiet; brute/active is slower but deeper — set a timeout for large domains."),
        color = Color(0xFF94A3B8), fontSize = 11.sp,
      )
    }

    if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
    AmassJobs.list.forEach { job ->
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          (if (AmassJobs.current == job) "● " else "○ ") + job.status + "  " + job.title,
          Modifier.weight(1f).clickable { AmassJobs.current = job }, color = Color.White, fontSize = 12.sp, maxLines = 2,
        )
        TextButton(onClick = { if (job.running) AmassJobs.stop(job) else { if (AmassJobs.current == job) AmassJobs.current = null; AmassJobs.list.remove(job) } }) {
          Text(if (job.running) t("থামাও", "Cancel") else "✕")
        }
      }
    }

    AmassResults(bangla) { name -> domain = name; manual = null }
    TextButton(onClick = { onTerminal("sa4c-tool amass") }) { Text(t(">_ টার্মিনালে খুলুন", ">_ Open in terminal")) }
    Text(t("শুধু নিজের বা অনুমতি পাওয়া ডোমেইন স্ক্যান করুন।", "Only scan domains you own or may test."), color = Color(0xFF94A3B8), fontSize = 11.sp)
    if (amass.canExecute()) com.example.ui.ToolUninstallControl("Amass", "pkg uninstall -y amass", bangla, onTerminal)
  }
}
