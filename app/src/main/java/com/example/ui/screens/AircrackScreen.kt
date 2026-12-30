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
import com.example.shell.NativeBootstrap
import com.example.shell.ShellEnv
import com.example.shell.ShellViewModel
import com.example.ui.LanguageChips
import java.io.File

/** Aircrack-ng as a touch interface: analyze a picked capture file and crack any WPA handshake in it. */
@Composable
fun AircrackScreen(vm: ShellViewModel, onTerminal: (String) -> Unit) {
  val context = LocalContext.current
  val prefix = remember { NativeBootstrap.prefix(ShellEnv.filesDir(context)) }
  val kali = remember { File(prefix, "bin/kali") }
  val installState by vm.installState.collectAsState()
  val kaliReady = Distro.KALI in vm.installedDistros
  var bangla by rememberSaveable { mutableStateOf(true) }
  fun t(bn: String, en: String) = if (bangla) bn else en

  var picked by rememberSaveable { mutableStateOf<String?>(null) } // absolute path on the Android side
  var showPicker by remember { mutableStateOf(false) }
  var bssid by rememberSaveable { mutableStateOf("") }
  var wordlist by rememberSaveable { mutableStateOf("") }
  val running = AircrackJobs.list.any { it.running }
  val job = AircrackJobs.current
  val log = job?.log.orEmpty()
  val aps = remember(log) { parseAircrackList(log) }
  val crack = remember(log) { if ("aircrack-ng -b" in (job?.title.orEmpty())) parseAircrackCrack(log) else null }
  val kaliPath = remember(picked) { picked?.let { kaliPathFor(context, File(it)) } }
  val captureProblem = remember(picked) { picked?.let { captureFormatProblem(File(it)) } }

  fun run(title: String, command: String, stdin: String?) = AircrackJobs.start(context.applicationContext, title, kali, command, stdin)

  fun shQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"

  fun listNetworks() {
    val path = kaliPath ?: return
    run("aircrack-ng ${shQuote(path)}", "aircrack-ng ${shQuote(path)}", "1\n")
  }

  fun crackNow() {
    val path = kaliPath ?: return
    run("aircrack-ng -b $bssid ${shQuote(path)}", "aircrack-ng -b $bssid -w ${shQuote(wordlist.trim())} ${shQuote(path)}", "1\n")
  }

  val problem = captureProblem ?: aircrackProblem(kaliPath, bssid, wordlist)

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text("📶 Aircrack", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    LanguageChips(bangla) { bangla = it }
    Text(
      t("ফোনে root ছাড়া Wi-Fi monitor mode চলে না, তাই এটা লাইভ স্ক্যান করে না — শুধু আগে থেকে ধারণ করা .cap/.pcap ফাইল বিশ্লেষণ করে।",
        "There's no Wi-Fi monitor mode without root on a phone, so this doesn't scan live — it analyzes a .cap/.pcap file you already captured."),
      color = Color(0xFF94A3B8), fontSize = 11.sp,
    )

    if (!kaliReady) {
      Text(t("Aircrack-ng চলে Kali Linux-এর ভেতরে। আগে Kali ইনস্টল করুন।", "Aircrack-ng runs inside Kali Linux. Install Kali first."), color = Color.White)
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
        Text(
          t("এই ফাইলটা Kali থেকে দেখা যাচ্ছে না। আগে এটা \"Home\" বা \"Phone\" এলাকায় কপি করুন।",
            "Kali can't reach this file. Copy it into the \"Home\" or \"Phone\" area first."),
          color = Color(0xFFFDE047), fontSize = 12.sp,
        )
      }
      captureProblem?.let { Text("⚠ " + t(it.first, it.second), color = Color(0xFFF87171), fontSize = 12.sp) }
      Button(onClick = { listNetworks() }, enabled = !running && kaliPath != null && captureProblem == null, modifier = Modifier.fillMaxWidth()) {
        Text(t("🔎 ফাইল দেখুন (নেটওয়ার্ক/হ্যান্ডশেক তালিকা)", "🔎 View file (list networks/handshakes)"))
      }

      OutlinedTextField(bssid, { bssid = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t("BSSID (উপরের তালিকা থেকে বেছে নিন বা লিখুন)", "BSSID (pick from the list below or type it)")) })
      OutlinedTextField(wordlist, { wordlist = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t("ওয়ার্ডলিস্টের পাথ (Kali-র ভেতরের পাথ)", "Wordlist path (inside Kali)")) })
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        aircrackWordlists.forEach { w -> FilterChip(wordlist == w, { wordlist = w }, { Text(w.substringAfterLast('/')) }) }
      }
      problem?.let { Text("⚠ " + t(it.first, it.second), color = Color(0xFFFDE047), fontSize = 13.sp) }
      Button(onClick = { crackNow() }, enabled = !running && problem == null, modifier = Modifier.fillMaxWidth()) {
        Text(t("🔓 ক্র্যাক শুরু করুন", "🔓 Start cracking"))
      }
      Text(
        t("বড় ওয়ার্ডলিস্ট (যেমন rockyou.txt) অনেক সময় নিতে পারে; দরকারে থামান।",
          "A large wordlist (like rockyou.txt) can take a long time; cancel if needed."),
        color = Color(0xFF94A3B8), fontSize = 11.sp,
      )
    }

    if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
    AircrackJobs.list.forEach { j ->
      Row {
        Text(
          (if (AircrackJobs.current == j) "● " else "○ ") + j.status + "  " + j.title,
          Modifier.weight(1f).clickable { AircrackJobs.current = j }, color = Color.White, fontSize = 12.sp, maxLines = 2,
        )
        TextButton(onClick = { if (j.running) AircrackJobs.stop(j) else { if (AircrackJobs.current == j) AircrackJobs.current = null; AircrackJobs.list.remove(j) } }) {
          Text(if (j.running) t("থামাও", "Cancel") else "✕")
        }
      }
    }

    AircrackResults(log, aps, crack, bangla) { ap -> bssid = ap.bssid }
    TextButton(onClick = { onTerminal("kali sh -c \"cd /sa4c-home && bash\"") }) { Text(t(">_ টার্মিনালে খুলুন", ">_ Open in terminal")) }
    Text(t("শুধু নিজের Wi-Fi নেটওয়ার্কের ক্যাপচার ফাইল পরীক্ষা করুন।", "Only test capture files from your own Wi-Fi network."), color = Color(0xFFFDE047), fontSize = 11.sp)
  }

  if (showPicker) {
    Sa4cFilePicker(bangla, onDismiss = { showPicker = false }) { file -> picked = file.absolutePath; showPicker = false }
  }
}
