package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.shell.Distro

private data class Quick(
  val id: String,
  val title: String,
  val detail: String,
  /** Package name(s) per package-manager family, for the "install inside a distro" option.
   *  Null means this action is native-only (storage perms, backup, cache cleanup, etc.) and
   *  the distro option is hidden for it. */
  val aptPkgs: List<String>? = null,
  val apkPkgs: List<String>? = null,
  val dnfPkgs: List<String>? = null,
)

private val groups =
  listOf(
    "🐍 Python" to listOf(
      Quick(
        "py-venv", "Virtual Environment তৈরি",
        "Python ও pip ডাউনলোড হবে (না থাকলে), ~/venv তৈরি হবে, আর vma / vmd কমান্ড যোগ হবে।",
        aptPkgs = listOf("python3", "python3-venv", "python3-pip"),
        apkPkgs = listOf("python3", "py3-pip"),
        dnfPkgs = listOf("python3", "python3-pip"),
      ),
      Quick(
        "py-pip", "venv-এ প্যাকেজ ইনস্টল",
        "প্যাকেজের নাম জানতে চাইবে, তারপর ~/venv-এ ইনস্টল করবে।",
        aptPkgs = listOf("python3", "python3-venv", "python3-pip"),
        apkPkgs = listOf("python3", "py3-pip"),
        dnfPkgs = listOf("python3", "python3-pip"),
      ),
    ),
    "🟩 Node.js" to listOf(
      Quick(
        "node", "Node.js ও npm সেটআপ", "Node.js ও npm ডাউনলোড হবে।",
        aptPkgs = listOf("nodejs", "npm"), apkPkgs = listOf("nodejs", "npm"), dnfPkgs = listOf("nodejs", "npm"),
      ),
    ),
    "🛠 Developer" to listOf(
      Quick(
        "git", "Git সেটআপ", "Git ডাউনলোড হবে।",
        aptPkgs = listOf("git"), apkPkgs = listOf("git"), dnfPkgs = listOf("git"),
      ),
      Quick(
        "c", "C / C++ কম্পাইলার", "কম্পাইলার ও make ডাউনলোড হবে (বড় ডাউনলোড)।",
        aptPkgs = listOf("build-essential"), apkPkgs = listOf("build-base"), dnfPkgs = listOf("gcc", "gcc-c++", "make"),
      ),
    ),
    "🌐 Network" to listOf(
      Quick(
        "ssh", "SSH সেটআপ", "OpenSSH ডাউনলোড হবে।",
        aptPkgs = listOf("openssh-client"), apkPkgs = listOf("openssh-client"), dnfPkgs = listOf("openssh-clients"),
      ),
    ),
    "💾 ব্যাকআপ" to listOf(
      Quick("backup", "Home ফোল্ডার ব্যাকআপ", "আপনার ফাইলগুলো ফোনের Downloads-এ সংরক্ষণ হবে। স্টোরেজ পারমিশন লাগবে।"),
    ),
    "🧹 ফোন ও রক্ষণাবেক্ষণ" to listOf(
      Quick("storage", "স্টোরেজ পারমিশন", "ফোনের ফাইল ব্যবহারের জন্য Android পারমিশন চাইবে।"),
      Quick("update", "সব প্যাকেজ আপডেট", "ইনস্টল করা প্যাকেজগুলো নতুন সংস্করণে যাবে।"),
      Quick("clean", "ডাউনলোড ক্যাশ পরিষ্কার", "প্যাকেজের ডাউনলোড করা ফাইল মুছে জায়গা খালি হবে।"),
    ),
  )

/** apt-get for the Debian family (Ubuntu, Debian, Kali, Parrot), apk for Alpine, dnf for Fedora. */
private fun installCommand(distro: Distro, pkgs: List<String>): String? =
  when (distro) {
    Distro.ALPINE -> "apk add --no-cache ${pkgs.joinToString(" ")}"
    Distro.FEDORA -> "dnf install -y ${pkgs.joinToString(" ")}"
    Distro.ARCH -> "pacman -Syu --needed --noconfirm ${pkgs.joinToString(" ")}"
    Distro.UBUNTU, Distro.DEBIAN, Distro.KALI, Distro.PARROT ->
      "apt-get update && apt-get install -y ${pkgs.joinToString(" ")}"
  }

