package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.provider.Settings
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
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
import com.example.ui.LanguageChips
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** kind: "" switch, t text, f file, fm files (flag repeated), j goes to Java before -jar. */
private class BurpOption(val flag: String, val kind: String, val bn: String, val en: String)

/** Every argument on PortSwigger's "Launching Burp Suite from the command line" page. */
private val burpOptions = listOf(
  BurpOption("--project-file", "t", "প্রজেক্ট ফাইল (না থাকলে তৈরি হবে; Community-তে সীমিত)", "Project file"),
  BurpOption("--config-file", "fm", "প্রজেক্ট কনফিগ ফাইল (একাধিক)", "Project config files"),
  BurpOption("--user-config-file", "fm", "ইউজার কনফিগ ফাইল (একাধিক)", "User config files"),
  BurpOption("--auto-repair", "", "নষ্ট প্রজেক্ট ফাইল ঠিক করো", "Repair the project file"),
  BurpOption("--unpause-spider-and-scanner", "", "Spider/Scanner পজ রেখো না", "Do not pause scans"),
  BurpOption("--disable-extensions", "", "এক্সটেনশন লোড কোরো না", "No extensions"),
  BurpOption("--use-defaults", "", "ডিফল্ট সেটিং (সেভ করা সেটিং মুছে যাবে!)", "Default settings (erases saved ones!)"),
  BurpOption("--diagnostics", "", "ডায়াগনস্টিক তথ্য", "Diagnostics"),
  BurpOption("--collaborator-server", "", "Collaborator সার্ভার মোড", "Collaborator server mode"),
  BurpOption("--collaborator-config", "f", "Collaborator কনফিগ ফাইল", "Collaborator config"),
  BurpOption("--help", "", "সাহায্য", "Help"),
  BurpOption("-Djava.awt.headless=true", "j", "উইন্ডো ছাড়া (headless)", "Headless"),
  BurpOption("-Xmx", "j", "সর্বোচ্চ মেমোরি (যেমন 2g)", "Heap limit, e.g. 2g"),
  BurpOption("-XX:MaxRAMPercentage=", "j", "মোট RAM-এর সর্বোচ্চ শতাংশ (যেমন 50)", "Max RAM percentage"),
)

private fun burpShellQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"

/** A path as Kali sees it; files outside Kali, home and phone storage are copied into home. */
private fun burpGuestPath(context: Context, file: File): String {
  val path = file.canonicalPath
  listOf(
    File(context.filesDir, "distro/kali") to "",
    File(context.filesDir, "home") to "/sa4c-home",
    android.os.Environment.getExternalStorageDirectory() to "/sdcard",
  ).forEach { (root, guest) ->
    val base = root.canonicalPath + "/"
    if (path.startsWith(base)) return guest + "/" + path.removePrefix(base)
  }
  val copy = File(context.filesDir, "home/burp/" + file.name)
  copy.parentFile?.mkdirs()
  file.copyTo(copy, overwrite = true)
  return "/sa4c-home/burp/" + file.name
}

/** Reads Burp's CA certificate from its own proxy listener on this phone. */
private fun burpCertificate(port: Int): ByteArray = Socket().use { socket ->
  socket.connect(InetSocketAddress("127.0.0.1", port), 3000)
  socket.soTimeout = 5000
  socket.getOutputStream().write("GET /cert HTTP/1.0\r\nHost: 127.0.0.1:$port\r\n\r\n".toByteArray())
  val reply = socket.getInputStream().readBytes()
  val start = String(reply, Charsets.ISO_8859_1).indexOf("\r\n\r\n")
  check(start > 0 && Regex("^HTTP/1\\.[01] 200").containsMatchIn(String(reply, 0, start))) { "No certificate" }
  reply.copyOfRange(start + 4, reply.size)
}

