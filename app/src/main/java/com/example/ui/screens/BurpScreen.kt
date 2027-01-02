package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
 * the GUI — there's nothing to re-build as a touch form. This screen walks a total beginner
 * through the four taps that get that window on screen: install Kali, start the XFCE desktop
 * (setting the one-time VNC password), install Burp Suite itself, then launch it and open the
 * Desktop (VNC) screen to use it. Each step runs its own command in the terminal and, once
 * acknowledged, reveals the next one — nobody has to know in advance what command to type.
 */
@Composable
fun BurpScreen(vm: ShellViewModel, onOpenDesktop: () -> Unit, onTerminal: (String) -> Unit) {
  val installState by vm.installState.collectAsState()
  val kaliReady = Distro.KALI in vm.installedDistros
  var bangla by rememberSaveable { mutableStateOf(true) }
  fun t(bn: String, en: String) = if (bangla) bn else en

  // Step 1 (install Kali) is driven by vm's own reactive install state, so it advances itself.
  // Steps 2-4 are confirmed by the person's own tap, since the app has no way to see what is
  // happening inside the terminal's PTY.
  var step by rememberSaveable { mutableIntStateOf(if (kaliReady) 2 else 1) }
  LaunchedEffect(kaliReady) { if (kaliReady && step < 2) step = 2 }

  Column(
    modifier = Modifier.fillMaxSize().background(Color.Black).padding(12.dp).verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Text("🔥 Burp Suite", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    LanguageChips(bangla) { bangla = it }
    Text(
      t("ধাপগুলো একে একে আসবে — প্রতিটায় ট্যাপ করলেই সেই ধাপ হয়ে যাবে এবং পরেরটা এখানে দেখাবে।",
        "The steps appear one at a time — tap each one to do it, and the next step will show up here."),
      color = Color(0xFF94A3B8), fontSize = 12.sp,
    )

    StepCard(
      number = 1, current = step, done = kaliReady,
      title = t("Kali Linux ইনস্টল করুন", "Install Kali Linux"),
      body = t("Burp Suite চলে Kali-র ডেস্কটপের ভেতরে, তাই প্রথমে Kali দরকার। এতে কিছুটা সময় ও ডেটা লাগবে।",
        "Burp Suite runs inside Kali's desktop, so Kali needs to be installed first. This takes a little time and data."),
    ) {
      when (val st = installState) {
        is InstallState.Running -> {
          Text(st.step, color = Color(0xFF94A3B8), fontSize = 12.sp)
          LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        is InstallState.Failed -> Text("⚠ " + st.message, color = Color(0xFFF87171), fontSize = 12.sp)
        else -> Unit
      }
      Button(
        onClick = { vm.installLinux(Distro.KALI) },
        enabled = installState !is InstallState.Running,
        modifier = Modifier.fillMaxWidth(),
      ) { Text(t("▶ Kali ইনস্টল করুন", "▶ Install Kali")) }
    }

    StepCard(
      number = 2, current = step, done = step > 2,
      title = t("ডেস্কটপ চালু করুন ও VNC পাসওয়ার্ড সেট করুন", "Start the desktop and set a VNC password"),
      body = t("ট্যাপ করলে টার্মিনাল খুলবে। প্রথমবার এটি ৬+ অক্ষরের একটা পাসওয়ার্ড দুইবার চাইবে — যেকোনো পাসওয়ার্ড দিন (স্ক্রিনে কিছু দেখাবে না, এটাই স্বাভাবিক)। \"view-only password\" জিজ্ঞেস করলে n চাপুন। \"Desktop running\" লেখা এলে নিচে ট্যাপ করুন।",
        "Tapping opens the terminal. The first time, it asks for a 6+ character password twice — type any password (nothing shows on screen, that's normal). If it asks for a \"view-only password\", press n. When it says \"Desktop running\", tap below."),
    ) {
      Button(
        onClick = {
          onTerminal("kali sh -c \"mkdir -p ~/.config && sa4c-desktop\"")
          if (step < 2) step = 2
        },
        modifier = Modifier.fillMaxWidth(),
      ) { Text(t("▶ ডেস্কটপ চালু করুন", "▶ Start the desktop")) }
      if (step == 2) {
        Button(
          onClick = { step = 3 },
          modifier = Modifier.fillMaxWidth(),
          colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
        ) { Text(t("✅ পাসওয়ার্ড সেট করেছি, পরের ধাপে যান", "✅ I've set the password, next step")) }
      }
    }

    StepCard(
      number = 3, current = step, done = step > 3,
      title = t("Burp Suite ইনস্টল করুন", "Install Burp Suite"),
      body = t("ট্যাপ করলে টার্মিনালে Burp Suite ডাউনলোড ও ইনস্টল শুরু হবে — কোনো পাসওয়ার্ড চাইবে না। ডাউনলোড বড়, শেষ না হওয়া পর্যন্ত অপেক্ষা করুন। প্রম্পটে আবার ফিরে এলে (sa4c@localhost লেখা লাইন) নিচে ট্যাপ করুন।",
        "Tapping starts downloading and installing Burp Suite in the terminal — it won't ask for a password. The download is large, so wait for it to finish. Once you're back at the prompt (a line starting with sa4c@localhost), tap below."),
    ) {
      Button(
        onClick = {
          onTerminal("kali --root sh -c \"export DEBIAN_FRONTEND=noninteractive; apt-get update && apt-get install -y burpsuite\"")
          if (step < 3) step = 3
        },
        modifier = Modifier.fillMaxWidth(),
      ) { Text(t("⬇ Burp Suite ইনস্টল করুন", "⬇ Install Burp Suite")) }
      if (step == 3) {
        Button(
          onClick = { step = 4 },
          modifier = Modifier.fillMaxWidth(),
          colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
        ) { Text(t("✅ ইনস্টল শেষ হয়েছে, পরের ধাপে যান", "✅ Install finished, next step")) }
      }
    }

    StepCard(
      number = 4, current = step, done = false,
      title = t("Burp Suite চালু করে Desktop-এ দেখুন", "Launch Burp Suite and view it on Desktop"),
      body = t("ট্যাপ করলে Burp Suite চালু হবে এবং আপনি সরাসরি Desktop স্ক্রিনে চলে যাবেন। সেখানে ধাপ ২-এ দেওয়া পাসওয়ার্ডটা লিখে Connect চাপুন।",
        "Tapping launches Burp Suite and takes you straight to the Desktop screen. There, type the password you set in step 2 and tap Connect."),
    ) {
      Button(
        onClick = {
          vm.runInNewTab("kali sh -c \"DISPLAY=:1 burpsuite &\"")
          onOpenDesktop()
        },
        modifier = Modifier.fillMaxWidth(),
      ) { Text(t("🔥 Burp Suite চালু করুন ও Desktop-এ যান", "🔥 Launch Burp Suite and go to Desktop")) }
    }

    TextButton(onClick = { step = 1 }) { Text(t("↺ শুরু থেকে আবার দেখান", "↺ Show steps from the start")) }

    Text(
      t("শুধু নিজের বা লিখিত অনুমতি পাওয়া ওয়েব অ্যাপে ব্যবহার করুন।", "Use only on web apps you own or have written permission to test."),
      color = Color(0xFFFDE047), fontSize = 11.sp,
    )
  }
}

/** One numbered step in the wizard: collapses to a checkmark once done, stays dim and inert
 * while still ahead of the current step, and shows its guidance and action only on its turn. */
@Composable
private fun StepCard(
  number: Int,
  current: Int,
  done: Boolean,
  title: String,
  body: String,
  content: @Composable () -> Unit,
) {
  val isCurrent = number == current
  val isPast = done || number < current
  val borderColor = when {
    isCurrent -> Color(0xFF16A34A)
    isPast -> Color(0xFF334155)
    else -> Color(0xFF1E293B)
  }
  val titleColor = if (number > current && !isPast) Color(0xFF64748B) else Color.White
  Column(
    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
      .background(Color(0xFF0F172A))
      .border(BorderStroke(if (isCurrent) 2.dp else 1.dp, borderColor), RoundedCornerShape(12.dp))
      .padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(
        if (isPast) "✅" else "$number.",
        color = if (isPast) Color(0xFF16A34A) else titleColor,
        fontWeight = FontWeight.Bold, fontSize = 15.sp,
      )
      Text(title, color = titleColor, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
    if (isCurrent) {
      Text(body, color = Color(0xFF94A3B8), fontSize = 12.sp)
      content()
    }
  }
}
