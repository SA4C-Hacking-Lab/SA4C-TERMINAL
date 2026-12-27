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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class Quick(val id: String, val title: String, val detail: String)

private val groups =
  listOf(
    "🐍 Python" to listOf(
      Quick("py-venv", "Virtual Environment তৈরি", "Python ও pip ডাউনলোড হবে (না থাকলে), ~/venv তৈরি হবে, আর vma / vmd কমান্ড যোগ হবে।"),
      Quick("py-pip", "venv-এ প্যাকেজ ইনস্টল", "প্যাকেজের নাম জানতে চাইবে, তারপর ~/venv-এ ইনস্টল করবে।"),
    ),
    "🟩 Node.js" to listOf(Quick("node", "Node.js ও npm সেটআপ", "Node.js ও npm ডাউনলোড হবে।")),
    "🛠 Developer" to listOf(
      Quick("git", "Git সেটআপ", "Git ডাউনলোড হবে।"),
      Quick("c", "C / C++ কম্পাইলার", "clang ও make ডাউনলোড হবে (বড় ডাউনলোড)।"),
    ),
    "🌐 Network" to listOf(Quick("ssh", "SSH সেটআপ", "OpenSSH ডাউনলোড হবে।")),
    "💾 ব্যাকআপ" to listOf(Quick("backup", "Home ফোল্ডার ব্যাকআপ", "আপনার ফাইলগুলো ফোনের Downloads-এ সংরক্ষণ হবে। স্টোরেজ পারমিশন লাগবে।")),
    "🧹 ফোন ও রক্ষণাবেক্ষণ" to listOf(
      Quick("storage", "স্টোরেজ পারমিশন", "ফোনের ফাইল ব্যবহারের জন্য Android পারমিশন চাইবে।"),
      Quick("update", "সব প্যাকেজ আপডেট", "ইনস্টল করা প্যাকেজগুলো নতুন সংস্করণে যাবে।"),
      Quick("clean", "ডাউনলোড ক্যাশ পরিষ্কার", "প্যাকেজের ডাউনলোড করা ফাইল মুছে জায়গা খালি হবে।"),
    ),
  )

/** One-tap setups. Nothing runs until the user agrees in the dialog. */
@Composable
fun QuickActions(onRun: (String) -> Unit) {
  var open by rememberSaveable { mutableStateOf("") }
  var ask by remember { mutableStateOf<Quick?>(null) }
  val yellow = Color(0xFFFDE047)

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

  ask?.let { action ->
    AlertDialog(
      onDismissRequest = { ask = null },
      title = { Text(action.title) },
      text = { Text(action.detail + "\n\nআপনি কি অনুমতি দিচ্ছেন?") },
      confirmButton = { TextButton(onClick = { ask = null; onRun(action.id) }) { Text("অনুমতি দিন") } },
      dismissButton = { TextButton(onClick = { ask = null }) { Text("বাতিল") } },
    )
  }
}