private fun Quick.packagesFor(distro: Distro): List<String>? =
  when (distro) {
    Distro.ALPINE -> apkPkgs
    Distro.FEDORA -> dnfPkgs
    // Arch names that differ from the apt ones.
    Distro.ARCH ->
      aptPkgs?.map {
        when (it) {
          "python3" -> "python"
          "python3-venv", "python3-pip" -> "python-pip"
          "build-essential" -> "base-devel"
          "openssh-client" -> "openssh"
          else -> it
        }
      }?.distinct()
    else -> aptPkgs
  }

/** A representative command to show under "কমান্ড কপি করুন" — the apt/Debian-family form,
 *  since Ubuntu/Debian/Kali/Parrot cover most installs. */
private fun Quick.copyText(): String? =
  aptPkgs?.let { "apt-get install -y ${it.joinToString(" ")}" }

/**
 * One-tap setups. Nothing runs until the user chooses how: run it natively on the device,
 * install it inside one of their installed Linux environments, or just copy the command.
 */
@Composable
fun QuickActions(
  installedDistros: List<Distro>,
  onRunNative: (String) -> Unit,
  onRunInDistro: (Distro, String) -> Unit,
) {
  var open by rememberSaveable { mutableStateOf("") }
  var ask by remember { mutableStateOf<Quick?>(null) }
  var pickDistro by remember { mutableStateOf<Quick?>(null) }
  val yellow = Color(0xFFFDE047)
  val clipboard = LocalClipboardManager.current

  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(
      "⚡ Quick Actions",
      color = Color.White,
      fontWeight = FontWeight.Bold,
      modifier = Modifier.fillMaxWidth().border(1.dp, yellow, RoundedCornerShape(10.dp)).padding(10.dp),
    )
    groups.forEach { (name, actions) ->
      Text(
        (if (open == name) "▾  " else "▸  ") + name,
        color = Color.White,
        modifier = Modifier.fillMaxWidth().background(Color(0xFF0B1020), RoundedCornerShape(10.dp))
          .clickable { open = if (open == name) "" else name }.padding(12.dp),
      )
      if (open == name) {
        actions.forEach { action ->
          Text(
            action.title,
            color = yellow,
            fontSize = 14.sp,
            modifier = Modifier.fillMaxWidth().clickable { ask = action }.padding(start = 32.dp, top = 8.dp, bottom = 8.dp),
          )
        }
      }
    }
  }

  // Step 1: how do you want to run this?
  ask?.let { action ->
    val canUseDistro = action.aptPkgs != null || action.apkPkgs != null || action.dnfPkgs != null
    AlertDialog(
      onDismissRequest = { ask = null },
      title = { Text(action.title) },
      confirmButton = {
        TextButton(onClick = { ask = null; onRunNative(action.id) }) { Text("নেটিভ") }
      },
      dismissButton = { TextButton(onClick = { ask = null }) { Text("বাতিল") } },
      // The extra choices (distro-install, copy) are laid out as plain text rows
      // inside the message body, since AlertDialog only has one confirm + one dismiss slot.
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(action.detail)
          if (canUseDistro) {
            Text(
              "📦  একটি ইনস্টল করা Linux-এ ইনস্টল করুন",
              color = yellow,
              modifier = Modifier.fillMaxWidth().clickable { pickDistro = action; ask = null }.padding(vertical = 6.dp),
            )
          }
          action.copyText()?.let { cmd ->
            Text(
              "📋  কমান্ড কপি করুন",
              color = yellow,
              modifier = Modifier.fillMaxWidth().clickable {
                clipboard.setText(AnnotatedString(cmd)); ask = null
              }.padding(vertical = 6.dp),
            )
          }
        }
      },
    )
  }

  // Step 2 (optional): which installed distro?
  pickDistro?.let { action ->
    AlertDialog(
      onDismissRequest = { pickDistro = null },
      title = { Text("কোন Linux-এ চালাবেন?") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          if (installedDistros.isEmpty()) {
            Text("কোনো Linux পরিবেশ ইনস্টল করা নেই। আগে মেনু থেকে একটি Linux ইনস্টল করুন।")
          } else {
            installedDistros.forEach { distro ->
              val pkgs = action.packagesFor(distro)
              val cmd = pkgs?.let { installCommand(distro, it) }
              Text(
                distro.title,
                color = yellow,
                modifier = Modifier.fillMaxWidth()
                  .clickable(enabled = cmd != null) {
                    if (cmd != null) { onRunInDistro(distro, cmd); pickDistro = null }
                  }
                  .padding(vertical = 6.dp),
              )
            }
          }
        }
      },
      confirmButton = { TextButton(onClick = { pickDistro = null }) { Text("বাতিল") } },
    )
  }
}
