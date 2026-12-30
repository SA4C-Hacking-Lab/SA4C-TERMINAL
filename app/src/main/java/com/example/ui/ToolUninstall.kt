package com.example.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * One reusable "Uninstall <tool>" row for the GUI tool screens (Nmap, Sqlmap, Metasploit, …).
 * [uninstallCommand] is the exact shell line the tool was installed with, reversed — `pkg
 * uninstall <name>` for the native SA4C tools, or `kali --root sh -c "apt-get remove -y --purge
 * <pkg>"` for the ones that run inside Kali (apt needs root, same as installing them).
 * Runs through [onTerminal] like every other action on these screens, so the person sees the
 * real output and nothing is silently removed without their confirmation.
 */
@Composable
fun ToolUninstallControl(
  toolLabel: String,
  uninstallCommand: String,
  bangla: Boolean,
  onTerminal: (String) -> Unit,
) {
  var confirm by remember { mutableStateOf(false) }
  OutlinedButton(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
    Text(
      if (bangla) "🗑 আনইনস্টল করুন ($toolLabel)" else "🗑 Uninstall $toolLabel",
      color = Color(0xFFF87171),
    )
  }
  if (confirm) {
    AlertDialog(
      onDismissRequest = { confirm = false },
      title = { Text(if (bangla) "$toolLabel আনইনস্টল করবেন?" else "Uninstall $toolLabel?") },
      text = {
        Text(
          if (bangla) "এটা টার্মিনালে চলবে এবং $toolLabel মুছে ফেলবে। পরে আবার দরকার হলে এখান থেকেই আবার ইনস্টল করা যাবে।"
          else "This runs in the terminal and removes $toolLabel. You can always install it again later from here.",
        )
      },
      confirmButton = {
        TextButton(onClick = { confirm = false; onTerminal(uninstallCommand) }) {
          Text(if (bangla) "আনইনস্টল করুন" else "Uninstall", color = Color(0xFFF87171))
        }
      },
      dismissButton = { TextButton(onClick = { confirm = false }) { Text(if (bangla) "বাতিল" else "Cancel") } },
    )
  }
}
