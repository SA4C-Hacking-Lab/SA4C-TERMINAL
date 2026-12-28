package com.example.ui.screens

import android.content.Context
import android.os.Environment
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.example.shell.ShellEnv
import com.example.ui.LanguageChips
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The path under which Kali (in PRoot) sees an Android file; other files are copied into home. */
private fun wsGuestPath(context: Context, file: File): String {
  val path = file.canonicalPath
  val rootfs = File(context.filesDir, "distro/kali").canonicalPath + "/"
  val home = File(context.filesDir, "home").canonicalPath + "/"
  val phone = Environment.getExternalStorageDirectory().canonicalPath + "/"
  return when {
    path.startsWith(rootfs) -> "/" + path.removePrefix(rootfs)
    path.startsWith(home) -> "/sa4c-home/" + path.removePrefix(home)
    path.startsWith(phone) -> "/sdcard/" + path.removePrefix(phone)
    else -> {
      val copy = File(context.filesDir, "home/pcap/" + file.name)
      copy.parentFile?.mkdirs()
      file.copyTo(copy, overwrite = true)
      "/sa4c-home/pcap/" + file.name
    }
  }
}

/** Wireshark's engine (tshark, inside Kali) with a touch interface. */
@Composable
fun WiresharkScreen(onTerminal: (String) -> Unit) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val scope = rememberCoroutineScope()
  val rootfs = remember { File(context.filesDir, "distro/kali") }
  val prefs = remember { context.getSharedPreferences("sa4c-wireshark", 0) }
  var bangla by rememberSaveable { mutableStateOf(true) }
  var capture by rememberSaveable { mutableStateOf("") }
  var filter by rememberSaveable { mutableStateOf("") }
  var page by rememberSaveable { mutableStateOf(0) }
  var group by rememberSaveable { mutableStateOf(0) }
  var extra by rememberSaveable { mutableStateOf("") }
  var manual by rememberSaveable { mutableStateOf<String?>(null) }
  var picking by remember { mutableStateOf("") }
  var packets by remember { mutableStateOf(emptyList<WsPacket>()) }
  var selected by remember { mutableStateOf<WsPacket?>(null) }
  var detail by remember { mutableStateOf("") }
  var output by remember { mutableStateOf("") }
  var message by remember { mutableStateOf("") }
  var work by remember { mutableStateOf<Job?>(null) }
  var process by remember { mutableStateOf<Process?>(null) }
  var recent by remember { mutableStateOf(prefs.getString("files", "").orEmpty().lines().filter { it.isNotEmpty() }) }
  var commands by remember { mutableStateOf(prefs.getString("commands", "").orEmpty().lines().filter { it.isNotEmpty() }) }
  val chosen = remember { mutableStateMapOf<String, String>() }
  var running by remember { mutableStateOf(false) }
  fun t(bn: String, en: String) = if (bangla) bn else en

  fun stop() {
    process?.destroy()
    work?.cancel()
    work = null
    running = false
  }

  /** Runs tshark in Kali and gives each output line to [onLine] until it returns false. */
  fun tshark(args: List<String>, done: (String) -> Unit, onLine: (String) -> Boolean) {
    stop()
    message = ""
    running = true
    work = scope.launch {
      val errors = File(context.cacheDir, "tshark-${System.currentTimeMillis()}.err")
      try {
        withContext(Dispatchers.IO) {
          val env = ShellEnv.build(context, native = true)
          val prefix = env.first { it.startsWith("SA4C_PREFIX=") }.substringAfter('=')
          val builder = ProcessBuilder(listOf("/system/bin/sh", "$prefix/bin/sa4c-distro", "--root", "kali", "tshark") + args).redirectError(errors)
          builder.environment().clear()
          env.forEach { builder.environment()[it.substringBefore('=')] = it.substringAfter('=') }
          val p = builder.start()
          process = p
          p.outputStream.close()
          try {
            val reader = p.inputStream.bufferedReader()
            while (true) {
              val line = reader.readLine() ?: break
              ensureActive()
              if (!onLine(line)) break
            }
          } finally {
            p.destroy()
          }
        }
        running = false
        done(runCatching { errors.readText().takeLast(4000) }.getOrDefault(""))
      } catch (e: Exception) {
        ensureActive()
        running = false
        message = e.message.orEmpty()
      } finally {
        errors.delete()
      }
    }
  }

  fun analyse() {
    val found = mutableListOf<WsPacket>()
    selected = null
    packets = emptyList()
    val filterArgs = if (filter.isBlank()) emptyList() else listOf("-Y", filter.trim())
    tshark(listOf("-r", capture, "-n", "-o", WS_COLUMNS, "-T", "tabs") + filterArgs, { errors ->
      packets = found.toList()
      message = if (found.isEmpty()) errors.ifBlank { t("কোনো প্যাকেট মেলেনি।", "No packets matched.") } else ""
    }) { line -> parseWsPacket(line)?.let { found.add(it) }; found.size < 3000 }
  }

  /** Runs any tshark command and shows its text on the output page. */
  fun show(args: List<String>) {
    val text = StringBuilder()
    output = ""
    page = 3
    tshark(args, { errors -> output = text.toString() + errors }) { line -> text.appendLine(line); text.length < 200_000 }
  }

  fun open(packet: WsPacket) {
    selected = packet
    detail = t("খোলা হচ্ছে…", "Loading…")
    val text = StringBuilder()
    tshark(listOf("-r", capture, "-n", "-Y", "frame.number==${packet.no}", "-V", "-x"), { errors -> detail = text.toString().ifEmpty { errors } }) { line ->
      text.appendLine(line); text.length < 100_000
    }
  }

  fun arguments(): List<String> {
    val out = mutableListOf<String>()
    if (capture.isNotBlank()) out.addAll(listOf("-r", capture))
    if (filter.isNotBlank()) out.addAll(listOf("-Y", filter.trim()))
    wsGroups.flatMap { it.second }.filter { it.flag in chosen }.forEach { o ->
      if (o.kind.isEmpty()) out.add(o.flag)
      else {
        val value = chosen[o.flag].orEmpty()
        (if (o.kind == "m") value.lines() else listOf(value)).filter { it.isNotBlank() }.forEach { out.addAll(listOf(o.flag, it.trim())) }
      }
    }
    out.addAll(amassWords(extra))
    return out
  }

  fun typed() = manual?.let { amassWords(it).let { w -> if (w.firstOrNull() == "tshark") w.drop(1) else w } }

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text("🦈 Wireshark", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    LanguageChips(bangla) { bangla = it }
    if (!File(rootfs, ".sa4c-installed").exists()) {
      Text(t("আগে MENU থেকে Kali Linux ইনস্টল করুন।", "Install Kali Linux from MENU first."), color = Color.White)
    } else if (!File(rootfs, "usr/bin/tshark").exists()) {
      Text(t("Kali-তে tshark ইনস্টল করতে হবে।", "tshark has to be installed in Kali."), color = Color.White)
      Button(onClick = { onTerminal("sa4c-tool wireshark") }) { Text(t("ইনস্টল করুন", "Install")) }
    } else {
      Button(onClick = { picking = "-r" }, modifier = Modifier.fillMaxWidth()) { Text(t("📂 ক্যাপচার ফাইল খুলুন (pcap)", "📂 Open a capture file")) }
      if (capture.isNotEmpty()) Text(capture, color = Color(0xFF67E8F9), fontSize = 12.sp)
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        recent.forEach { r -> FilterChip(capture == r, { capture = r; packets = emptyList() }, { Text(r.substringAfterLast('/')) }) }
      }
      OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t("ডিসপ্লে ফিল্টার (-Y)", "Display filter (-Y)")) })
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        wsFilters.forEach { f -> FilterChip(filter == f, { filter = f }, { Text(f.ifEmpty { t("সব", "All") }) }) }
      }
      if (running) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        TextButton(onClick = { stop() }) { Text(t("থামাও", "Cancel")) }
      }
      if (message.isNotEmpty()) SelectionContainer { Text(message, color = Color(0xFFFDE047), fontSize = 12.sp) }

      ScrollableTabRow(selectedTabIndex = page, edgePadding = 0.dp) {
        listOf(t("প্যাকেট", "Packets"), t("পরিসংখ্যান", "Statistics"), t("সব অপশন", "All options"), t("আউটপুট", "Output")).forEachIndexed { i, n ->
          Tab(page == i, { page = i }, text = { Text(n) })
        }
      }

      if (page == 0) {
        Button(onClick = { analyse() }, enabled = capture.isNotEmpty() && !running) { Text(t("▶ বিশ্লেষণ", "▶ Analyse")) }
        val one = selected
        if (one != null) {
          Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick = { selected = null }) { Text(t("⬅ তালিকা", "⬅ List")) }
            listOf("tcp", "udp", "tls", "http").forEach { proto ->
              TextButton(onClick = {
                val field = if (proto == "udp") "udp.stream" else "tcp.stream"
                val number = StringBuilder()
                tshark(listOf("-r", capture, "-Y", "frame.number==${one.no}", "-T", "fields", "-e", field), {
                  val stream = number.toString().trim()
                  if (stream.isEmpty()) message = t("এই প্যাকেটে সেই স্ট্রিম নেই।", "This packet has no such stream.")
                  else show(listOf("-r", capture, "-q", "-z", "follow,$proto,ascii,$stream"))
                }) { number.append(it); true }
              }) { Text("Follow $proto") }
            }
            TextButton(onClick = { clipboard.setText(AnnotatedString(detail)) }) { Text(t("কপি", "Copy")) }
          }
          SelectionContainer {
            Text(detail, Modifier.horizontalScroll(rememberScrollState()), color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 11.sp, softWrap = false)
          }
        } else {
          if (packets.isNotEmpty()) Text(t("${packets.size}টি প্যাকেট (সর্বোচ্চ ৩০০০)", "${packets.size} packets (max 3000)"), color = Color(0xFF94A3B8), fontSize = 11.sp)
          packets.take(500).forEach { p ->
            val color = when { "TCP" in p.protocol -> 0xFFE2E8F0; "UDP" in p.protocol || "DNS" in p.protocol -> 0xFF67E8F9; "HTTP" in p.protocol -> 0xFF86EFAC; "TLS" in p.protocol -> 0xFFC4B5FD; else -> 0xFFFDE047 }
            Column(Modifier.fillMaxWidth().background(Color(0xFF0B1020)).clickable { open(p) }.padding(6.dp)) {
              Text("#${p.no}  ${p.protocol}  ${p.source} → ${p.destination}", color = Color(color), fontSize = 12.sp)
              Text("${p.time}s • ${p.length} B • ${p.info}", color = Color(0xFF94A3B8), fontSize = 11.sp, maxLines = 2)
            }
          }
          if (packets.size > 500) Text(t("৫০০টা দেখানো হচ্ছে; ফিল্টার দিয়ে ছোট করুন।", "Showing 500; narrow with a filter."), color = Color(0xFF94A3B8), fontSize = 11.sp)
        }
      }

      if (page == 1) {
        wsStats.forEach { (label, z) ->
          TextButton(enabled = capture.isNotEmpty() && !running, onClick = { show(listOf("-r", capture, "-q", "-z", z)) }) { Text("📊 $label  ($z)") }
        }
        Text(t("ফাইল বের করুন (/sdcard/SA4C-export)", "Export objects to /sdcard/SA4C-export"), color = Color.White, fontSize = 13.sp)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
          listOf("http", "smb", "tftp", "imf", "dicom").forEach { proto ->
            TextButton(enabled = capture.isNotEmpty() && !running, onClick = {
              show(listOf("-r", capture, "-q", "--export-objects", "$proto,/sdcard/SA4C-export/$proto"))
            }) { Text(proto) }
          }
        }
      }

      if (page == 2) {
        Text(t("লাইভ ক্যাপচারে আসল root লাগে; root ছাড়া ফাইল বিশ্লেষণ চলবে।", "Live capture needs real root; files work without it."), color = Color(0xFFFDE047), fontSize = 12.sp)
        ScrollableTabRow(selectedTabIndex = group, edgePadding = 0.dp) {
          wsGroups.forEachIndexed { i, g -> Tab(group == i, { group = i }, text = { Text(g.first) }) }
        }
        wsGroups[group].second.forEach { o ->
          fun toggle() { if (o.flag in chosen) chosen.remove(o.flag) else chosen[o.flag] = o.choices.firstOrNull().orEmpty() }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(o.flag in chosen, { toggle() })
            Column(Modifier.clickable { toggle() }) {
              Text(t(o.bn, o.en), color = Color.White, fontSize = 13.sp)
              Text(o.flag, color = Color(0xFF67E8F9), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
          }
          if (o.flag in chosen && o.kind == "c") Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            o.choices.forEach { c -> FilterChip(chosen[o.flag] == c, { chosen[o.flag] = c }, { Text(c) }) }
          } else if (o.flag in chosen && o.kind.isNotEmpty()) {
            OutlinedTextField(chosen[o.flag].orEmpty(), { chosen[o.flag] = it }, Modifier.fillMaxWidth(), singleLine = o.kind != "m",
              label = { Text(if (o.kind == "m") t("প্রতি লাইনে একটা", "One per line") else t("মান লিখুন", "Value")) })
            if (o.kind == "f") TextButton(onClick = { picking = o.flag }) { Text(t("📂 ফাইল বাছুন", "📂 Choose file")) }
          }
        }
        OutlinedTextField(extra, { extra = it }, Modifier.fillMaxWidth(), label = { Text(t("অতিরিক্ত আর্গুমেন্ট", "Extra arguments")) })
        OutlinedTextField(manual ?: ("tshark " + arguments().joinToString(" ") { amassQuoted(it) }), { manual = it }, Modifier.fillMaxWidth(),
          label = { Text(t("কমান্ড (নিজে বদলানো যায়)", "Command (editable)")) })
        Row {
          TextButton(onClick = { chosen.clear(); extra = ""; manual = null }) { Text(t("সব খালি", "Clear")) }
          TextButton(onClick = {
            val line = "tshark " + (typed() ?: arguments()).joinToString(" ") { amassQuoted(it) }
            commands = (listOf(line) + commands).distinct().take(15)
            prefs.edit().putString("commands", commands.joinToString("\n")).apply()
          }) { Text(t("★ কমান্ড সেভ", "★ Save command")) }
        }
        commands.forEach { c -> Text("★ $c", Modifier.clickable { manual = c }.padding(4.dp), color = Color(0xFF94A3B8), fontSize = 11.sp) }
        Button(onClick = { show(typed() ?: arguments()) }, enabled = !running, modifier = Modifier.fillMaxWidth()) { Text(t("▶ চালান", "▶ Run")) }
      }

      if (page == 3) {
        TextButton(onClick = { clipboard.setText(AnnotatedString(output)) }) { Text(t("কপি", "Copy")) }
        TextButton(onClick = {
          nmapPrint(context, "<pre style=\"white-space:pre-wrap\">" + escapeHtml(output) + "</pre>")
        }) { Text(t("প্রিন্ট / PDF", "Print / PDF")) }
        SelectionContainer {
          Text(output, Modifier.horizontalScroll(rememberScrollState()), color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 11.sp, softWrap = false)
        }
      }
    }

    if (picking.isNotEmpty()) Sa4cFilePicker(bangla, { picking = "" }) { file ->
      val flag = picking
      picking = ""
      runCatching { wsGuestPath(context, file) }.onSuccess { path ->
        if (flag == "-r") {
          capture = path
          packets = emptyList()
          selected = null
          recent = (listOf(path) + recent).distinct().take(6)
          prefs.edit().putString("files", recent.joinToString("\n")).apply()
        } else chosen[flag] = path
      }.onFailure { message = it.message.orEmpty() }
    }
    TextButton(onClick = { onTerminal("sa4c-tool wireshark") }) { Text(t(">_ টার্মিনালে খুলুন", ">_ Open in terminal")) }
    Text(t("শুধু নিজের বা অনুমতি পাওয়া ট্রাফিক বিশ্লেষণ করুন।", "Analyse only traffic you may inspect."), color = Color(0xFF94A3B8), fontSize = 11.sp)
  }
}
