package com.example.shell

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import com.example.MainActivity
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow

object PendingOpen {
  val file = MutableStateFlow<String?>(null)
}

/** "Open with" / "Share" target: copies the file into ~/opened, then shows the terminal. */
class OpenFileActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    @Suppress("DEPRECATION")
    val uri: Uri? = intent.data ?: intent.getParcelableExtra(Intent.EXTRA_STREAM)
    // Only content URIs: a file:// URI could point at this app's private data.
    if (uri == null || uri.scheme != "content" || uri.authority == "$packageName.documents") return finish()
    Thread {
      val result = runCatching { copy(uri) }
      runOnUiThread {
        result.onSuccess {
          PendingOpen.file.value = it
          startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }.onFailure { Toast.makeText(this, "Could not open the file: ${it.message}", Toast.LENGTH_LONG).show() }
        finish()
      }
    }.start()
  }

  private fun copy(uri: Uri): String {
    val shown = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
      if (it.moveToFirst()) it.getString(0) else null
    }
    val name = (shown ?: "file.txt").substringAfterLast('/').trimStart('.').ifBlank { "file.txt" }
    val dir = File(filesDir, "home/opened").apply { mkdirs() }
    var target = File(dir, name)
    var n = 1
    while (target.exists()) target = File(dir, "${n++}-$name")
    contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
    return target.name
  }
}
