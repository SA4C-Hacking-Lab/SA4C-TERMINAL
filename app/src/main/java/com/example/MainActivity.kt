package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.ui.Sa4cApp
import com.example.ui.TelegramGate

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val prefs = getSharedPreferences("sa4c_ui", MODE_PRIVATE)
    setContent {
      var joined by remember { mutableStateOf(prefs.getBoolean("telegram_joined", false)) }
      if (joined) {
        Sa4cApp()
        com.example.update.UpdatePrompt()
      } else {
        TelegramGate {
          prefs.edit().putBoolean("telegram_joined", true).apply()
          joined = true
        }
      }
    }
  }
}
