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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Metasploit, as a touch interface over msfconsole running inside the Kali proot. */
@Composable
fun MetasploitScreen(vm: ShellViewModel, onTerminal: (String) -> Unit) {
  val context = LocalContext.current
  val prefix = remember { NativeBootstrap.prefix(ShellEnv.filesDir(context)) }
  val kali = remember { File(prefix, "bin/kali") }
  val installState by vm.installState.collectAsState()
  val kaliReady = Distro.KALI in vm.installedDistros
  // Whether msfconsole actually runs inside this particular Kali install (Minimal doesn't ship
  // it, Full normally does) can't be read with a plain File.exists() check: metasploit-framework's
  // own binary is typically a symlink with an absolute target (e.g. into
  // /usr/share/metasploit-framework/...), and Java's File API resolves an absolute symlink against
  // the real Android filesystem, not against this rootfs — so it reports "missing" even when the
  // Full image has it. Checking from inside the proot itself (same way msfconsole is actually
  // launched) is the only way to get a real answer, so this runs `command -v msfconsole` through
  // the same `kali` launcher MetasploitJobs uses, instead of guessing from a host-side file path.
  var msfCheck by remember { mutableIntStateOf(-1) } // -1 checking, 0 absent, 1 present
  var recheck by remember { mutableIntStateOf(0) }
  LaunchedEffect(kaliReady, recheck) {
    if (!kaliReady) return@LaunchedEffect
    msfCheck = -1
    val ok = withContext(Dispatchers.IO) {
      runCatching {
        val env = ShellEnv.build(context.applicationContext, native = true)
        val builder = ProcessBuilder(kali.path, "sh", "-c", "command -v msfconsole >/dev/null 2>&1")
          .redirectErrorStream(true)
        builder.environment().clear()
        env.forEach { builder.environment()[it.substringBefore('=')] = it.substringAfter('=') }
        val p = builder.start()
        p.outputStream.close()
        p.inputStream.use { it.readBytes() }
        p.waitFor() == 0
      }.getOrDefault(false)
    }
    msfCheck = if (ok) 1 else 0
  }
  val msfChecking = kaliReady && msfCheck == -1
  val msfReady = kaliReady && msfCheck == 1
  // sa4c-pkg (= the "sa" package manager, same as the "pkg" / "Packages" screen uses) already
  // knows to run apt as root inside the chosen distro, so this is the same install path as
  // everything else in the app rather than a one-off apt-get call.
  val msfInstallCmd = "SA4C_DISTRO=kali sa4c-pkg install metasploit-framework"
  val msfUninstallCmd = "SA4C_DISTRO=kali sa4c-pkg remove metasploit-framework"
  var bangla by rememberSaveable { mutableStateOf(true) }
  fun t(bn: String, en: String) = if (bangla) bn else en

  var term by rememberSaveable { mutableStateOf("") }
  var moduleKind by rememberSaveable { mutableStateOf("") }
  var module by rememberSaveable { mutableStateOf("") }
  val sets = remember { mutableStateMapOf<String, String>() }
  val running = MetasploitJobs.list.any { it.running }
  val job = MetasploitJobs.current
  val log = job?.log.orEmpty()
  val searchHits = remember(log) { parseMsfSearch(log) }
  val options = remember(log) { parseMsfOptions(log) }
  val payloads = remember(log) { if ("show payloads" in (job?.title.orEmpty())) parseMsfPayloads(log) else emptyList() }
  val targets = remember(log) { if ("show targets" in (job?.title.orEmpty())) parseMsfTargets(log) else emptyList() }
  val info = remember(log) { if (job?.title.orEmpty().startsWith("info ")) parseMsfInfo(log) else null }

  fun run(title: String, resource: String) = MetasploitJobs.start(context.applicationContext, title, kali, resource)

  fun search() {
    run("search $term", "search ${term.trim()}\nexit -y")
  }

  fun refreshOptions() {
    run("use $moduleKind/$module", buildMsfResource(module, moduleKind, sets, "options", true))
  }

  fun act(action: String) {
    val title = when (action) {
      "payloads" -> "show payloads for $moduleKind/$module"
      "targets" -> "show targets for $moduleKind/$module"
      "info" -> "info $moduleKind/$module"
      else -> "$action $moduleKind/$module"
    }
    run(title, buildMsfResource(module, moduleKind, sets, action, exitAtEnd = action != "run"))
  }

  val problem = msfProblem(moduleKind, module, options, sets, "run")

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text("Ⓜ Metasploit", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    LanguageChips(bangla) { bangla = it }

    if (!kaliReady) {
      Text(
        t("Metasploit চলে Kali Linux-এর ভেতরে। আগে Kali ইনস্টল করুন।", "Metasploit runs inside Kali Linux. Install Kali first."),
        color = Color.White,
      )
      when (val st = installState) {
        is InstallState.Running -> {
          Text(st.step, color = Color(0xFF94A3B8), fontSize = 12.sp)
          LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        is InstallState.Failed -> Text("⚠ " + st.message, color = Color(0xFFF87171), fontSize = 12.sp)
        else -> Unit
      }
      Button(onClick = { vm.installLinux(Distro.KALI) }, enabled = installState !is InstallState.Running) {
        Text(t("Kali ইনস্টল করুন", "Install Kali"))
      }
    } else if (msfChecking) {
      Text(t("msfconsole আছে কিনা Kali-এর ভেতরে গিয়ে পরীক্ষা করা হচ্ছে…", "Checking inside Kali for msfconsole…"), color = Color(0xFF94A3B8))
      LinearProgressIndicator(Modifier.fillMaxWidth())
    } else if (!msfReady) {
      Text(
        t(
          "এই Kali ইনস্টলে Metasploit Framework (msfconsole) পাওয়া যায়নি — \"Minimal\" ইমেজে এটা আসে না (Full/NetHunter-এ সাধারণত থাকে)। আলাদা করে apt দিয়ে ইনস্টল করতে পারেন (~210 MB), অথবা ইতিমধ্যে ইনস্টল থাকলে নিচের বোতামে আবার চেক করুন।",
          "msfconsole wasn't found inside this Kali install — the Minimal image doesn't ship it (Full/NetHunter usually does). You can install it separately via apt (~210 MB), or if it's already there, tap check again below.",
        ),
        color = Color.White,
      )
      Button(onClick = { onTerminal(msfInstallCmd) }, modifier = Modifier.fillMaxWidth()) {
        Text(t("📥 Metasploit ইনস্টল করুন (apt)", "📥 Install Metasploit (apt)"))
      }
      TextButton(onClick = { recheck++ }) {
        Text(t("↻ আবার চেক করুন", "↻ Check again"))
      }
      Text(
        t(
          "ইনস্টল টার্মিনালে চলবে (রুট মোডে, যেহেতু apt-এর জন্য রুট দরকার)। শেষ হলে এই পেজে ফিরে এসে উপরের বোতাম দিয়ে চেক করুন।",
          "This runs in the terminal (as root — apt needs it). Once it finishes, come back and tap the button above to check again.",
        ),
        color = Color(0xFF94A3B8), fontSize = 12.sp,
      )
    } else {
      OutlinedTextField(term, { term = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t("সার্চ করুন (যেমন smb, ftp, module path)", "Search (e.g. smb, ftp, a module path)")) })
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        msfSearchPresets.forEach { (label, q) -> FilterChip(term == q, { term = q }, { Text(label) }) }
      }
      Button(onClick = { search() }, enabled = !running && term.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
        Text(t("🔎 সার্চ করুন", "🔎 Search"))
      }

      Text(t("বাছাই করা মডিউল", "Selected module"), color = Color.White, fontWeight = FontWeight.Bold)
      Text(
        if (module.isBlank()) t("(নিচে সার্চ ফলাফল থেকে একটা বেছে নিন)", "(pick one from the search results below)")
        else "$moduleKind/$module",
        color = if (module.isBlank()) Color(0xFF94A3B8) else Color(0xFF22D3EE), fontFamily = FontFamily.Monospace, fontSize = 13.sp,
      )
      if (module.isNotBlank()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          TextButton(onClick = { refreshOptions() }, enabled = !running) { Text(t("↻ অপশন দেখুন", "↻ Show options")) }
          TextButton(onClick = { act("info") }, enabled = !running) { Text(t("ℹ তথ্য", "ℹ Info")) }
          TextButton(onClick = { act("payloads") }, enabled = !running) { Text(t("পেলোড দেখুন", "Show payloads")) }
          TextButton(onClick = { act("targets") }, enabled = !running) { Text(t("টার্গেট দেখুন", "Show targets")) }
        }
        Text(t("মান লিখুন (SET)", "Set values"), color = Color.White)
        msfQuickSets.forEach { (name, label) ->
          val has = options.any { it.name == name } || name in sets
          if (has || sets.containsKey(name)) {
            OutlinedTextField(
              sets[name] ?: options.firstOrNull { it.name == name }?.current.orEmpty(),
              { sets[name] = it }, Modifier.fillMaxWidth(), singleLine = true,
              label = { Text("$name — ${t(label, label)}") },
            )
          }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          msfQuickSets.map { it.first }.filter { it !in sets }.forEach { name ->
            TextButton(onClick = { sets[name] = "" }) { Text("+ $name") }
          }
        }
        problem?.let { Text("⚠ " + t(it.first, it.second), color = Color(0xFFFDE047), fontSize = 13.sp) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          TextButton(onClick = { act("check") }, enabled = !running) { Text(t("পরীক্ষা করুন (check)", "Check")) }
          Button(onClick = { act("run") }, enabled = !running && problem == null) {
            Text(if (moduleKind == "exploit") t("▶ এক্সপ্লয়েট চালান", "▶ Run exploit") else t("▶ চালান", "▶ Run"))
          }
        }
      }
      Text(
        t("শুধু নিজের বা লিখিত অনুমতি পাওয়া সিস্টেমে ব্যবহার করুন — অননুমোদিত সিস্টেমে এক্সপ্লয়েট চালানো আইনত অপরাধ।",
          "Use only on systems you own or have written permission to test — running an exploit against a system without authorization is a crime."),
        color = Color(0xFFFDE047), fontSize = 11.sp,
      )
    }

    if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
    MetasploitJobs.list.forEach { j ->
      Row {
        Text(
          (if (MetasploitJobs.current == j) "● " else "○ ") + j.status + "  " + j.title,
          Modifier.weight(1f).clickable { MetasploitJobs.current = j }, color = Color.White, fontSize = 12.sp, maxLines = 2,
        )
        TextButton(onClick = { if (j.running) MetasploitJobs.stop(j) else { if (MetasploitJobs.current == j) MetasploitJobs.current = null; MetasploitJobs.list.remove(j) } }) {
          Text(if (j.running) t("থামাও", "Cancel") else "✕")
        }
      }
    }

    MetasploitResults(
      log, searchHits, options, payloads, targets, info, bangla,
      onPick = { kind, path -> moduleKind = kind; module = path; sets.clear(); refreshOptions() },
      onPickPayload = { p -> sets["PAYLOAD"] = p },
      onPickTarget = { id -> sets["TARGET"] = id },
    )
    TextButton(onClick = { onTerminal("kali sh -c \"msfconsole\"") }) { Text(t(">_ টার্মিনালে খুলুন (ইন্টারঅ্যাকটিভ)", ">_ Open in terminal (interactive)")) }
    com.example.ui.ToolUninstallControl("Metasploit", msfUninstallCmd, bangla, onTerminal)
  }
}
