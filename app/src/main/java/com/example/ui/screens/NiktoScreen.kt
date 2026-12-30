package com.example.ui.screens

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.shell.NativeBootstrap
import com.example.shell.ShellEnv
import com.example.ui.LanguageChips
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class NiktoJob(val id: Long, val title: String) {
  var log by mutableStateOf("")
  var status by mutableStateOf("Running")
  var running by mutableStateOf(true)
  @Volatile var process: Process? = null
  @Volatile var cancelled = false
}

private object NiktoJobs {
  val list = mutableStateListOf<NiktoJob>()
  var current by mutableStateOf<NiktoJob?>(null)
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

  fun stop(job: NiktoJob) {
    job.cancelled = true
    job.process?.destroy()
  }

  fun start(app: Context, title: String, command: List<String>) {
    val job = NiktoJob(System.currentTimeMillis(), title)
    list.add(0, job)
    current = job
    scope.launch {
      try {
        val code = withContext(Dispatchers.IO) {
          val env = ShellEnv.build(app, native = true)
          val builder = ProcessBuilder(command).redirectErrorStream(true).directory(File(app.filesDir, "home"))
          builder.environment().clear()
          env.forEach { builder.environment()[it.substringBefore('=')] = it.substringAfter('=') }
          val p = builder.start()
          job.process = p
          if (job.cancelled) p.destroy()
          p.outputStream.close()
          runCatching { p.inputStream.bufferedReader().forEachLine { line -> job.log = (job.log + line + "\n").takeLast(80000) } }
          val exit = p.waitFor()
          File(File(app.filesDir, "nikto-runs").apply { mkdirs() }, "${job.id}.txt").writeText(title.replace('\n', ' ') + "\n" + job.log)
          exit
        }
        job.status = if (job.cancelled) "Cancelled" else if (code == 0) "Done" else "Exit $code"
      } catch (e: Exception) {
        job.log += "\n" + e.message
        job.status = "Failed"
      } finally {
        job.running = false
        job.process = null
      }
    }
  }
}

private fun niktoWords(text: String) = Regex("\"([^\"]*)\"|'([^']*)'|(\\S+)").findAll(text)
  .map { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty() }.toList()

private fun niktoQuoted(a: String) = if (a.isNotEmpty() && a.none { it.isWhitespace() || it == '&' || it == '?' }) a else if ('"' in a) "'$a'" else "\"$a\""

private val niktoProfiles = listOf(
  "সাধারণ স্ক্যান" to emptyMap<String, String>(),
  "দ্রুত (গুরুত্বপূর্ণ)" to mapOf("-Tuning §" to "123b", "-maxtime §" to "10m"),
  "SSL সাইট" to mapOf("-ssl" to "", "-port §" to "443"),
  "সম্পূর্ণ" to mapOf("-Cgidirs §" to "all", "-mutate §" to "1234", "-Display §" to "V"),
  "ধীর ও ভদ্র" to mapOf("-Pause §" to "2", "-timeout §" to "20"),
)

