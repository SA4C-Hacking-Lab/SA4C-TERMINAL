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

/** Splits a command line, keeping quoted parts together. Same approach as NmapScreen's. */
private fun sqlWords(text: String) = Regex("\"([^\"]*)\"|'([^']*)'|(\\S+)").findAll(text)
  .map { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty() }.toList()

private fun sqlQuoted(a: String) = if (a.none { it.isWhitespace() }) a else if ('"' in a) "'$a'" else "\"$a\""

/** Sqlmap with a touch interface, running entirely on the phone (native prefix, no root needed). */
@Composable
fun SqlmapScreen(onTerminal: (String) -> Unit) {
  val context = LocalContext.current
  val prefix = remember { NativeBootstrap.prefix(ShellEnv.filesDir(context)) }
  val sqlmap = remember { File(prefix, "bin/sqlmap") }
  var bangla by rememberSaveable { mutableStateOf(true) }
  var target by rememberSaveable { mutableStateOf("") }
  var profile by rememberSaveable { mutableStateOf(-1) }
  var tab by rememberSaveable { mutableStateOf(0) }
  var extra by rememberSaveable { mutableStateOf("") }
  val chosen = remember { mutableStateMapOf<String, String>() }
  val running = SqlmapJobs.list.any { it.running }
  var manual by rememberSaveable { mutableStateOf<String?>(null) }
  val prefs = remember { context.getSharedPreferences("sa4c-sqlmap", 0) }
  var recent by remember { mutableStateOf(prefs.getString("targets", "").orEmpty().lines().filter { it.isNotEmpty() }) }
  fun t(bn: String, en: String) = if (bangla) bn else en

  fun arguments(): List<String> {
    val base = if (profile >= 0) sqlWords(sqlmapProfiles.getOrNull(profile)?.second.orEmpty()) else emptyList()
    val picked = sqlmapGroups.flatMap { it.second }.filter { it.flag in chosen }.flatMap { o ->
      val value = chosen[o.flag].orEmpty().trim()
      if (o.needsValue && value.isEmpty() && !o.optional) emptyList()
      else o.flag.split(" ").map { it.replace("§", value) }
    }
    return base + picked + sqlWords(extra)
  }

  fun targetArgs(): List<String> = if (target.isBlank()) emptyList() else listOf("-u", target.trim())

  fun scan() {
    val typed = manual?.let { sqlWords(it).let { w -> if (w.firstOrNull() == "sqlmap") w.drop(1) else w } }
    val args = typed ?: (targetArgs() + arguments())
    if (typed == null && target.isNotBlank()) {
      recent = (listOf(target.trim()) + recent).distinct().take(8)
      prefs.edit().putString("targets", recent.joinToString("\n")).apply()
    }
    val id = System.currentTimeMillis()
    val command = listOf(sqlmap.path) + args
    SqlmapJobs.start(context.applicationContext, id, "sqlmap " + args.joinToString(" "), command)
  }

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text("🗄 Sqlmap", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    LanguageChips(bangla) { bangla = it }

    if (!sqlmap.canExecute()) {
      Text(t("Sqlmap এখনো ইনস্টল করা নেই। ইন্টারনেট থেকে ডাউনলোড হবে।", "Sqlmap is not installed yet. It will be downloaded."), color = Color.White)
      Button(
        enabled = !running,
        onClick = {
          val apt = File(prefix, "bin/apt-get").path
          val sh = File(prefix, "bin/sh").path
          SqlmapJobs.start(context.applicationContext, System.currentTimeMillis(), "install sqlmap", listOf(sh, "-c", "\"$apt\" update && \"$apt\" install -y sqlmap"))
        },
      ) { Text(t("অনুমতি দিন ও ইনস্টল করুন", "Allow and install")) }
    } else {
      OutlinedTextField(target, { target = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t("টার্গেট URL (প্যারামিটারসহ)", "Target URL (with a parameter)")) })
      if (recent.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          recent.forEach { r -> FilterChip(target == r, { target = r }, { Text(r) }) }
        }
      }
      Text(t("প্রোফাইল", "Profile"), color = Color.White)
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(profile == -1, { profile = -1 }, { Text(t("কোনোটি না", "None")) })
        sqlmapProfiles.forEachIndexed { i, p -> FilterChip(profile == i, { profile = i }, { Text(p.first) }) }
      }

      ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
        sqlmapGroups.forEachIndexed { i, g -> Tab(tab == i, { tab = i }, text = { Text(g.first) }) }
      }
      sqlmapGroups[tab].second.forEach { o ->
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
        manual ?: ("sqlmap " + (targetArgs() + arguments()).joinToString(" ") { sqlQuoted(it) }),
        { manual = it }, Modifier.fillMaxWidth(),
        label = { Text(t("কমান্ড (নিজে বদলানো যায়)", "Command (editable)")) },
      )
      if (manual != null) TextButton(onClick = { manual = null }) { Text(t("↺ অপশন থেকে কমান্ড বানাও", "↺ Build from options")) }
      val problem = manual?.let { sqlmapProblem(sqlWords(it), true) } ?: sqlmapProblem(arguments(), target.isNotBlank())
      problem?.let { Text("⚠ " + t(it.first, it.second), color = Color(0xFFFDE047), fontSize = 13.sp) }
      Button(onClick = { scan() }, enabled = problem == null, modifier = Modifier.fillMaxWidth()) {
        Text(if (running) t("▶ আরেকটি স্ক্যান শুরু", "▶ Start another scan") else t("▶ স্ক্যান শুরু", "▶ Start scan"))
      }
      Text(
        t("--batch ছাড়া sqlmap মাঝে মাঝে প্রশ্ন করতে পারে; টার্মিনালে খুলে উত্তর দিন।",
          "Without --batch, sqlmap may pause to ask a question; open it in the terminal to answer."),
        color = Color(0xFF94A3B8), fontSize = 11.sp,
      )
    }

    if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
    SqlmapJobs.list.forEach { job ->
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          (if (SqlmapJobs.current == job) "● " else "○ ") + job.status + "  " + job.title,
          Modifier.weight(1f).clickable { SqlmapJobs.current = job }, color = Color.White, fontSize = 12.sp, maxLines = 2,
        )
        TextButton(onClick = { if (job.running) SqlmapJobs.stop(job) else { if (SqlmapJobs.current == job) SqlmapJobs.current = null; SqlmapJobs.list.remove(job) } }) {
          Text(if (job.running) t("থামাও", "Cancel") else "✕")
        }
      }
    }

    SqlmapResults(SqlmapJobs.result, SqlmapJobs.output, bangla)
    TextButton(onClick = { onTerminal("sa4c-tool sqlmap") }) { Text(t(">_ টার্মিনালে খুলুন", ">_ Open in terminal")) }
    Text(t("শুধু নিজের বা অনুমতি পাওয়া সাইট পরীক্ষা করুন।", "Test only sites you own or may test."), color = Color(0xFF94A3B8), fontSize = 11.sp)
    if (sqlmap.canExecute()) com.example.ui.ToolUninstallControl("Sqlmap", "pkg uninstall -y sqlmap", bangla, onTerminal)
  }
}
