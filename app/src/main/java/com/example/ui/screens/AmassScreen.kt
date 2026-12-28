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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.shell.NativeBootstrap
import com.example.shell.ShellEnv
import com.example.ui.LanguageChips
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** amass enum and intel with a touch interface, running on the phone without root. */
@Composable
fun AmassScreen(onTerminal: (String) -> Unit) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val amass = remember { File(NativeBootstrap.prefix(ShellEnv.filesDir(context)), "bin/amass") }
  val prefs = remember { context.getSharedPreferences("sa4c-amass", 0) }
  var bangla by rememberSaveable { mutableStateOf(true) }
  var command by rememberSaveable { mutableStateOf("enum") }
  var domain by rememberSaveable { mutableStateOf("") }
  var tab by rememberSaveable { mutableStateOf(0) }
  var extra by rememberSaveable { mutableStateOf("") }
  var manual by rememberSaveable { mutableStateOf<String?>(null) }
  var name by rememberSaveable { mutableStateOf("") }
  var picking by rememberSaveable { mutableStateOf("") }
  var version by remember { mutableStateOf(0) }
  var sources by remember { mutableStateOf(emptyList<String>()) }
  var message by remember { mutableStateOf("") }
  var recent by remember { mutableStateOf(prefs.getString("targets", "").orEmpty().lines().filter { it.isNotEmpty() }) }
  val chosen = remember { mutableStateMapOf<String, String>() }
  val running = AmassJobs.list.any { it.running }
  fun t(bn: String, en: String) = if (bangla) bn else en
  val groups = if (command == "enum") amassEnumGroups else amassIntelGroups
  val options = groups.flatMap { it.second }

  fun arguments(): List<String> {
    val out = mutableListOf(command)
    if (domain.isNotBlank()) out.addAll(listOf("-d", domain.trim().replace(" ", "")))
    options.filter { it.flag in chosen }.forEach { o ->
      if (o.kind.isEmpty()) out.add(o.flag)
      else {
        val value = chosen[o.flag].orEmpty()
        val values = if (o.kind == "m" || o.kind == "fm") value.lines() else listOf(value)
        values.filter { it.isNotBlank() }.forEach { out.addAll(listOf(o.flag, it.trim())) }
      }
    }
    out.addAll(amassWords(extra))
    return out
  }

  fun typed() = manual?.let { amassWords(it.replace("\\\n", " ")).let { w -> if (w.firstOrNull() == "amass") w.drop(1) else w } }

  fun run(args: List<String>) {
    if (domain.isNotBlank()) {
      recent = (listOf(domain.trim()) + recent).distinct().take(8)
      prefs.edit().putString("targets", recent.joinToString("\n")).apply()
    }
    // The app reads plain lines, so color codes are turned off where amass allows it.
    val extraFlags = if (args.firstOrNull() == "enum" && "-nocolor" !in args) listOf("-nocolor") else emptyList()
    AmassJobs.start(context.applicationContext, "amass " + args.joinToString(" ") { amassQuoted(it) }, listOf(amass.path) + args + extraFlags)
  }

  fun loadSources() {
    message = t("সোর্স তালিকা আনা হচ্ছে…", "Loading sources…")
    scope.launch {
      val result = withContext(Dispatchers.IO) {
        runCatching {
          val builder = ProcessBuilder(amass.path, "enum", "-list", "-nocolor").redirectErrorStream(true).directory(File(context.filesDir, "home"))
          builder.environment().clear()
          ShellEnv.build(context, native = true).forEach { builder.environment()[it.substringBefore('=')] = it.substringAfter('=') }
          val lines = builder.start().inputStream.bufferedReader().readLines().map { amassClean(it) }
          lines.dropWhile { !it.startsWith("---") }.drop(1).map { it.split(Regex("\\s{2,}"))[0] }.filter { it.isNotEmpty() }
        }
      }
      result.onSuccess { sources = it; message = if (it.isEmpty()) t("কোনো সোর্স পাওয়া যায়নি।", "No sources found.") else "" }
        .onFailure { message = it.message.orEmpty() }
    }
  }

  fun toggleLine(flag: String, line: String) {
    val lines = chosen[flag].orEmpty().lines().filter { it.isNotBlank() }
    val next = if (line in lines) lines - line else lines + line
    if (next.isEmpty()) chosen.remove(flag) else chosen[flag] = next.joinToString("\n")
  }

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text("🌐 Amass", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    LanguageChips(bangla) { bangla = it }

    if (!amass.canExecute()) {
      Text(t("Amass এখনো ইনস্টল করা নেই। টার্মিনালে সোর্স থেকে বিল্ড হবে, কয়েক মিনিট লাগে। শেষ হলে এই স্ক্রিনে ফিরে আসুন।", "Amass is not installed. It builds in the terminal for a few minutes; then come back."), color = Color.White)
      Button(onClick = { onTerminal("sa4c-tool amass") }) { Text(t("অনুমতি দিন ও ইনস্টল করুন", "Allow and install")) }
    } else {
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("enum" to t("সাবডোমেইন খোঁজা", "enum"), "intel" to t("প্রতিষ্ঠানের তথ্য", "intel")).forEach { (id, label) ->
          FilterChip(command == id, { command = id; tab = 0; chosen.clear(); manual = null }, { Text(label) })
        }
        FilterChip(false, { run(listOf("-version")) }, { Text("-version") })
        FilterChip(false, { run(listOf("-h")) }, { Text("-h") })
        FilterChip(false, { run(listOf("help", command)) }, { Text("help") })
      }
      OutlinedTextField(domain, { domain = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t("ডোমেইন (-d, কমা দিয়ে একাধিক)", "Domains (-d, comma separated)")) })
      if (recent.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        recent.forEach { r -> FilterChip(domain == r, { domain = r }, { Text(r) }) }
      }

      Text(t("প্রোফাইল", "Profile"), color = Color.White)
      val saved = remember(version, command) { prefs.all.keys.filter { it.startsWith("p:$command:") }.sorted() }
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(false, { chosen.clear(); extra = ""; manual = null }, { Text(t("সব খালি", "Clear")) })
        if (command == "enum") amassProfiles.forEach { p ->
          FilterChip(false, { chosen.clear(); chosen.putAll(p.options); manual = null }, { Text(p.name) })
        }
        saved.forEach { key ->
          FilterChip(false, {
            chosen.clear(); manual = null
            prefs.getString(key, "").orEmpty().split('\u0001').filter { '\u0002' in it }.forEach { chosen[it.substringBefore('\u0002')] = it.substringAfter('\u0002') }
          }, { Text("★ " + key.substringAfter("p:$command:")) })
        }
      }
      OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t("প্রোফাইলের নাম", "Profile name")) })
      Row {
        TextButton(enabled = name.isNotBlank(), onClick = {
          prefs.edit().putString("p:$command:" + name.trim(), chosen.entries.joinToString("\u0001") { it.key + "\u0002" + it.value }).apply(); version++
        }) { Text(t("সেভ", "Save")) }
        TextButton(enabled = "p:$command:" + name.trim() in saved, onClick = { prefs.edit().remove("p:$command:" + name.trim()).apply(); version++ }) { Text(t("মুছুন", "Delete")) }
      }

      val current = tab.coerceIn(0, groups.size - 1)
      ScrollableTabRow(selectedTabIndex = current, edgePadding = 0.dp) {
        groups.forEachIndexed { i, g -> Tab(current == i, { tab = i }, text = { Text(g.first) }) }
      }
      if (groups[current].first == "Sources") {
        TextButton(onClick = { loadSources() }) { Text(t("📋 সোর্সের তালিকা আনো", "📋 Load sources")) }
        if (message.isNotEmpty()) Text(message, color = Color(0xFFFDE047), fontSize = 13.sp)
        listOf("-include", "-exclude").forEach { flag ->
          if (sources.isNotEmpty()) {
            Text(flag, color = Color(0xFF67E8F9), fontSize = 12.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              sources.forEach { s -> FilterChip(s in chosen[flag].orEmpty().lines(), { toggleLine(flag, s) }, { Text(s) }) }
            }
          }
        }
      }
      groups[current].second.forEach { o ->
        fun toggle() { if (o.flag in chosen) chosen.remove(o.flag) else chosen[o.flag] = "" }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(o.flag in chosen, { toggle() })
          Column(Modifier.clickable { toggle() }) {
            Text(t(o.bn, o.en), color = Color.White, fontSize = 13.sp)
            Text(o.flag, color = Color(0xFF67E8F9), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
          }
        }
        if (o.kind.isNotEmpty() && o.flag in chosen) {
          val many = o.kind == "m" || o.kind == "fm"
          OutlinedTextField(chosen[o.flag].orEmpty(), { chosen[o.flag] = it }, Modifier.fillMaxWidth(), singleLine = !many,
            keyboardOptions = KeyboardOptions(keyboardType = if (o.kind == "n") KeyboardType.Number else KeyboardType.Text),
            label = { Text(if (many) t("প্রতি লাইনে একটা", "One per line") else t("মান লিখুন", "Value")) })
          if (o.kind == "f" || o.kind == "fm") TextButton(onClick = { picking = o.flag }) { Text(t("📂 ফাইল বাছুন", "📂 Choose file")) }
        }
      }

      OutlinedTextField(extra, { extra = it }, Modifier.fillMaxWidth(), label = { Text(t("অতিরিক্ত আর্গুমেন্ট", "Extra arguments")) })
      OutlinedTextField(manual ?: ("amass " + arguments().joinToString(" ") { amassQuoted(it) }), { manual = it }, Modifier.fillMaxWidth(),
        label = { Text(t("কমান্ড (নিজে বদলানো যায়)", "Command (editable)")) })
      if (manual != null) TextButton(onClick = { manual = null }) { Text(t("↺ অপশন থেকে কমান্ড বানাও", "↺ Build from options")) }
      val problem = amassProblem(typed() ?: arguments())
      problem?.let { Text("⚠ " + t(it.first, it.second), color = Color(0xFFFDE047), fontSize = 13.sp) }
      Button(onClick = { run(typed() ?: arguments()) }, enabled = problem == null, modifier = Modifier.fillMaxWidth()) {
        Text(if (running) t("▶ আরেকটি শুরু", "▶ Start another") else t("▶ শুরু", "▶ Start"))
      }
    }

    if (picking.isNotEmpty()) Sa4cFilePicker(bangla, { picking = "" }) { file ->
      val many = options.any { it.flag == picking && it.kind == "fm" }
      chosen[picking] = if (many) (chosen[picking].orEmpty().lines().filter { it.isNotBlank() } + file.path).distinct().joinToString("\n") else file.path
      picking = ""
    }

    if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
    AmassJobs.list.forEach { job ->
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable { AmassJobs.current = job }) {
          Text((if (AmassJobs.current == job) "● " else "○ ") + job.status + "  " + job.title, color = Color.White, fontSize = 12.sp, maxLines = 2)
        }
        TextButton(onClick = { if (job.running) AmassJobs.stop(job) else { if (AmassJobs.current == job) AmassJobs.current = null; AmassJobs.list.remove(job) } }) {
          Text(if (job.running) t("থামাও", "Cancel") else "✕")
        }
      }
    }

    AmassResults(bangla) { domain = it; manual = null }
    TextButton(onClick = { onTerminal("sa4c-tool amass") }) { Text(t(">_ টার্মিনালে খুলুন", ">_ Open in terminal")) }
    Text(t("শুধু নিজের বা অনুমতি পাওয়া ডোমেইন পরীক্ষা করুন।", "Test only domains you own or may test."), color = Color(0xFF94A3B8), fontSize = 11.sp)
  }
}
