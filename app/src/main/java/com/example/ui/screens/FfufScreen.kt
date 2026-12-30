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
import androidx.compose.runtime.rememberCoroutineScope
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
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun ffufWords(text: String) = Regex("\"([^\"]*)\"|'([^']*)'|(\\S+)").findAll(text)
  .map { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty() }.toList()

private fun ffufQuoted(a: String) = if (a.isNotEmpty() && a.none { it.isWhitespace() || it == '&' || it == '?' }) a else if ('"' in a) "'$a'" else "\"$a\""

private const val STARTER = "admin\nadministrator\napi\napp\nassets\nauth\nbackup\nbin\nblog\ncache\ncgi-bin\nconfig\ncss\ndashboard\ndata\ndb\ndebug\ndev\ndocs\ndownload\nfiles\nimages\nimg\ninclude\nindex\njs\nlog\nlogin\nlogs\nmail\nmedia\nold\npanel\nphpmyadmin\nprivate\npublic\nrobots.txt\nserver-status\nsitemap.xml\nstatic\ntest\ntmp\nupload\nuploads\nuser\nusers\nwp-admin\nwp-content\n.env\n.git\n.htaccess\n"

private const val SECLISTS = "https://raw.githubusercontent.com/danielmiessler/SecLists/master/"

/** ffuf with a touch interface, running on the phone without root. */
@Composable
fun FfufScreen(onTerminal: (String) -> Unit) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val ffuf = remember { File(NativeBootstrap.prefix(ShellEnv.filesDir(context)), "bin/ffuf") }
  val folder = remember { File(context.filesDir, "home/wordlists") }
  val prefs = remember { context.getSharedPreferences("sa4c-ffuf", 0) }
  var bangla by rememberSaveable { mutableStateOf(true) }
  var target by rememberSaveable { mutableStateOf("") }
  var lists by rememberSaveable { mutableStateOf("") }
  var tab by rememberSaveable { mutableStateOf(0) }
  var extra by rememberSaveable { mutableStateOf("") }
  var manual by rememberSaveable { mutableStateOf<String?>(null) }
  var name by rememberSaveable { mutableStateOf("") }
  var message by remember { mutableStateOf("") }
  var version by remember { mutableStateOf(0) }
  var recent by remember { mutableStateOf(prefs.getString("targets", "").orEmpty().lines().filter { it.isNotEmpty() }) }
  var picking by rememberSaveable { mutableStateOf("") }
  val chosen = remember { mutableStateMapOf<String, String>() }
  val running = FfufJobs.list.any { it.running }
  fun t(bn: String, en: String) = if (bangla) bn else en
  val words = remember(version) { folder.listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name } }

  fun addList(file: File) {
    lists = (lists.lines().filter { it.isNotBlank() } + file.path).distinct().joinToString("\n")
  }

  fun download(path: String) {
    message = t("ডাউনলোড হচ্ছে…", "Downloading…")
    scope.launch {
      val result = withContext(Dispatchers.IO) {
        runCatching {
          folder.mkdirs()
          val part = File(folder, path.substringAfterLast('/') + ".part")
          URL(SECLISTS + path).openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
          File(folder, path.substringAfterLast('/')).also { part.renameTo(it) }
        }
      }
      result.onSuccess { addList(it); version++; message = "" }.onFailure { message = it.message.orEmpty() }
    }
  }

  fun arguments(): List<String> {
    val out = mutableListOf<String>()
    if (target.isNotBlank()) out.addAll(listOf("-u", target.trim()))
    lists.lines().filter { it.isNotBlank() }.forEach { out.addAll(listOf("-w", it.trim())) }
    ffufGroups.flatMap { it.second }.filter { it.flag in chosen }.forEach { o ->
      val flag = o.flag.substringBefore(' ')
      if (!o.needsValue) out.add(flag)
      else {
        val value = chosen[o.flag].orEmpty()
        val values = if (o.many) value.lines() else listOf(value)
        values.filter { it.isNotBlank() }.forEach { out.addAll(listOf(flag, it.trim())) }
      }
    }
    out.addAll(ffufWords(extra))
    return out
  }

  fun typed() = manual?.let { ffufWords(it.replace("\\\n", " ")).let { w -> if (w.firstOrNull() == "ffuf") w.drop(1) else w } }

  fun scan() {
    val args = typed() ?: arguments()
    if (target.isNotBlank()) {
      recent = (listOf(target.trim()) + recent).distinct().take(8)
      prefs.edit().putString("targets", recent.joinToString("\n")).apply()
    }
    // The app reads JSON lines and has no terminal for the interactive console.
    val command = listOf(ffuf.path) + args + listOf("-json", "-noninteractive").filter { it !in args }
    FfufJobs.start(context.applicationContext, "ffuf " + args.joinToString(" ") { ffufQuoted(it) }, command)
  }

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text("⚡ FFuf", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    LanguageChips(bangla) { bangla = it }

    if (!ffuf.canExecute()) {
      Text(t("FFuf এখনো ইনস্টল করা নেই। টার্মিনালে সোর্স থেকে বিল্ড হবে, কয়েক মিনিট লাগে। শেষ হলে এই স্ক্রিনে ফিরে আসুন।", "FFuf is not installed. It builds in the terminal for a few minutes; then come back."), color = Color.White)
      Button(onClick = { onTerminal("sa4c-tool ffuf") }) { Text(t("অনুমতি দিন ও ইনস্টল করুন", "Allow and install")) }
    } else {
      OutlinedTextField(target, { target = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t("টার্গেট URL (FUZZ বসান)", "Target URL (with FUZZ)")) })
      if (recent.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        recent.forEach { r -> FilterChip(target == r, { target = r }, { Text(r) }) }
      }

      OutlinedTextField(lists, { lists = it }, Modifier.fillMaxWidth(),
        label = { Text(t("শব্দতালিকা (প্রতি লাইনে একটা, পথ:KEYWORD)", "Word lists (one per line, path:KEYWORD)")) })
      Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton(onClick = { runCatching { folder.mkdirs(); addList(File(folder, "starter.txt").apply { writeText(STARTER) }); version++ } }) { Text(t("ছোট তালিকা", "Starter list")) }
        TextButton(onClick = { picking = "-w" }) { Text(t("📂 ফোন/Kali থেকে বাছুন", "📂 Phone/Linux files")) }
        TextButton(onClick = { download("Discovery/Web-Content/common.txt") }) { Text("⬇ common") }
        TextButton(onClick = { download("Discovery/Web-Content/raft-medium-directories.txt") }) { Text("⬇ directories") }
        TextButton(onClick = { download("Discovery/DNS/subdomains-top1million-5000.txt") }) { Text("⬇ subdomains") }
      }
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        words.forEach { f -> FilterChip(f.path in lists.lines(), { if (f.path in lists.lines()) lists = lists.lines().filter { it != f.path }.joinToString("\n") else addList(f) }, { Text(f.name) }) }
      }
      if (message.isNotEmpty()) Text(message, color = Color(0xFFFDE047), fontSize = 13.sp)

      Text(t("প্রোফাইল", "Profile"), color = Color.White)
      val saved = remember(version) { prefs.all.keys.filter { it.startsWith("p:") }.sorted() }
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(false, { chosen.clear(); extra = ""; manual = null }, { Text(t("সব খালি", "Clear")) })
        ffufProfiles.forEach { p ->
          FilterChip(false, {
            chosen.clear(); chosen.putAll(p.options); manual = null
            val base = target.substringBefore("/FUZZ").substringBefore("/page?").removeSuffix("/login").trimEnd('/')
            if (base.isNotBlank()) target = base + p.path
          }, { Text(p.name) })
        }
        saved.forEach { key ->
          FilterChip(false, {
            chosen.clear(); manual = null
            prefs.getString(key, "").orEmpty().split('\u0001').filter { '\u0002' in it }.forEach { chosen[it.substringBefore('\u0002')] = it.substringAfter('\u0002') }
          }, { Text("★ " + key.drop(2)) })
        }
      }
      OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t("প্রোফাইলের নাম", "Profile name")) })
      Row {
        TextButton(enabled = name.isNotBlank(), onClick = {
          prefs.edit().putString("p:" + name.trim(), chosen.entries.joinToString("\u0001") { it.key + "\u0002" + it.value }).apply(); version++
        }) { Text(t("সেভ", "Save")) }
        TextButton(enabled = "p:" + name.trim() in saved, onClick = { prefs.edit().remove("p:" + name.trim()).apply(); version++ }) { Text(t("মুছুন", "Delete")) }
      }

      ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
        ffufGroups.forEachIndexed { i, g -> Tab(tab == i, { tab = i }, text = { Text(g.first) }) }
      }
      ffufGroups[tab].second.forEach { o ->
        fun toggle() { if (o.flag in chosen) chosen.remove(o.flag) else chosen[o.flag] = "" }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(o.flag in chosen, { toggle() })
          Column(Modifier.clickable { toggle() }) {
            Text(t(o.bn, o.en), color = Color.White, fontSize = 13.sp)
            Text(o.flag.replace("§", "…"), color = Color(0xFF67E8F9), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
          }
        }
        if (o.needsValue && o.flag in chosen) {
          OutlinedTextField(chosen[o.flag].orEmpty(), { chosen[o.flag] = it }, Modifier.fillMaxWidth(), singleLine = !o.many,
            label = { Text(t("মান লিখুন", "Value")) })
          if (o.flag.substringBefore(' ') in listOf("-request", "-config", "-cc", "-ck", "-scraperfile")) {
            TextButton(onClick = { picking = o.flag }) { Text(t("📂 ফাইল বাছুন", "📂 Choose file")) }
          }
        }
      }
      OutlinedTextField(extra, { extra = it }, Modifier.fillMaxWidth(), label = { Text(t("অতিরিক্ত আর্গুমেন্ট", "Extra arguments")) })
      OutlinedTextField(manual ?: ("ffuf " + arguments().joinToString(" ") { ffufQuoted(it) }), { manual = it }, Modifier.fillMaxWidth(),
        label = { Text(t("কমান্ড (নিজে বদলানো যায়)", "Command (editable)")) })
      if (manual != null) TextButton(onClick = { manual = null }) { Text(t("↺ অপশন থেকে কমান্ড বানাও", "↺ Build from options")) }
      val problem = ffufProblem(typed() ?: arguments())
      problem?.let { Text("⚠ " + t(it.first, it.second), color = Color(0xFFFDE047), fontSize = 13.sp) }
      Button(onClick = { scan() }, enabled = problem == null, modifier = Modifier.fillMaxWidth()) {
        Text(if (running) t("▶ আরেকটি শুরু", "▶ Start another") else t("▶ স্ক্যান শুরু", "▶ Start"))
      }
    }

    if (picking.isNotEmpty()) Sa4cFilePicker(bangla, { picking = "" }) { file ->
      if (picking == "-w") { addList(file); version++ } else chosen[picking] = file.path
      picking = ""
    }

    if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
    FfufJobs.list.forEach { job ->
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable { FfufJobs.current = job }) {
          Text((if (FfufJobs.current == job) "● " else "○ ") + job.status + "  " + job.title, color = Color.White, fontSize = 12.sp, maxLines = 2)
          if (job.running) Text(job.progress, color = Color(0xFF94A3B8), fontSize = 11.sp)
        }
        TextButton(onClick = { if (job.running) FfufJobs.stop(job) else { if (FfufJobs.current == job) FfufJobs.current = null; FfufJobs.list.remove(job) } }) {
          Text(if (job.running) t("থামাও", "Cancel") else "✕")
        }
      }
    }

    FfufResults(bangla) { target = it; manual = null }
    TextButton(onClick = { onTerminal("sa4c-tool ffuf") }) { Text(t(">_ টার্মিনালে খুলুন", ">_ Open in terminal")) }
    Text(t("শুধু নিজের বা অনুমতি পাওয়া সাইট পরীক্ষা করুন।", "Test only sites you own or may test."), color = Color(0xFF94A3B8), fontSize = 11.sp)
    if (ffuf.canExecute()) com.example.ui.ToolUninstallControl("ffuf", "pkg uninstall -y ffuf", bangla, onTerminal)
  }
}
