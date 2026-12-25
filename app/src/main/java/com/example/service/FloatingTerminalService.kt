package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import com.example.shell.NativeBootstrap
import com.example.shell.ShellEnv
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient

/** A movable terminal window drawn over other apps (like Termux:Float). It has its own session. */
class FloatingTerminalService : Service() {
  private var window: LinearLayout? = null
  private var session: TerminalSession? = null
  private var terminal: TerminalView? = null

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    startForeground(NOTIFICATION_ID, notification())
    try {
      show()
    } catch (e: Exception) {
      android.util.Log.e(TAG, "Cannot open floating window", e)
      stopSelf()
    }
  }

  override fun onDestroy() {
    session?.finishIfRunning()
    window?.let { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) }
    window = null
    super.onDestroy()
  }

  @Suppress("DEPRECATION")
  private fun notification(): Notification {
    val builder =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
          .createNotificationChannel(NotificationChannel(TAG, "Floating terminal", NotificationManager.IMPORTANCE_LOW))
        Notification.Builder(this, TAG)
      } else {
        Notification.Builder(this)
      }
    return builder.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Floating terminal is open").build()
  }

  @Suppress("DEPRECATION")
  private fun show() {
    val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    val metrics = resources.displayMetrics
    val type =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
      else WindowManager.LayoutParams.TYPE_PHONE
    // NOT_TOUCH_MODAL: touches outside the window still reach the app underneath.
    val params =
      WindowManager.LayoutParams(
        (metrics.widthPixels * 0.9f).toInt(),
        (metrics.heightPixels * 0.4f).toInt(),
        type,
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT,
      )
    params.gravity = Gravity.TOP or Gravity.START
    params.x = (metrics.widthPixels * 0.05f).toInt()
    params.y = (metrics.heightPixels * 0.1f).toInt()

    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
    val bar = LinearLayout(this).apply { setBackgroundColor(Color.rgb(27, 37, 48)) }
    val pad = (10 * metrics.density).toInt()
    val title = TextView(this).apply { text = "≡ SA4C (drag)"; setTextColor(Color.WHITE); setPadding(pad, pad, pad, pad) }
    val close = TextView(this).apply { text = "✕"; setTextColor(Color.WHITE); setPadding(pad * 2, pad, pad * 2, pad) }
    close.setOnClickListener { stopSelf() }
    var startX = 0
    var startY = 0
    var downX = 0f
    var downY = 0f
    title.setOnTouchListener { _, e ->
      when (e.action) {
        MotionEvent.ACTION_DOWN -> {
          startX = params.x
          startY = params.y
          downX = e.rawX
          downY = e.rawY
        }
        MotionEvent.ACTION_MOVE -> {
          params.x = startX + (e.rawX - downX).toInt()
          params.y = startY + (e.rawY - downY).toInt()
          wm.updateViewLayout(root, params)
        }
      }
      true
    }
    bar.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    val minimize = TextView(this).apply { text = "—"; setTextColor(Color.WHITE); setPadding(pad * 2, pad, pad * 2, pad) }
    bar.addView(minimize)
    bar.addView(close)

    val view = TerminalView(this, null)
    view.setTerminalViewClient(viewClient)
    view.setTextSize((12 * metrics.scaledDensity).toInt())
    view.isFocusable = true
    view.isFocusableInTouchMode = true
    terminal = view

    val files = ShellEnv.filesDir(this)
    val native = NativeBootstrap.isInstalled(files)
    val shell = if (native) NativeBootstrap.prefix(files).path + "/bin/bash" else "/system/bin/sh"
    val args = if (native) arrayOf("bash", "-l") else arrayOf("sh")
    val s = TerminalSession(shell, files.path + "/home", args, ShellEnv.build(this, native), 2000, sessionClient)
    session = s
    view.attachSession(s)

    root.addView(bar)
    root.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

    // Drag this corner to make the window bigger or smaller.
    val grip = TextView(this).apply {
      text = "◢ resize"
      setTextColor(Color.WHITE)
      setBackgroundColor(Color.rgb(27, 37, 48))
      gravity = Gravity.END
      setPadding(pad, pad / 2, pad, pad / 2)
    }
    var startWidth = 0
    var startHeight = 0
    grip.setOnTouchListener { _, e ->
      when (e.action) {
        MotionEvent.ACTION_DOWN -> {
          startWidth = params.width
          startHeight = params.height
          downX = e.rawX
          downY = e.rawY
        }
        MotionEvent.ACTION_MOVE -> {
          val min = (160 * metrics.density).toInt()
          params.width = (startWidth + (e.rawX - downX).toInt()).coerceIn(min, maxOf(min, metrics.widthPixels))
          params.height = (startHeight + (e.rawY - downY).toInt()).coerceIn(min, maxOf(min, metrics.heightPixels))
          wm.updateViewLayout(root, params)
        }
      }
      true
    }
    root.addView(grip)

    var fullHeight = params.height
    minimize.setOnClickListener {
      val hide = view.visibility == android.view.View.VISIBLE
      if (hide) fullHeight = params.height
      view.visibility = if (hide) android.view.View.GONE else android.view.View.VISIBLE
      grip.visibility = view.visibility
      params.height = if (hide) WindowManager.LayoutParams.WRAP_CONTENT else fullHeight
      wm.updateViewLayout(root, params)
    }
    wm.addView(root, params)
    window = root
    view.requestFocus()
  }

  private val sessionClient =
    object : TerminalSessionClient {
      override fun onTextChanged(changedSession: TerminalSession) {
        terminal?.onScreenUpdated()
      }

      override fun onTitleChanged(changedSession: TerminalSession) {}

      override fun onSessionFinished(finishedSession: TerminalSession) {
        stopSelf()
      }

      override fun onCopyTextToClipboard(session: TerminalSession, text: String?) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("SA4C", text))
      }

      override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this@FloatingTerminalService)?.toString() ?: return
        session?.emulator?.paste(text)
      }

      override fun onBell(session: TerminalSession) {}
      override fun onColorsChanged(session: TerminalSession) {}
      override fun onTerminalCursorStateChange(state: Boolean) {}
      override fun setTerminalShellPid(session: TerminalSession, pid: Int) {}
      override fun getTerminalCursorStyle(): Int? = null
      override fun logError(tag: String?, message: String?) {}
      override fun logWarn(tag: String?, message: String?) {}
      override fun logInfo(tag: String?, message: String?) {}
      override fun logDebug(tag: String?, message: String?) {}
      override fun logVerbose(tag: String?, message: String?) {}
      override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {}
      override fun logStackTrace(tag: String?, e: Exception?) {}
      override fun hasLogLevelDebug() = false
      override fun hasLogLevelVerbose() = false
    }

  private val viewClient =
    object : TerminalViewClient {
      override fun onScale(scale: Float) = 1.0f

      override fun onSingleTapUp(e: MotionEvent?) {
        val view = terminal ?: return
        view.requestFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(view, 0)
      }

      override fun shouldBackButtonBeMappedToEscape() = false
      override fun shouldEnforceCharBasedInput() = true
      override fun shouldUseCtrlSpaceWorkaround() = false
      override fun isTerminalViewSelected() = true
      override fun copyModeChanged(copyMode: Boolean) {}
      override fun onKeyDown(keyCode: Int, e: KeyEvent?, session: TerminalSession?) = false
      override fun onKeyUp(keyCode: Int, e: KeyEvent?) = false
      override fun onLongPress(event: MotionEvent?) = false
      override fun readControlKey() = false
      override fun readAltKey() = false
      override fun readShiftKey() = false
      override fun readFnKey() = false
      override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?) = false
      override fun onEmulatorSet() {}
      override fun logError(tag: String?, message: String?) {}
      override fun logWarn(tag: String?, message: String?) {}
      override fun logInfo(tag: String?, message: String?) {}
      override fun logDebug(tag: String?, message: String?) {}
      override fun logVerbose(tag: String?, message: String?) {}
      override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {}
      override fun logStackTrace(tag: String?, e: Exception?) {}
    }

  private companion object {
    const val TAG = "sa4c_float"
    const val NOTIFICATION_ID = 4101
  }
}
