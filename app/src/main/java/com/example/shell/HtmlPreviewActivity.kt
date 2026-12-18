package com.example.shell

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast

/** Sandboxed, read-only HTML preview for files stored in SA4C private workspaces. */
class HtmlPreviewActivity : Activity() {
  private var preview: WebView? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val file = HtmlPreviewPolicy.resolve(filesDir, intent.getStringExtra(EXTRA_FILE_PATH))
    if (file == null) {
      Toast.makeText(this, "HTML file is outside the SA4C workspace or is not supported.", Toast.LENGTH_LONG).show()
      finish()
      return
    }
    val html = try {
      file.readText(Charsets.UTF_8)
    } catch (_: Exception) {
      Toast.makeText(this, "Could not read the HTML file.", Toast.LENGTH_LONG).show()
      finish()
      return
    }

    title = "SA4C HTML Preview • ${file.name}"
    val webView = WebView(this)
    preview = webView
    webView.settings.apply {
      javaScriptEnabled = false
      allowFileAccess = false
      allowContentAccess = false
      domStorageEnabled = false
      blockNetworkLoads = true
      mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) safeBrowsingEnabled = true
    }
    webView.webViewClient = WebViewClient()
    webView.loadDataWithBaseURL("https://sa4c.local/", html, "text/html", "UTF-8", null)
    setContentView(webView)
  }

  override fun onDestroy() {
    preview?.apply {
      stopLoading()
      loadUrl("about:blank")
      destroy()
    }
    preview = null
    super.onDestroy()
  }

  companion object {
    const val EXTRA_FILE_PATH = "com.sa4c.liton.HTML_FILE_PATH"
  }
}
