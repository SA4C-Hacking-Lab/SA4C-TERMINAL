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
import android.widget.Toast
import android.widget.TextView
import com.example.shell.NativeBootstrap
import com.example.shell.ShellEnv
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient

/**
 * Movable terminal windows drawn over other apps (like Termux:Float), each with its own session.
 * Only the window that was touched last takes the keyboard; its title bar is green.
 */
class FloatingTerminalService : Service() {
  private val windows = mutableListOf<FloatingWindow>()
  private var opened = 0

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    startForeground(NOTIFICATION_ID, notification())
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    addWindow()
    return START_NOT_STICKY
  }

  override fun onDestroy() {
    windows.toList().forEach { it.remove() }
    super.onDestroy()
  }

  private fun addWindow() {
    if (windows.size >= MAX_WINDOWS) {
      Toast.makeText(this, "At most $MAX_WINDOWS floating windows", Toast.LENGTH_SHORT).show()
      return
    }
    try {
      val w = FloatingWindow(++opened)
      windows.add(w)
      focus(w)
    } catch (e: Exception) {
      android.util.Log.e(TAG, "Cannot open floating window", e)
      if (windows.isEmpty()) stopSelf()
    }
  }

  private fun focus(target: FloatingWindow?) {
    windows.forEach { it.setFocused(it === target) }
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
  private inner class FloatingWindow(private val number: Int) {
    private val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val metrics = resources.displayMetrics
    private val pad = (8 * metrics.density).toInt()
    private val params: WindowManager.LayoutParams
    private val root: LinearLayout
    private val bar: LinearLayout
    private val title: TextView
    private val view: TerminalView
    private val session: TerminalSession
    private var focused = false

    private val sessionClient: TerminalSessionClient =
      object : TerminalSessionClient {
        override fun onTextChanged(changedSession: TerminalSession) {
          view.onScreenUpdated()
        }

        override fun onTitleChanged(changedSession: TerminalSession) {}

        override fun onSessionFinished(finishedSession: TerminalSession) {
          remove()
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

    private val viewClient: TerminalViewClient =
      object : TerminalViewClient {
        override fun onScale(scale: Float) = 1.0f

        override fun onSingleTapUp(e: MotionEvent?) {
          focus(this@FloatingWindow)
          showKeyboard()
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

    init {
      val type =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE
      params =
        WindowManager.LayoutParams(
          (metrics.widthPixels * 0.9f).toInt(),
          (metrics.heightPixels * 0.3f).toInt(),
          type,
          WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
          PixelFormat.TRANSLUCENT,
        )
      params.gravity = Gravity.TOP or Gravity.START
      // Cascade new windows so that each title bar stays reachable.
      val step = (number - 1) % 6
      params.x = (metrics.widthPixels * 0.03f).toInt() + step * pad
      params.y = (metrics.heightPixels * 0.06f).toInt() + step * pad * 6

      // Any touch inside a window gives it the keyboard.
      root = object : LinearLayout(this@FloatingTerminalService) {
        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
          if (ev.action == MotionEvent.ACTION_DOWN && !focused) focus(this@FloatingWindow)
          return false
        }
      }
      root.orientation = LinearLayout.VERTICAL
      root.setBackgroundColor(Color.BLACK)

      bar = LinearLayout(this@FloatingTerminalService)
      title = label("")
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
            update()
          }
        }
        true
      }
      bar.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

      view = TerminalView(this@FloatingTerminalService, null)
      view.setTerminalViewClient(viewClient)
      view.setTextSize((11 * metrics.scaledDensity).toInt())
      view.isFocusable = true
      view.isFocusableInTouchMode = true

      val files = ShellEnv.filesDir(this@FloatingTerminalService)
      val native = NativeBootstrap.isInstalled(files)
      val usr = NativeBootstrap.prefix(files).path
      val home = files.path + "/home"
      // The same smart shell as the main screen, when it is installed.
      val zsh = native && java.io.File("$usr/bin/zsh").canExecute() && java.io.File("$home/.zshrc").exists()
      val shell = if (zsh) "$usr/bin/zsh" else if (native) "$usr/bin/bash" else "/system/bin/sh"
      val args = if (zsh) arrayOf("zsh", "-l") else if (native) arrayOf("bash", "-l") else arrayOf("sh")
      session = TerminalSession(shell, home, args, ShellEnv.build(this@FloatingTerminalService, native), 2000, sessionClient)
      view.attachSession(session)

      var fullHeight = params.height
      val keys = LinearLayout(this@FloatingTerminalService).apply { setBackgroundColor(Color.rgb(27, 37, 48)) }
      val grip = label("◢")
      val plus = label("＋")
      plus.setOnClickListener { addWindow() }
      val minimize = label("—")
      minimize.setOnClickListener {
        val hide = view.visibility == android.view.View.VISIBLE
        if (hide) fullHeight = params.height
        view.visibility = if (hide) android.view.View.GONE else android.view.View.VISIBLE
        keys.visibility = view.visibility
        params.height = if (hide) WindowManager.LayoutParams.WRAP_CONTENT else fullHeight
        // A minimized window gives the keyboard back to the app underneath.
        if (hide) setFocused(false) else focus(this)
        update()
      }
      val close = label("✕")
      close.setOnClickListener { remove() }
      bar.addView(plus)
      bar.addView(minimize)
      bar.addView(close)

      listOf(
        "ESC" to "\u001b", "TAB" to "\t", "^C" to "\u0003",
        "↑" to "\u001b[A", "↓" to "\u001b[B", "→" to "\u001b[C",
      ).forEach { (name, bytes) ->
        val key = label(name).apply { gravity = Gravity.CENTER }
        key.setOnClickListener { session.write(bytes) }
        keys.addView(key, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
      }
      // Drag this corner to make the window bigger or smaller.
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
            update()
          }
        }
        true
      }
      keys.addView(grip)

      root.addView(bar)
      root.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
      root.addView(keys)
      wm.addView(root, params)
    }

    private fun label(value: String) =
      TextView(this@FloatingTerminalService).apply {
        text = value
        setTextColor(Color.WHITE)
        setPadding(pad * 3 / 2, pad, pad * 3 / 2, pad)
      }

    private fun update() {
      if (root.isAttachedToWindow) wm.updateViewLayout(root, params)
    }

    fun setFocused(value: Boolean) {
      focused = value
      params.flags =
        if (value) WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        else WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
      bar.setBackgroundColor(if (value) Color.rgb(0, 150, 100) else Color.rgb(27, 37, 48))
      title.text = if (value) "▶ #$number typing here" else "≡ #$number"
      view.alpha = if (value) 1f else 0.6f
      update()
      if (value) view.requestFocus()
    }

    fun remove() {
      if (!windows.remove(this)) return
      session.finishIfRunning()
      if (root.isAttachedToWindow) wm.removeView(root)
      if (windows.isEmpty()) stopSelf() else focus(windows.last())
    }

    private fun showKeyboard() {
      // The window needs a moment to receive focus before the keyboard can attach to it.
      view.postDelayed(
        {
          view.requestFocus()
          (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(view, 0)
        },
        150,
      )
    }
  }

  private companion object {
    const val TAG = "sa4c_float"
    const val NOTIFICATION_ID = 4101
    const val MAX_WINDOWS = 10
  }
}
