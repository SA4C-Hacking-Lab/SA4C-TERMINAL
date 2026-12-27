package com.example.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/** Description and steps in both languages. Commands are identical in both. */
private class Info(val bn: String, val en: String, val commands: String)

private val infos =
  mapOf(
    "nmap" to Info("নেটওয়ার্কে কোন ডিভাইস ও পোর্ট খোলা আছে তা খোঁজে।\nনিজের রাউটার বা ডিভাইসের IP দিয়ে শুরু করুন।",
      "Finds devices and open ports on a network.\nStart with the IP of your own router or device.", "nmap -sV 192.168.1.1"),
    "nikto" to Info("ওয়েব সার্ভারের পরিচিত দুর্বলতা ও ভুল সেটিং পরীক্ষা করে।\nনিজের সাইটের ঠিকানা দিন।",
      "Checks a web server for known weaknesses and bad settings.\nGive it the address of your own site.", "nikto -h https://your-site.example"),
    "sqlmap" to Info("ওয়েব পেজের প্যারামিটারে SQL injection আছে কি না পরীক্ষা করে।\nপ্যারামিটারসহ নিজের সাইটের লিংক দিন।",
      "Tests page parameters for SQL injection.\nGive a link from your own site that has a parameter.", "sqlmap -u 'https://your-site.example/page?id=1' --batch"),
    "ffuf" to Info("ওয়েবসাইটের লুকানো ফোল্ডার ও ফাইল খোঁজে।\nএকটি শব্দতালিকা লাগবে; লিংকের FUZZ অংশে শব্দগুলো বসে।",
      "Finds hidden folders and files on a website.\nNeeds a word list; each word replaces FUZZ.", "ffuf -u https://your-site.example/FUZZ -w words.txt"),
    "amass" to Info("একটি ডোমেইনের সাবডোমেইন খোঁজে।\nনিজের ডোমেইনের নাম দিন।",
      "Finds the subdomains of a domain.\nGive it your own domain.", "amass enum -passive -d your-domain.example"),
    "wireshark" to Info("নেটওয়ার্ক প্যাকেট বিশ্লেষণ করে (Kali)।\nরুট ছাড়া শুধু সংরক্ষিত capture ফাইল পড়া যায়।",
      "Analyses network packets (Kali).\nWithout root it can only read saved capture files.", "tshark -r capture.pcap"),
    "burpsuite" to Info("ওয়েব অ্যাপের অনুরোধ-উত্তর পরীক্ষা করে (Kali)।\nএটি উইন্ডো প্রোগ্রাম, চালাতে Desktop পেজ লাগবে।",
      "Inspects web app requests and responses (Kali).\nIt is a window program and needs the Desktop page.", "burpsuite"),
    "metasploit" to Info("অনুমোদিত পেনিট্রেশন টেস্টের ফ্রেমওয়ার্ক (Kali)।\nকনসোল খুলে search দিয়ে মডিউল খুঁজুন।",
      "A framework for authorised penetration tests (Kali).\nOpen the console and use search to find modules.", "msfconsole"),
    "aircrack" to Info("Wi-Fi নিরাপত্তা যাচাই করে (Kali)।\nরুট ছাড়া monitor mode চলে না; শুধু নিজের নেটওয়ার্কের capture ফাইল বিশ্লেষণ করা যায়।",
      "Audits Wi-Fi security (Kali).\nNo monitor mode without root; only capture files of your own network.", "aircrack-ng capture.cap"),
    "ettercap" to Info("লোকাল নেটওয়ার্কের ট্রাফিক বিশ্লেষণ করে (Kali)।\nরুট ছাড়া শুধু capture ফাইল পড়া যায়।",
      "Analyses local network traffic (Kali).\nWithout root it can only read capture files.", "ettercap -T -r capture.pcap"),
  )

@Composable
fun LanguageChips(bangla: Boolean, onPick: (Boolean) -> Unit) {
  Row {
    FilterChip(bangla, { onPick(true) }, { Text("বাংলা") }, Modifier.padding(end = 8.dp))
    FilterChip(!bangla, { onPick(false) }, { Text("English") })
  }
}

@Composable
fun ToolInfoDialog(id: String, title: String, onClose: () -> Unit, onOpen: () -> Unit) {
  val info = infos[id] ?: return
  var bangla by remember { mutableStateOf(true) }
  AlertDialog(
    onDismissRequest = onClose,
    title = { Text(title) },
    text = {
      Column(Modifier.verticalScroll(rememberScrollState())) {
        LanguageChips(bangla) { bangla = it }
        Text(if (bangla) info.bn else info.en)
        Text(if (bangla) "\nউদাহরণ কমান্ড:" else "\nExample command:")
        SelectionContainer { Text(info.commands, fontFamily = FontFamily.Monospace) }
        Text(if (bangla) "\nশুধু নিজের বা অনুমতি পাওয়া সিস্টেমে ব্যবহার করুন।" else "\nUse only on systems you own or may test.")
      }
    },
    confirmButton = { TextButton(onClick = onOpen) { Text(if (bangla) "টার্মিনাল খুলুন" else "Open terminal") } },
    dismissButton = { TextButton(onClick = onClose) { Text(if (bangla) "বন্ধ" else "Close") } },
  )
}