/** Burp Suite (in Kali): launch options, proxy setup and the CA certificate. */
@Composable
fun BurpScreen(onTerminal: (String) -> Unit, onDesktop: () -> Unit) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val scope = rememberCoroutineScope()
  val rootfs = remember { File(context.filesDir, "distro/kali") }
  val prefs = remember { context.getSharedPreferences("sa4c-burp", 0) }
  var bangla by rememberSaveable { mutableStateOf(true) }
  var port by rememberSaveable { mutableStateOf("8080") }
  var everyone by rememberSaveable { mutableStateOf(false) }
  var listener by rememberSaveable { mutableStateOf(false) }
  var extra by rememberSaveable { mutableStateOf("") }
  var picking by rememberSaveable { mutableStateOf("") }
  var message by remember { mutableStateOf("") }
  var certificate by remember { mutableStateOf<ByteArray?>(null) }
  val chosen = remember {
    mutableStateMapOf<String, String>().apply {
      prefs.getString("options", "").orEmpty().split('\u0001').filter { '\u0002' in it }.forEach { put(it.substringBefore('\u0002'), it.substringAfter('\u0002')) }
    }
  }
  fun t(bn: String, en: String) = if (bangla) bn else en
  val saveCertificate = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-x509-ca-cert")) { uri ->
    val data = certificate
    if (uri != null && data != null) runCatching { context.contentResolver.openOutputStream(uri)!!.use { it.write(data) } }
      .onSuccess { message = t("সেভ হয়েছে। ফোনের Settings থেকে CA certificate হিসেবে ইনস্টল করুন।", "Saved. Install it as a CA certificate in Settings.") }
      .onFailure { message = it.message.orEmpty() }
  }

  fun javaArgs() = burpOptions.filter { it.kind == "j" && it.flag in chosen }.mapNotNull { o ->
    val value = chosen[o.flag].orEmpty().trim()
    if (o.flag.startsWith("-D")) o.flag else if (value.isEmpty()) null else o.flag + value
  }

  fun burpArgs(): List<String> {
    val out = mutableListOf<String>()
    burpOptions.filter { it.kind != "j" && it.flag in chosen }.forEach { o ->
      if (o.kind.isEmpty()) out.add(o.flag)
      else chosen[o.flag].orEmpty().lines().filter { it.isNotBlank() }.forEach { out.add(o.flag + "=" + it.trim()) }
    }
    if (listener) out.add("--config-file=/sa4c-home/burp/listener.json")
    out.addAll(amassWords(extra))
    return out
  }

  val command = "java " + (javaArgs() + listOf("-jar", "/usr/share/burpsuite/burpsuite.jar") + burpArgs()).joinToString(" ") { burpShellQuote(it) }

  fun start() {
    runCatching {
      val folder = File(context.filesDir, "home/burp").apply { mkdirs() }
      if (listener) {
        val number = port.toIntOrNull()?.takeIf { it in 1024..65535 } ?: error(t("পোর্ট 1024-65535 দিন।", "Port must be 1024-65535."))
        val mode = if (everyone) "all_interfaces" else "loopback_only"
        File(folder, "listener.json").writeText(
          """{"proxy":{"request_listeners":[{"certificate_mode":"per_host","listen_mode":"$mode","listener_port":$number,"running":true}]}}""",
        )
      }
      prefs.edit().putString("options", chosen.entries.joinToString("\u0001") { it.key + "\u0002" + it.value }).apply()
      // A script file, so that no file name can break the shell line. The window needs the desktop first.
      val window = "-Djava.awt.headless=true" !in chosen && "--help" !in chosen && "--diagnostics" !in chosen
      File(context.filesDir, "home/burp/run.sh").writeText(
        (if (window) "sa4c-desktop || exit 1\nexport DISPLAY=:1\necho 'Burp Suite is starting: open the Desktop page.'\n" else "") + "exec $command\n",
      )
      onTerminal("kali sh /sa4c-home/burp/run.sh")
    }.onFailure { message = it.message.orEmpty() }
  }

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text("🔥 Burp Suite", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    LanguageChips(bangla) { bangla = it }
    if (!File(rootfs, ".sa4c-installed").exists()) {
      Text(t("আগে MENU থেকে Kali Linux ইনস্টল করুন।", "Install Kali Linux from MENU first."), color = Color.White)
    } else if (!File(rootfs, "usr/share/burpsuite/burpsuite.jar").exists()) {
      Text(t("Kali-তে Burp Suite ইনস্টল করতে হবে (বড় ডাউনলোড)।", "Burp Suite has to be installed in Kali (large download)."), color = Color.White)
      Button(onClick = { onTerminal("sa4c-tool burpsuite") }) { Text(t("ইনস্টল করুন", "Install")) }
    } else {
      Text(t("Proxy, Repeater, Intruder, Decoder ইত্যাদি Burp-এর নিজের উইন্ডোতে, Desktop পেজে দেখা যাবে।", "Proxy, Repeater, Intruder and the rest are in Burp's own window on the Desktop page."), color = Color(0xFF94A3B8), fontSize = 12.sp)
      Button(onClick = { start() }, modifier = Modifier.fillMaxWidth()) { Text(t("▶ Burp চালু করুন", "▶ Start Burp")) }
      TextButton(onClick = onDesktop) { Text(t("🖥 Desktop পেজ খুলুন", "🖥 Open the Desktop page")) }
      if (message.isNotEmpty()) Text(message, color = Color(0xFFFDE047), fontSize = 12.sp)

      Text(t("প্রোফাইল", "Profiles"), color = Color.White)
      Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(false, { chosen.clear(); extra = ""; listener = false }, { Text(t("সব খালি", "Clear")) })
        FilterChip(false, { chosen.clear(); chosen["-Xmx"] = "1g"; chosen["--disable-extensions"] = "" }, { Text(t("হালকা (ফোন)", "Light")) })
        FilterChip(false, { chosen.clear(); chosen["-Xmx"] = "3g" }, { Text(t("বেশি মেমোরি", "More memory")) })
      }

      Text(t("প্রক্সি", "Proxy"), color = Color.White, fontWeight = FontWeight.Bold)
      OutlinedTextField(port, { port = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t("পোর্ট", "Port")) })
      Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(listener, { listener = it })
        Text(t("এই পোর্টে listener চালু করো", "Start a listener on this port"), color = Color.White, fontSize = 13.sp)
      }
      Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(everyone, { everyone = it; if (it) listener = true })
        Text(t("Wi-Fi-র অন্য যন্ত্রও যুক্ত হতে পারবে (শুধু নিজের নেটওয়ার্কে)", "Let other Wi-Fi devices connect (your own network only)"), color = Color.White, fontSize = 13.sp)
      }
      Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton(onClick = { clipboard.setText(AnnotatedString("127.0.0.1:$port")) }) { Text("📋 127.0.0.1:$port") }
        TextButton(onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) } }) { Text(t("Wi-Fi সেটিং", "Wi-Fi settings")) }
        TextButton(onClick = {
          message = t("সার্টিফিকেট আনা হচ্ছে…", "Fetching the certificate…")
          scope.launch {
            withContext(Dispatchers.IO) { runCatching { burpCertificate(port.toInt()) } }
              .onSuccess { certificate = it; message = ""; saveCertificate.launch("burp-ca.der") }
              .onFailure { message = t("পাওয়া যায়নি। আগে Burp চালু করুন।", "Not available. Start Burp first.") }
          }
        }) { Text(t("⬇ CA সার্টিফিকেট", "⬇ CA certificate")) }
        TextButton(onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) } }) { Text(t("Security সেটিং", "Security settings")) }
      }

      Text(t("সব অপশন", "All options"), color = Color.White, fontWeight = FontWeight.Bold)
      burpOptions.forEach { o ->
        fun toggle() { if (o.flag in chosen) chosen.remove(o.flag) else chosen[o.flag] = "" }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(o.flag in chosen, { toggle() })
          Column(Modifier.clickable { toggle() }) {
            Text(t(o.bn, o.en), color = Color.White, fontSize = 13.sp)
            Text(o.flag, color = Color(0xFF67E8F9), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
          }
        }
        if (o.flag in chosen && o.kind.isNotEmpty() && !o.flag.startsWith("-D")) {
          OutlinedTextField(chosen[o.flag].orEmpty(), { chosen[o.flag] = it }, Modifier.fillMaxWidth(), singleLine = o.kind != "fm",
            label = { Text(if (o.kind == "fm") t("প্রতি লাইনে একটা", "One per line") else t("মান লিখুন", "Value")) })
          if (o.kind == "f" || o.kind == "fm") TextButton(onClick = { picking = o.flag }) { Text(t("📂 ফাইল বাছুন", "📂 Choose file")) }
        }
      }
      OutlinedTextField(extra, { extra = it }, Modifier.fillMaxWidth(), label = { Text(t("অতিরিক্ত আর্গুমেন্ট", "Extra arguments")) })
      Text(command, color = Color(0xFF94A3B8), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
      TextButton(onClick = { clipboard.setText(AnnotatedString(command)) }) { Text(t("কমান্ড কপি", "Copy command")) }
    }

    if (picking.isNotEmpty()) Sa4cFilePicker(bangla, { picking = "" }) { file ->
      val flag = picking
      picking = ""
      runCatching { burpGuestPath(context, file) }.onSuccess { path ->
        val many = burpOptions.any { it.flag == flag && it.kind == "fm" }
        chosen[flag] = if (many) (chosen[flag].orEmpty().lines().filter { it.isNotBlank() } + path).distinct().joinToString("\n") else path
      }.onFailure { message = it.message.orEmpty() }
    }
    Text(t("শুধু নিজের বা অনুমতি পাওয়া সাইট পরীক্ষা করুন।", "Test only sites you own or may test."), color = Color(0xFF94A3B8), fontSize = 11.sp)
  }
}