/** Nikto with a touch interface, running on the phone without root. */
@Composable
fun NiktoScreen(onTerminal: (String) -> Unit) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val nikto = remember { File(NativeBootstrap.prefix(ShellEnv.filesDir(context)), "bin/nikto") }
  val prefs = remember { context.getSharedPreferences("sa4c-nikto", 0) }
  var bangla by rememberSaveable { mutableStateOf(true) }
  var target by rememberSaveable { mutableStateOf("") }
  var tab by rememberSaveable { mutableStateOf(0) }
  var view by rememberSaveable { mutableStateOf(0) }
  var extra by rememberSaveable { mutableStateOf("") }
  var manual by rememberSaveable { mutableStateOf<String?>(null) }
  var picking by rememberSaveable { mutableStateOf("") }
  var query by rememberSaveable { mutableStateOf("") }
  var opened by remember { mutableStateOf("") }
  var version by remember { mutableStateOf(0) }
  var message by remember { mutableStateOf("") }
  var recent by remember { mutableStateOf(prefs.getString("targets", "").orEmpty().lines().filter { it.isNotEmpty() }) }
  val chosen = remember { mutableStateMapOf<String, String>() }
  val running = NiktoJobs.list.any { it.running }
  fun t(bn: String, en: String) = if (bangla) bn else en
  val log = NiktoJobs.current?.log ?: opened

  val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
    if (uri != null) runCatching { context.contentResolver.openOutputStream(uri)!!.use { it.write(log.toByteArray()) } }
      .onFailure { message = it.message.orEmpty() }
  }

  fun arguments(): List<String> {
    val out = mutableListOf<String>()
    if (target.isNotBlank()) out.addAll(listOf("-host", target.trim()))
    niktoGroups.flatMap { it.second }.filter { it.flag in chosen }.forEach { o ->
      val flag = o.flag.substringBefore(' ')
      if (!o.needsValue) out.add(flag)
      else {
        val values = chosen[o.flag].orEmpty().lines().filter { it.isNotBlank() }
        if (values.isEmpty() && flag == "-useproxy") out.add(flag)
        values.forEach { out.addAll(listOf(flag, it.trim())) }
      }
    }
    out.addAll(niktoWords(extra))
    return out
  }

  fun typed() = manual?.let { niktoWords(it).let { w -> if (w.firstOrNull() == "nikto") w.drop(1) else w } }

  fun scan() {
    val args = typed() ?: arguments()
    if (target.isNotBlank()) {
      recent = (listOf(target.trim()) + recent).distinct().take(8)
      prefs.edit().putString("targets", recent.joinToString("\n")).apply()
    }
    opened = ""
    val extraFlags = mutableListOf<String>()
    if ("-nointeractive" !in args) extraFlags.add("-nointeractive")
    if ("-ask" !in args) extraFlags.addAll(listOf("-ask", "no"))
    NiktoJobs.start(context.applicationContext, "nikto " + args.joinToString(" ") { niktoQuoted(it) }, listOf(nikto.path) + args + extraFlags)
  }

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text("🛡 Nikto", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    LanguageChips(bangla) { bangla = it }

    if (!nikto.canExecute()) {
      Text(t("Nikto এখনো ইনস্টল করা নেই। টার্মিনালে ইনস্টল হবে, শেষ হলে এই স্ক্রিনে ফিরে আসুন।", "Nikto is not installed. It installs in the terminal; then come back."), color = Color.White)
      Button(onClick = { onTerminal("sa4c-tool nikto") }) { Text(t("অনুমতি দিন ও ইনস্টল করুন", "Allow and install")) }
    } else {
      OutlinedTextField(target, { target = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t("টার্গেট (URL, IP বা ডোমেইন)", "Target (URL, IP or domain)")) })
      TextButton(onClick = { picking = "target" }) { Text(t("📂 টার্গেট তালিকার ফাইল বাছুন", "📂 Choose a host list file")) }
      if (recent.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        recent.forEach { r -> FilterChip(target == r, { target = r }, { Text(r) }) }
      }
      Text(t("প্রোফাইল", "Profile"), color = Color.White)
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        niktoProfiles.forEach { p -> FilterChip(false, { chosen.clear(); chosen.putAll(p.second); manual = null }, { Text(p.first) }) }
      }

      ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
        niktoGroups.forEachIndexed { i, g -> Tab(tab == i, { tab = i }, text = { Text(g.first) }) }
      }
      niktoGroups[tab].second.forEach { o ->
        fun toggle() { if (o.flag in chosen) chosen.remove(o.flag) else chosen[o.flag] = "" }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(o.flag in chosen, { toggle() })
          Column(Modifier.clickable { toggle() }) {
            Text(t(o.bn, o.en), color = Color.White, fontSize = 13.sp)
            Text(o.flag.replace("§", "…"), color = Color(0xFF67E8F9), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
          }
        }
        if (o.needsValue && o.flag in chosen) {
          val value = chosen[o.flag].orEmpty()
          if (o.picks.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            o.picks.forEach { c -> FilterChip(c in value, { chosen[o.flag] = if (c in value) value.filter { it != c } else value + c }, { Text(c.toString()) }) }
          }
          OutlinedTextField(value, { chosen[o.flag] = it }, Modifier.fillMaxWidth(), label = { Text(t("মান লিখুন", "Value")) })
          if (o.file) TextButton(onClick = { picking = o.flag }) { Text(t("📂 ফাইল বাছুন", "📂 Choose file")) }
        }
      }
      OutlinedTextField(extra, { extra = it }, Modifier.fillMaxWidth(), label = { Text(t("অতিরিক্ত আর্গুমেন্ট", "Extra arguments")) })
      OutlinedTextField(manual ?: ("nikto " + arguments().joinToString(" ") { niktoQuoted(it) }), { manual = it }, Modifier.fillMaxWidth(),
        label = { Text(t("কমান্ড (নিজে বদলানো যায়)", "Command (editable)")) })
      if (manual != null) TextButton(onClick = { manual = null }) { Text(t("↺ অপশন থেকে কমান্ড বানাও", "↺ Build from options")) }
      val problem = niktoProblem(typed() ?: arguments())
      problem?.let { Text("⚠ " + t(it.first, it.second), color = Color(0xFFFDE047), fontSize = 13.sp) }
      Button(onClick = { scan() }, enabled = problem == null, modifier = Modifier.fillMaxWidth()) {
        Text(if (running) t("▶ আরেকটি স্ক্যান শুরু", "▶ Start another scan") else t("▶ স্ক্যান শুরু", "▶ Start scan"))
      }
    }

    if (picking.isNotEmpty()) Sa4cFilePicker(bangla, { picking = "" }) { file ->
      if (picking == "target") target = file.path else chosen[picking] = file.path
      picking = ""
    }
    if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
    NiktoJobs.list.forEach { job ->
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text((if (NiktoJobs.current == job) "● " else "○ ") + job.status + "  " + job.title,
          Modifier.weight(1f).clickable { NiktoJobs.current = job }, color = Color.White, fontSize = 12.sp, maxLines = 2)
        TextButton(onClick = { if (job.running) NiktoJobs.stop(job) else { if (NiktoJobs.current == job) NiktoJobs.current = null; NiktoJobs.list.remove(job) } }) {
          Text(if (job.running) t("থামাও", "Cancel") else "✕")
        }
      }
    }

    val findings = niktoFindings(log)
    ScrollableTabRow(selectedTabIndex = view, edgePadding = 0.dp) {
      listOf(t("ফলাফল (${findings.size})", "Findings (${findings.size})"), t("আউটপুট", "Output"), t("ইতিহাস", "History")).forEachIndexed { i, n ->
        Tab(view == i, { view = i }, text = { Text(n) })
      }
    }
    if (message.isNotEmpty()) Text(message, color = Color(0xFFFDE047))
    if (view < 2) Row {
      TextButton(onClick = { clipboard.setText(AnnotatedString(log)) }) { Text(t("কপি", "Copy")) }
      TextButton(onClick = { export.launch("nikto-report.txt") }) { Text(t("সেভ", "Save")) }
      TextButton(onClick = { nmapPrint(context, "<pre style=\"white-space:pre-wrap\">" + escapeHtml(log) + "</pre>") }) { Text(t("প্রিন্ট", "Print")) }
    }
    if (view == 0) {
      OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t("ফলাফলে খুঁজুন", "Search findings")) })
      SelectionContainer {
        Column { findings.filter { it.contains(query, true) }.forEach { Text("• $it", color = Color(0xFF22D3EE), fontSize = 12.sp) } }
      }
    }
    if (view == 1) SelectionContainer { Text(log, color = Color(0xFF94A3B8), fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
    if (view == 2) {
      val files = remember(version, running) { File(context.filesDir, "nikto-runs").listFiles().orEmpty().sortedByDescending { it.name } }
      files.take(50).forEach { file ->
        val title = remember(file) { runCatching { file.bufferedReader().use { it.readLine() } }.getOrNull().orEmpty() }
        Text(title, color = Color.White, fontSize = 12.sp, maxLines = 3)
        Row {
          TextButton(onClick = { runCatching { file.readText() }.onSuccess { opened = it; NiktoJobs.current = null; view = 0 }.onFailure { message = it.message.orEmpty() } }) { Text(t("খুলুন", "Open")) }
          TextButton(onClick = { file.delete(); version++ }) { Text(t("মুছুন", "Delete")) }
        }
      }
    }
    TextButton(onClick = { onTerminal("sa4c-tool nikto") }) { Text(t(">_ টার্মিনালে খুলুন", ">_ Open in terminal")) }
    Text(t("শুধু নিজের বা অনুমতি পাওয়া সাইট পরীক্ষা করুন।", "Test only sites you own or may test."), color = Color(0xFF94A3B8), fontSize = 11.sp)
    if (nikto.canExecute()) com.example.ui.ToolUninstallControl("Nikto", "pkg uninstall -y nikto", bangla, onTerminal)
  }
}
