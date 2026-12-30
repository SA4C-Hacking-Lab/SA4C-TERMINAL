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
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.shell.NativeBootstrap
import com.example.shell.ShellEnv
import com.example.ui.LanguageChips
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

/** Splits a command line, keeping quoted parts together. */
private fun words(text: String) = Regex("\"([^\"]*)\"|'([^']*)'|(\\S+)").findAll(text)
  .map { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty() }.toList()

private fun quote(a: String) = "'" + a.replace("'", "'\\''") + "'"

private fun hasSu() = (System.getenv("PATH").orEmpty().split(':') + listOf("/system/bin", "/system/xbin", "/sbin"))
  .any { File(it, "su").exists() }

/** The phone's own Wi-Fi network as x.x.x.0/24, or empty. */
private fun localSubnet(): String =
  runCatching {
    NetworkInterface.getNetworkInterfaces().toList()
      .filter { it.name.startsWith("wlan") }
      .flatMap { it.inetAddresses.toList() }
      .filterIsInstance<Inet4Address>()
      .firstOrNull()?.hostAddress?.substringBeforeLast('.')?.plus(".0/24")
  }.getOrNull().orEmpty()

/** Nmap with a touch interface, running entirely on the phone. */
@Composable
fun NmapScreen(onTerminal: (String) -> Unit) {
  val context = LocalContext.current
  val prefix = remember { NativeBootstrap.prefix(ShellEnv.filesDir(context)) }
  val nmap = remember { File(prefix, "bin/nmap") }
  var bangla by rememberSaveable { mutableStateOf(true) }
  var target by rememberSaveable { mutableStateOf("") }
  var root by rememberSaveable { mutableStateOf(false) }
  val rootFound = remember { hasSu() }
  var profile by rememberSaveable { mutableStateOf(5) }
  var tab by rememberSaveable { mutableStateOf(0) }
  var extra by rememberSaveable { mutableStateOf("") }
  val chosen = remember { mutableStateMapOf<String, String>() }
  val running = NmapJobs.list.any { it.running }
  var notice by remember { mutableStateOf("") }
  var description by rememberSaveable { mutableStateOf("") }
  val folder = remember { File(context.filesDir, "nmap-scans") }
  val prefs = remember { context.getSharedPreferences("sa4c-nmap", 0) }
  var custom by remember { mutableStateOf(prefs.getString("profiles", "").orEmpty().lines().filter { '\t' in it }.map { Triple(it.substringBefore('\t'), it.substringAfter('\t'), false) }) }
  var recent by remember { mutableStateOf(prefs.getString("targets", "").orEmpty().lines().filter { it.isNotEmpty() }) }
  var profileName by rememberSaveable { mutableStateOf("") }
  var manual by rememberSaveable { mutableStateOf<String?>(null) }
  val profiles = nmapProfiles + custom
  fun t(bn: String, en: String) = if (bangla) bn else en

  fun arguments(): List<String> {
    val base = if (profile >= 0) words(profiles.getOrNull(profile)?.second.orEmpty()) else emptyList()
    val picked = nmapGroups.flatMap { it.second }.filter { it.flag in chosen && (root || !it.root) }.flatMap { o ->
      val value = chosen[o.flag].orEmpty().trim()
      if (o.flag == "-oX §" || o.flag == "--resume §" || (o.needsValue && value.isEmpty() && !o.optional)) emptyList()
      else o.flag.split(" ").map { it.replace("§", value) }
    }
    val own = picked + words(extra)
    // The person's -p replaces a profile's -F; nmap refuses both.
    return (if (own.any { it.startsWith("-p") }) base - "-F" else base) + own
  }

  fun quoted(a: String) = if (a.none { it.isWhitespace() }) a else if ('"' in a) "'$a'" else "\"$a\""

  fun saveProfiles(list: List<Triple<String, String, Boolean>>) {
    custom = list
    prefs.edit().putString("profiles", list.joinToString("\n") { it.first + "\t" + it.second }).apply()
  }

  fun scan() {
    // Options such as --iflist, -V or -h need no target.
    val typed = manual?.let { words(it).let { w -> if (w.firstOrNull() == "nmap") w.drop(1) else w } }
    val args = (typed ?: (arguments() + words(target))).toMutableList()
    var xmlCopy = if (typed == null) chosen["-oX §"].orEmpty().trim() else ""
    // The app adds its own -oX, and nmap accepts only one.
    var i = args.indexOfFirst { it == "-oX" || it == "-oA" }
    while (i >= 0) {
      val flag = args.removeAt(i)
      if (i < args.size) {
        val name = args.removeAt(i)
        xmlCopy = if (flag == "-oX") name else "$name.xml"
        if (flag == "-oA") args.addAll(i, listOf("-oN", "$name.nmap", "-oG", "$name.gnmap"))
      }
      i = args.indexOfFirst { it == "-oX" || it == "-oA" }
    }
    if (typed == null && target.isNotBlank()) {
      recent = (listOf(target.trim()) + recent).distinct().take(8)
      prefs.edit().putString("targets", recent.joinToString("\n")).apply()
    }
    val id = System.currentTimeMillis()
    val report = File(context.cacheDir, "nmap-result-$id.xml").apply { writeText("") }
    val resume = chosen["--resume §"].orEmpty().trim()
    val command =
      if (typed == null && resume.isNotEmpty()) listOf(nmap.path, "--resume", resume)
      else listOf(nmap.path, if (root) "--privileged" else "--unprivileged") + args + listOf("--stats-every", "3s", "-oX", report.path)
    NmapJobs.start(context.applicationContext, id, "nmap " + args.joinToString(" "), command, root, report, xmlCopy)
  }

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text("👁 Nmap", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    LanguageChips(bangla) { bangla = it }

    if (!nmap.canExecute()) {
      Text(t("Nmap এখনো ইনস্টল করা নেই। ইন্টারনেট থেকে ডাউনলোড হবে।", "Nmap is not installed yet. It will be downloaded."), color = Color.White)
      Button(
        enabled = !running,
        onClick = {
          val apt = File(prefix, "bin/apt-get").path
          val sh = File(prefix, "bin/sh").path
          NmapJobs.start(context.applicationContext, System.currentTimeMillis(), "install nmap", listOf(sh, "-c", "\"$apt\" update && \"$apt\" install -y nmap"), false, null, "")
        },
      ) { Text(t("অনুমতি দিন ও ইনস্টল করুন", "Allow and install")) }
    } else {
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(!root, { root = false; profile = 5 }, { Text(t("রুট ছাড়া", "No root")) })
        FilterChip(root, { root = true }, { Text(t("রুট", "Root")) }, enabled = rootFound)
      }
      OutlinedTextField(target, { target = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t("টার্গেট (IP, ডোমেইন, 192.168.1.0/24)", "Targets")) })
      TextButton(onClick = { val net = localSubnet(); if (net.isNotEmpty()) target = net else notice = t("Wi-Fi সংযোগ পাওয়া যায়নি।", "No Wi-Fi connection found.") }) {
        Text(t("📶 আমার Wi-Fi নেটওয়ার্ক বসাও", "📶 Use my Wi-Fi network"))
      }
      if (recent.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          recent.forEach { r -> FilterChip(target == r, { target = r }, { Text(r) }) }
        }
      }
      if (notice.isNotEmpty()) Text(notice, color = Color(0xFFFDE047))
      Text(t("প্রোফাইল", "Profile"), color = Color.White)
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(profile == -1, { profile = -1 }, { Text(t("কোনোটি না", "None")) })
        profiles.forEachIndexed { i, p -> FilterChip(profile == i, { profile = i }, { Text(p.first) }, enabled = root || !p.third) }
      }
      profiles.getOrNull(profile)?.let { p ->
        val about = nmapAbout.getOrNull(profile)?.let { t(it.first, it.second) } ?: prefs.getString("desc_" + p.first, "").orEmpty()
        if (about.isNotEmpty()) Text(about, color = Color(0xFF94A3B8), fontSize = 12.sp)
      }
      OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), label = { Text(t("প্রোফাইলের বিবরণ", "Profile description")) })
      OutlinedTextField(profileName, { profileName = it.replace("\t", " ").replace("\n", " ") }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t("নতুন প্রোফাইলের নাম", "New profile name")) })
      Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton(enabled = profileName.isNotBlank(), onClick = {
          val name = profileName.trim()
          val args = manual?.let { words(it).let { w -> if (w.firstOrNull() == "nmap") w.drop(1) else w } } ?: arguments()
          saveProfiles(custom.filter { it.first != name } + Triple(name, args.joinToString(" ") { quoted(it) }, false))
          profile = nmapProfiles.size + custom.lastIndex
          prefs.edit().putString("desc_" + name, description).apply()
          description = ""
          chosen.clear(); extra = ""; manual = null; profileName = ""
        }) { Text(t("প্রোফাইল সেভ", "Save profile")) }
        profiles.getOrNull(profile)?.let { own ->
          TextButton(onClick = {
            val mine = profile >= nmapProfiles.size
            profileName = if (mine) own.first else own.first + " (copy)"
            description = if (mine) prefs.getString("desc_" + own.first, "").orEmpty() else ""
            extra = own.second; profile = -1; chosen.clear(); manual = null
          }) { Text(t("এডিট", "Edit")) }
          if (profile >= nmapProfiles.size) TextButton(onClick = { saveProfiles(custom - own); profile = -1 }) { Text(t("মুছুন", "Delete")) }
        }
      }
      ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
        nmapGroups.forEachIndexed { i, g -> Tab(tab == i, { tab = i }, text = { Text(g.first) }) }
      }
      if (nmapGroups[tab].first == "Scripting") {
        NmapScripts(File(prefix, "share/nmap/scripts"), bangla, chosen["--script §"].orEmpty()) {
          if (it.isEmpty()) chosen.remove("--script §") else chosen["--script §"] = it
        }
      }
      nmapGroups[tab].second.forEach { o ->
        val usable = root || !o.root
        val blocked = isFlagBlocked(o.flag, chosen.keys, nmapConflictGroups)
        val enabled = usable && !blocked
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(o.flag in chosen && enabled, { on -> if (on) chosen[o.flag] = "" else chosen.remove(o.flag) }, enabled = enabled)
          Column {
            Text(
              t(o.bn, o.en) + if (!usable) t("  (রুট লাগবে)", "  (needs root)") else if (blocked) t("  (অন্য স্ক্যান-টাইপের সাথে চলে না)", "  (conflicts with chosen scan type)") else "",
              color = if (enabled) Color.White else Color.Gray, fontSize = 13.sp,
            )
            Text(o.flag.replace("§", "…"), color = Color(0xFF67E8F9), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
          }
        }
        if (o.needsValue && enabled && o.flag in chosen) {
          OutlinedTextField(chosen[o.flag].orEmpty(), { chosen[o.flag] = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(t("মান লিখুন", "Value")) })
        }
      }
      OutlinedTextField(extra, { extra = it }, Modifier.fillMaxWidth(), label = { Text(t("অতিরিক্ত আর্গুমেন্ট", "Extra arguments")) })
      OutlinedTextField(manual ?: ("nmap " + (arguments() + words(target)).joinToString(" ") { quoted(it) }), { manual = it }, Modifier.fillMaxWidth(),
        label = { Text(t("কমান্ড (নিজে বদলানো যায়)", "Command (editable)")) })
      if (manual != null) TextButton(onClick = { manual = null }) { Text(t("↺ অপশন থেকে কমান্ড বানাও", "↺ Build from options")) }
      val problem = manual?.let { nmapProblem(words(it), true) } ?: if (manual == null) nmapProblem(arguments(), target.isNotBlank()) else null
      problem?.let { Text("⚠ " + t(it.first, it.second), color = Color(0xFFFDE047), fontSize = 13.sp) }
      Button(onClick = { scan() }, enabled = problem == null, modifier = Modifier.fillMaxWidth()) {
        Text(if (running) t("▶ আরেকটি স্ক্যান শুরু", "▶ Start another scan") else t("▶ স্ক্যান শুরু", "▶ Start scan"))
      }
    }

    if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
    NmapJobs.list.forEach { job ->
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text((if (NmapJobs.current == job) "● " else "○ ") + job.status + "  " + job.title, Modifier.weight(1f).clickable { NmapJobs.current = job }, color = Color.White, fontSize = 12.sp, maxLines = 2)
        TextButton(onClick = { if (job.running) NmapJobs.stop(context, job) else { if (NmapJobs.current == job) NmapJobs.current = null; NmapJobs.list.remove(job) } }) {
          Text(if (job.running) t("থামাও", "Cancel") else "✕")
        }
      }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
      Checkbox(NmapJobs.combine, { NmapJobs.combine = it })
      Text(t("নতুন ফলাফল আগেরটার সাথে যোগ করো", "Add new results to the current ones"), color = Color.White, fontSize = 13.sp)
      TextButton(onClick = { NmapJobs.open(null, "") }) { Text(t("খালি করুন", "Clear")) }
    }
    NmapResults(NmapJobs.result, NmapJobs.output, folder, bangla) { scan, text -> NmapJobs.open(scan, text) }
    TextButton(onClick = { onTerminal("sa4c-tool nmap") }) { Text(t(">_ টার্মিনালে খুলুন", ">_ Open in terminal")) }
    Text(t("শুধু নিজের বা অনুমতি পাওয়া নেটওয়ার্ক স্ক্যান করুন।", "Scan only networks you own or may test."), color = Color(0xFF94A3B8), fontSize = 11.sp)
  }
}
