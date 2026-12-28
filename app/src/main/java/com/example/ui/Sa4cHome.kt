package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.shell.Distro
import com.example.shell.ShellViewModel
import com.example.ui.screens.LinuxChooser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

const val SA4C_TELEGRAM = "https://t.me/SA4C_PUBLIC"

private val Cyan = Color(0xFF22D3EE)
private val Purple = Color(0xFFA855F7)
private val Green = Color(0xFF22C55E)
private val Blue = Color(0xFF3B82F6)
private val Orange = Color(0xFFF97316)
private val Panel = Color(0xFF0B1020)

private fun openLink(context: Context, url: String): Boolean =
  runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    .onFailure { Toast.makeText(context, "No app can open $url", Toast.LENGTH_LONG).show() }
    .isSuccess

/** Shown only until the first time: the channel link must be opened, and the screen stays 10 seconds. */
@Composable
fun TelegramGate(onDone: () -> Unit) {
  val context = LocalContext.current
  var left by rememberSaveable { mutableIntStateOf(10) }
  var opened by rememberSaveable { mutableStateOf(false) }
  LaunchedEffect(Unit) {
    while (left > 0) {
      delay(1000)
      left--
    }
  }
  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().padding(28.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Image(painterResource(R.drawable.img_blackhatl_logo), contentDescription = "SA4C", modifier = Modifier.size(180.dp))
    Spacer(Modifier.height(16.dp))
    Text("SA4C TERMINAL", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
    Text("DREAM • LEARN • HACK • GROW", color = Green, fontSize = 13.sp)
    Spacer(Modifier.height(28.dp))
    Text(
      "আমাদের টেলিগ্রাম চ্যানেলে যোগ দিন\nJoin our Telegram channel to continue",
      color = Color.White,
      textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(20.dp))
    Button(
      onClick = {
        // A phone with nothing able to open the link must not be locked out.
        openLink(context, SA4C_TELEGRAM)
        opened = true
      },
      colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF229ED9), contentColor = Color.White),
      modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
      Text("✈  Join Telegram / জয়েন করুন", fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
    Spacer(Modifier.height(14.dp))
    Button(onClick = onDone, enabled = opened && left == 0, modifier = Modifier.fillMaxWidth()) {
      Text(
        when {
          left > 0 -> "অপেক্ষা করুন… $left"
          !opened -> "আগে Join বাটনে চাপুন"
          else -> "Terminal খুলুন"
        }
      )
    }
  }
}

/** Logo and name, as on every SA4C screen. */
@Composable
fun Sa4cHeader(subtitle: String, onMore: (() -> Unit)?, modifier: Modifier = Modifier) {
  Row(
    modifier = modifier.fillMaxWidth().background(Color.Black).padding(horizontal = 12.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Image(painterResource(R.drawable.img_blackhatl_logo), contentDescription = "SA4C logo", modifier = Modifier.size(48.dp))
    Spacer(Modifier.width(10.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text("SA4C TERMINAL", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
      Text(subtitle, color = Cyan, fontSize = 11.sp)
    }
    if (onMore != null) {
      Text("⋮", color = Color.White, fontSize = 24.sp, modifier = Modifier.clickable(onClick = onMore).padding(12.dp))
    }
  }
}

private data class SecurityTool(val id: String, val title: String, val icon: String, val needsKali: Boolean = true)

private val cliTools =
  listOf(
    SecurityTool("nmap", "Nmap", "👁", needsKali = false),
    SecurityTool("nikto", "Nikto", "🛡", needsKali = false),
    SecurityTool("sqlmap", "Sqlmap", "🗄", needsKali = false),
    SecurityTool("ffuf", "FFuf", "⚡", needsKali = false),
    SecurityTool("amass", "Amass", "🌐", needsKali = false),
  )
private val guiTools =
  listOf(
    SecurityTool("wireshark", "Wireshark", "🦈"),
    SecurityTool("burpsuite", "Burp Suite", "🔥"),
    SecurityTool("metasploit", "Metasploit", "Ⓜ"),
    SecurityTool("aircrack", "Aircrack", "📶"),
    SecurityTool("ettercap", "Ettercap", "🕸"),
  )

/** The main page behind the MENU key. */
@Composable
fun Sa4cMenu(
  shellVm: ShellViewModel,
  autoShow: Boolean,
  onAutoShow: (Boolean) -> Unit,
  onNavigate: (String) -> Unit,
  onTerminal: () -> Unit,
) {
  val context = LocalContext.current
  var dialog by remember { mutableStateOf<String?>(null) }
  var chooser by remember { mutableStateOf<String?>(null) }

  var info by remember { mutableStateOf<SecurityTool?>(null) }
  var showOtherApps by remember { mutableStateOf(false) }

  fun run(tool: SecurityTool) {
    if (tool.needsKali && Distro.KALI !in shellVm.installedDistros) {
      Toast.makeText(context, "${tool.title} needs Kali Linux. Pick a version; tap ${tool.title} again when it is installed.", Toast.LENGTH_LONG).show()
      chooser = "kali"
    } else {
      shellVm.runInNewTab("sa4c-tool ${tool.id}")
      onTerminal()
    }
  }

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(10.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    SectionTitle("⭐  BlackHat EL Tools", Purple)
    ToolRow(cliTools, Purple) {
      when (it.id) {
        "nmap" -> onNavigate(ROUTE_NMAP)
        "sqlmap" -> onNavigate(ROUTE_SQLMAP)
        "ffuf" -> onNavigate(ROUTE_FFUF)
        "nikto" -> onNavigate(ROUTE_NIKTO)
        "amass" -> onNavigate(ROUTE_AMASS)
        else -> info = it
      }
    }
    MenuButton("🕵  BlackHat OSINT Suite", Cyan) { onNavigate(ROUTE_BLACKHAT) }
    MenuButton("🧰  SA4C Tools (by sector)", Orange) { dialog = "sa4ctools" }
    MenuButton("📖  Command Guide: SA4C ও Linux/Kali", Cyan) { dialog = "guide" }
    QuickActions(
      installedDistros = shellVm.installedDistros,
      onRunNative = { shellVm.runInNewTab("sa4c-quick $it"); onTerminal() },
      onRunInDistro = { distro, cmd -> shellVm.runInNewTab("${distro.id} sh -c \"$cmd\""); onTerminal() },
    )
    InstalledLinux(shellVm, onOpen = { shellVm.runInNewTab(it.id); onTerminal() })
    MenuButton("🐧  Install Linux (optional): Kali, Ubuntu, Debian, Alpine", Green) { chooser = "all" }
    SectionTitle("🖥  GUI Tools & Utilities", Green)
    ToolRow(guiTools, Blue) { when (it.id) { "wireshark" -> onNavigate(ROUTE_WIRESHARK); "burpsuite" -> onNavigate(ROUTE_BURP); else -> info = it } }
    // This was previously only reachable from an unused legacy terminal screen, so it never showed
    // anywhere the person could actually find it.
    MenuButton("🧩  Other Apps", Orange) { showOtherApps = true }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      MenuButton("📦 Packages", Blue, Modifier.weight(1f)) { onNavigate(ROUTE_PACKAGES) }
      MenuButton("🖥 Desktop", Green, Modifier.weight(1f)) { onNavigate(ROUTE_DESKTOP) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      MenuButton("🛡 Permissions", Blue, Modifier.weight(1f)) { onNavigate(ROUTE_PERMISSIONS) }
      MenuButton("ℹ About App", Green, Modifier.weight(1f)) { dialog = "about" }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      MenuButton("⚙ Settings", Purple, Modifier.weight(1f)) { onNavigate(ROUTE_WORKSPACE) }
      MenuButton("✉ Developer", Orange, Modifier.weight(1f)) { dialog = "contact" }
    }
    Row(
      modifier = Modifier.fillMaxWidth().border(1.dp, Green, RoundedCornerShape(12.dp)).padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text("⚙  Auto Show Menu", color = Color(0xFFFDE047), fontWeight = FontWeight.Bold)
        Text("Show this menu automatically when the app opens", color = Color.White, fontSize = 11.sp)
      }
      Switch(checked = autoShow, onCheckedChange = onAutoShow)
    }
    MenuButton(">_  Back to Terminal (Hide Menu)", Purple, onClick = onTerminal)
    Text("Use security tools only on systems you own or are allowed to test.", color = Color(0xFF94A3B8), fontSize = 11.sp)
  }

  info?.let { tool ->
    ToolInfoDialog(tool.id, tool.title, onClose = { info = null }) { info = null; run(tool) }
  }

  chooser?.let { which ->
    LinuxChooser(shellVm, only = if (which == "kali") Distro.KALI else null, onDismiss = { chooser = null }, onPicked = onTerminal)
  }

  if (showOtherApps) com.example.update.AppStoreScreen(onClose = { showOtherApps = false })

  when (dialog) {
    "sa4ctools" -> Sa4cToolsDialog({ dialog = null }) { shellVm.runInNewTab(it); dialog = null; onTerminal() }
    "guide" -> CommandGuideDialog { dialog = null }
    "about" ->
      InfoDialog("About SA4C TERMINAL", onClose = { dialog = null }) {
        Text("Terminal, Linux userland and security toolkit by SA4C.\nDREAM • LEARN • HACK • GROW\n\nPresented by MD. Liton Islam")
      }
    "contact" ->
      InfoDialog("Developer Contact", onClose = { dialog = null }) {
        listOf(
          "🌐 Website" to "https://sa4cwebview.pages.dev",
          "✈ Telegram @SA4C_PUBLIC" to SA4C_TELEGRAM,
          "▶ YouTube @hacker_bd_official" to "https://youtube.com/@hacker_bd_official",
          "f Facebook /Liton23569" to "https://facebook.com/Liton23569",
          "♪ TikTok @black_hat_sa4c" to "https://tiktok.com/@black_hat_sa4c",
          "⌥ GitHub /SA4C2589" to "https://github.com/SA4C2589",
        ).forEach { (name, url) -> TextButton(onClick = { openLink(context, url) }) { Text(name) } }
      }
  }
}

/** Every installed distribution with its version and size, to open or uninstall it. */
@Composable
private fun InstalledLinux(vm: ShellViewModel, onOpen: (Distro) -> Unit) {
  var confirm by remember { mutableStateOf<Distro?>(null) }
  SectionTitle("📂  Installed Linux", Green)
  if (vm.installedDistros.isEmpty()) {
    Text("None. Linux is optional: native packages work without it.", color = Color(0xFF94A3B8), fontSize = 12.sp)
  }
  vm.installedDistros.toList().forEach { distro ->
    val size by produceState("…", distro, vm.removingDistro) {
      value = withContext(Dispatchers.IO) { folderSize(vm.installer.rootfsDir(distro).path) }
    }
    Row(
      modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(10.dp)).padding(10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(distro.title, color = Color.White, fontWeight = FontWeight.Bold)
        Text("${vm.installer.installedRelease(distro) ?: ""} • $size", color = Cyan, fontSize = 11.sp)
      }
      if (vm.removingDistro == distro) {
        Text("Removing…", color = Orange, fontSize = 12.sp)
      } else {
        TextButton(onClick = { onOpen(distro) }) { Text("Open", color = Green) }
        TextButton(onClick = { confirm = distro }) { Text("Uninstall", color = Color(0xFFF87171)) }
      }
    }
  }
  confirm?.let { distro ->
    AlertDialog(
      onDismissRequest = { confirm = null },
      title = { Text("Uninstall ${distro.title}?") },
      text = { Text("Everything inside this Linux is deleted. Your app home folder and native packages are kept.") },
      confirmButton = {
        TextButton(onClick = {
          vm.removeLinux(distro)
          confirm = null
        }) { Text("Uninstall") }
      },
      dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
    )
  }
}

/** Uses du, which does not follow symbolic links. */
private fun folderSize(path: String): String =
  runCatching {
    val process = ProcessBuilder("/system/bin/du", "-s", "-k", path).start()
    val kb = process.inputStream.bufferedReader().readText().trim().split(Regex("\\s+")).first().toLong()
    process.waitFor()
    if (kb >= 1024 * 1024) "%.1f GB".format(kb / 1048576.0) else "${kb / 1024} MB"
  }.getOrDefault("size unknown")

@Composable
private fun SectionTitle(text: String, color: Color) {
  Text(
    text,
    color = Color.White,
    fontWeight = FontWeight.Bold,
    modifier = Modifier.fillMaxWidth().border(1.dp, color, RoundedCornerShape(10.dp)).padding(10.dp),
  )
}

@Composable
private fun ToolRow(tools: List<SecurityTool>, color: Color, onClick: (SecurityTool) -> Unit) {
  val files = LocalContext.current.filesDir
  Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    tools.forEach { tool ->
      Column(
        modifier = Modifier.weight(1f).background(Panel, RoundedCornerShape(10.dp))
          .border(1.dp, color, RoundedCornerShape(10.dp)).clickable { onClick(tool) }.padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Text(tool.icon, fontSize = 22.sp, color = Cyan)
        Text(tool.title, color = Color.White, fontSize = 10.sp, maxLines = 1)
        // Where the tool runs, and whether it is already installed there.
        val command = when (tool.id) { "wireshark" -> "tshark"; "metasploit" -> "msfconsole"; "aircrack" -> "aircrack-ng"; else -> tool.id }
        val installed = java.io.File(files, (if (tool.needsKali) "distro/kali/usr/bin/" else "usr/bin/") + command).exists()
        Text((if (tool.needsKali) "Kali" else "Native") + if (installed) " ✓" else "", color = if (tool.needsKali) Cyan else Green, fontSize = 9.sp, maxLines = 1)
      }
    }
  }
}

@Composable
private fun MenuButton(text: String, color: Color, modifier: Modifier = Modifier.fillMaxWidth(), onClick: () -> Unit) {
  Text(
    text,
    color = Color.White,
    fontWeight = FontWeight.Bold,
    textAlign = TextAlign.Center,
    modifier = modifier.background(color.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
      .border(1.dp, color, RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(14.dp),
  )
}

@Composable
private fun InfoDialog(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
  AlertDialog(
    onDismissRequest = onClose,
    title = { Text(title) },
    text = { Column { content() } },
    confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
  )
}
