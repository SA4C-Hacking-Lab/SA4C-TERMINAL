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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import com.example.shell.Distro
import com.example.shell.InstallState
import com.example.shell.ShellEnv
import com.example.shell.ShellViewModel
import com.example.ui.LanguageChips
import java.io.File

private const val GROUP = "wireshark"

@Composable
fun WiresharkScreen(vm: ShellViewModel, onTerminal: (String) -> Unit) {
  val context = LocalContext.current
  val kali = remember { com.example.ui.kaliLauncher(context) }
  val installState by vm.installState.collectAsState()
  val kaliReady = Distro.KALI in vm.installedDistros
  val toolFound = com.example.ui.rememberKaliHas("tshark", kaliReady)
  var bangla by rememberSaveable { mutableStateOf(true) }
  fun t(bn: String, en: String) = if (bangla) bn else en

  var picked by rememberSaveable { mutableStateOf<String?>(null) }
  var showPicker by remember { mutableStateOf(false) }
  var filter by rememberSaveable { mutableStateOf("") }
  val jobs = KaliJobs.listFor(GROUP)
  val current by KaliJobs.currentFor(GROUP)
  val running = jobs.any { it.running }
  val log = current?.log.orEmpty()
  val packets = remember(log) { parseTsharkPackets(log) }
  val reportLabel = remember(current) { tsharkReports.firstOrNull { (_, z) -> current?.title == "tshark report: $z" }?.first }
  val kaliPath = remember(picked) { picked?.let { kaliPathFor(context, File(it)) } }

  fun shQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"
  fun run(title: String, command: String) = KaliJobs.start(context.applicationContext, GROUP, title, kali, command)

  fun listPackets() {
    val path = kaliPath ?: return
    val args = "-r ${shQuote(path)}" + if (filter.isNotBlank()) " -Y ${shQuote(filter)}" else ""
    run("tshark $args", "tshark $args")
  }

  fun report(z: String) {
    val path = kaliPath ?: return
    run("tshark report: $z", "tshark -r ${shQuote(path)} -q -z $z")
  }

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text("🦈 Wireshark", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    LanguageChips(bangla) { bangla = it }
    Text(
      t("ফোনে root ছাড়া লাইভ ক্যাপচার হয় না, তাই এটা আগে থেকে ধারণ করা .pcap/.pcapng ফাইল বিশ্লেষণ করে (tshark দিয়ে)।",
        "There's no live capture without root on a phone, so this analyzes a .pcap/.pcapng file you already captured (via tshark)."),
      color = Color(0xFF94A3B8), fontSize = 11.sp,
    )

    if (!kaliReady) {
      Text(t("tshark চলে Kali Linux-এর ভেতরে। আগে Kali ইনস্টল করুন।", "tshark runs inside Kali Linux. Install Kali first."), color = Color.White)
      when (val st = installState) {
        is InstallState.Running -> { Text(st.step, color = Color(0xFF94A3B8), fontSize = 12.sp); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        is InstallState.Failed -> Text("⚠ " + st.message, color = Color(0xFFF87171), fontSize = 12.sp)
        else -> Unit
      }
      Button(onClick = { vm.installLinux(Distro.KALI) }, enabled = installState !is InstallState.Running) {
        Text(t("Kali ইনস্টল করুন (ন্যূনতম)", "Install Kali (minimal)"))
      }
    } else {
      Row {
        Text(
          picked?.substringAfterLast('/') ?: t("(কোনো ফাইল বাছা হয়নি)", "(no file picked)"),
          Modifier.weight(1f), color = if (picked == null) Color(0xFF94A3B8) else Color.White, fontFamily = FontFamily.Monospace, fontSize = 13.sp,
        )
        TextButton(onClick = { showPicker = true }) { Text(t("📁 ফাইল বাছুন", "📁 Pick file")) }
      }
      if (picked != null && kaliPath == null) {
        Text(t("এই ফাইলটা Kali থেকে দেখা যাচ্ছে না। আগে এটা \"Home\" বা \"Phone\" এলাকায় কপি করুন।",
          "Kali can't reach this file. Copy it into the \"Home\" or \"Phone\" area first."), color = Color(0xFFFDE047), fontSize = 12.sp)
      }

      Text(t("ফিল্টার", "Filter"), color = Color.White)
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        tsharkFilters.forEach { (label, f) -> FilterChip(filter == f, { filter = f }, { Text(label) }) }
      }
      OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t("কাস্টম ডিসপ্লে ফিল্টার (ঐচ্ছিক)", "Custom display filter (optional)")) })
      Button(onClick = { listPackets() }, enabled = !running && kaliPath != null, modifier = Modifier.fillMaxWidth()) {
        Text(t("🔎 প্যাকেট তালিকা দেখুন", "🔎 List packets"))
      }

      Text(t("রিপোর্ট", "Reports"), color = Color.White)
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        tsharkReports.forEach { (label, z) -> TextButton(onClick = { report(z) }, enabled = !running && kaliPath != null) { Text(label) } }
      }
    }

    if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
    jobs.forEach { j ->
      Row {
        Text(
          (if (current == j) "● " else "○ ") + j.status + "  " + j.title,
          Modifier.weight(1f).clickable { KaliJobs.currentFor(GROUP).value = j }, color = Color.White, fontSize = 12.sp, maxLines = 2,
        )
        TextButton(onClick = { if (j.running) KaliJobs.stop(j) else { if (current == j) KaliJobs.currentFor(GROUP).value = null; jobs.remove(j) } }) {
          Text(if (j.running) t("থামাও", "Cancel") else "✕")
        }
      }
    }

    WiresharkResults(log, packets, reportLabel, bangla)
    TextButton(onClick = { onTerminal("kali sh -c \"cd /sa4c-home && bash\"") }) { Text(t(">_ টার্মিনালে খুলুন", ">_ Open in terminal")) }
    Text(t("শুধু নিজের বা অনুমতি পাওয়া ট্রাফিকের ক্যাপচার বিশ্লেষণ করুন।", "Only analyze captures of your own or authorized traffic."), color = Color(0xFFFDE047), fontSize = 11.sp)
    if (toolFound == true) com.example.ui.ToolUninstallControl("Wireshark", "SA4C_DISTRO=kali sa4c-pkg remove wireshark tshark wireshark-common", bangla, onTerminal)
  }

  if (showPicker) Sa4cFilePicker(bangla, onDismiss = { showPicker = false }) { file -> picked = file.absolutePath; showPicker = false }
}
