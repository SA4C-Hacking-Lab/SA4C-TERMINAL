package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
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

private const val GROUP = "ettercap"

@Composable
fun EttercapScreen(vm: ShellViewModel, onTerminal: (String) -> Unit) {
  val context = LocalContext.current
  val kali = remember { com.example.ui.kaliLauncher(context) }
  val installState by vm.installState.collectAsState()
  val kaliReady = Distro.KALI in vm.installedDistros
  val toolFound = com.example.ui.rememberKaliHas("ettercap", kaliReady)
  var bangla by rememberSaveable { mutableStateOf(true) }
  fun t(bn: String, en: String) = if (bangla) bn else en

  var picked by rememberSaveable { mutableStateOf<String?>(null) }
  var showPicker by remember { mutableStateOf(false) }
  val jobs = KaliJobs.listFor(GROUP)
  val current by KaliJobs.currentFor(GROUP)
  val running = jobs.any { it.running }
  val log = current?.log.orEmpty()
  val findings = remember(log) { parseEttercapFindings(log) }
  val kaliPath = remember(picked) { picked?.let { kaliPathFor(context, File(it)) } }

  fun shQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"

  fun analyze() {
    val path = kaliPath ?: return
    KaliJobs.start(context.applicationContext, GROUP, "ettercap -T -q -r ${path.substringAfterLast('/')}", kali, "ettercap -T -q -r ${shQuote(path)}")
  }

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text("🕸 Ettercap", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    LanguageChips(bangla) { bangla = it }
    Text(
      t("ফোনে root ছাড়া লাইভ ARP poisoning/MITM চলে না, তাই এটা আগে থেকে ধারণ করা .pcap ফাইল বিশ্লেষণ করে এবং এতে cleartext ইউজার/পাস পাওয়া গেলে দেখায়।",
        "There's no live ARP poisoning/MITM without root on a phone, so this analyzes a .pcap file you already captured and flags any cleartext user/pass it finds in it."),
      color = Color(0xFF94A3B8), fontSize = 11.sp,
    )

    if (!kaliReady) {
      Text(t("Ettercap চলে Kali Linux-এর ভেতরে। আগে Kali ইনস্টল করুন।", "Ettercap runs inside Kali Linux. Install Kali first."), color = Color.White)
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
      Button(onClick = { analyze() }, enabled = !running && kaliPath != null, modifier = Modifier.fillMaxWidth()) {
        Text(t("🔎 ক্যাপচার বিশ্লেষণ করুন", "🔎 Analyze capture"))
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

    EttercapResults(log, findings, bangla)
    TextButton(onClick = { onTerminal("kali sh -c \"cd /sa4c-home && bash\"") }) { Text(t(">_ টার্মিনালে খুলুন", ">_ Open in terminal")) }
    Text(t("শুধু নিজের বা অনুমতি পাওয়া নেটওয়ার্কের ক্যাপচার বিশ্লেষণ করুন।", "Only analyze captures from your own or authorized networks."), color = Color(0xFFFDE047), fontSize = 11.sp)
    if (toolFound == true) com.example.ui.ToolUninstallControl("Ettercap", "SA4C_DISTRO=kali sa4c-pkg remove ettercap-graphical ettercap-text-only", bangla, onTerminal)
  }

  if (showPicker) Sa4cFilePicker(bangla, onDismiss = { showPicker = false }) { file -> picked = file.absolutePath; showPicker = false }
}
