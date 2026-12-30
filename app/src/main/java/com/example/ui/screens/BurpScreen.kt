package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.shell.Distro
import com.example.shell.InstallState
import com.example.shell.ShellViewModel
import com.example.ui.LanguageChips

/**
 * Burp Suite is itself a full window program (unlike the other tools here), so its own window IS
 * the GUI — there's nothing to re-build as a touch form. This screen's job is just to get that
 * window on screen with the fewest taps: install Kali if needed, start the XFCE desktop with Burp
 * already launching inside it, then hand off to the Desktop (VNC) screen to view and use it.
 */
@Composable
fun BurpScreen(vm: ShellViewModel, onOpenDesktop: () -> Unit, onTerminal: (String) -> Unit) {
  val installState by vm.installState.collectAsState()
  val kaliReady = Distro.KALI in vm.installedDistros
  val burpFound = com.example.ui.rememberKaliHas("burpsuite", kaliReady)
  var bangla by rememberSaveable { mutableStateOf(true) }
  fun t(bn: String, en: String) = if (bangla) bn else en

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Text("🔥 Burp Suite", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    LanguageChips(bangla) { bangla = it }
    Text(
      t("Burp Suite একটা পূর্ণাঙ্গ উইন্ডো প্রোগ্রাম — এর নিজের ইন্টারফেসই আসল GUI। এটা চালাতে হলে Kali-র XFCE ডেস্কটপ দরকার (VNC দিয়ে)।",
        "Burp Suite is a full window program — its own interface is the real GUI. Running it needs Kali's XFCE desktop (over VNC)."),
      color = Color(0xFF94A3B8), fontSize = 12.sp,
    )

    if (!kaliReady) {
      Text(t("আগে Kali ইনস্টল করুন।", "Install Kali first."), color = Color.White)
      when (val st = installState) {
        is InstallState.Running -> { Text(st.step, color = Color(0xFF94A3B8), fontSize = 12.sp); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        is InstallState.Failed -> Text("⚠ " + st.message, color = Color(0xFFF87171), fontSize = 12.sp)
        else -> Unit
      }
      Button(onClick = { vm.installLinux(Distro.KALI) }, enabled = installState !is InstallState.Running) {
        Text(t("Kali ইনস্টল করুন (ন্যূনতম)", "Install Kali (minimal)"))
      }
    } else {
      // sa4c-desktop starts (or reuses) the VNC XFCE session; burpsuite launches into it once X is up.
      // The first run asks to set a VNC password, so this goes through onTerminal (same as every
      // other screen's "open in terminal" button) rather than a silent background tab — the
      // terminal screen is where that first-run prompt is actually visible and answerable.
      Button(
        onClick = { onTerminal("kali sh -c \"sa4c-desktop && sleep 3 && DISPLAY=:1 burpsuite &\"") },
        modifier = Modifier.fillMaxWidth(),
      ) { Text(t("▶ Desktop চালু করে Burp Suite খুলুন", "▶ Start desktop and open Burp Suite")) }
      Text(
        t("প্রথমবার VNC পাসওয়ার্ড চাইবে — টার্মিনালে গিয়ে সেট করুন। এরপর Desktop ট্যাবে গিয়ে সেই পাসওয়ার্ড দিয়ে Connect করুন।",
          "It'll ask for a VNC password the first time — set it in the terminal that opens. Then go to the Desktop tab and Connect with that password."),
        color = Color(0xFF94A3B8), fontSize = 11.sp,
      )
      TextButton(onClick = { onOpenDesktop() }) { Text(t("Desktop স্ক্রিনে যান", "Go to the Desktop screen")) }
    }
    Text(
      t("শুধু নিজের বা লিখিত অনুমতি পাওয়া ওয়েব অ্যাপে ব্যবহার করুন।", "Use only on web apps you own or have written permission to test."),
      color = Color(0xFFFDE047), fontSize = 11.sp,
    )
    if (burpFound == true) com.example.ui.ToolUninstallControl("Burp Suite", "SA4C_DISTRO=kali sa4c-pkg remove burpsuite", bangla, onTerminal)
  }
}
