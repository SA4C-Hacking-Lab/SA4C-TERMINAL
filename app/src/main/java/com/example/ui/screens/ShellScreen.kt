package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.util.TypedValue
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.verticalScroll
import com.example.shell.releases
import androidx.compose.runtime.saveable.rememberSaveable
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalViewClient
import android.view.KeyEvent
import com.example.service.FloatingTerminalService
import android.provider.Settings
import android.net.Uri
import android.content.Intent
import com.termux.terminal.TextStyle
import com.termux.terminal.TerminalColors
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.shell.Distro
import com.example.shell.InstallState
import com.example.shell.KaliRootfsVariant
import com.example.shell.ShellViewModel
import com.termux.view.TerminalView

private val TerminalBg = Color(0xFF0B0F14)

/** SA4C PTY terminal with extra keys and a Linux/package installer. */
@Composable
fun ShellScreen(vm: ShellViewModel, onMenu: () -> Unit = {}) {
  val installState by vm.installState.collectAsStateWithLifecycle()
  // Reading titleTick makes tab labels refresh when a program changes the terminal title.
  @Suppress("UNUSED_VARIABLE") val tick = vm.titleTick

  val context = LocalContext.current
  val density = LocalDensity.current
  // The installer banner should not steal vertical space while the software keyboard is open.
  val imeVisible = WindowInsets.ime.getBottom(density) > 0
  val storageLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
      vm.onStorageResult(result.values.any { it })
    }
  LaunchedEffect(Unit) {
    vm.storageRequests.collect {
      val ok =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
      if (ok) vm.onStorageResult(true)
      else storageLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }
  }

  LaunchedEffect(vm.notice) {
    vm.notice?.let {
      android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
      vm.notice = null
    }
  }

  LaunchedEffect(Unit) {
    com.example.shell.PendingOpen.file.collect { name ->
      if (name != null) {
        com.example.shell.PendingOpen.file.value = null
        vm.runInNewTab("cd \"\$HOME/opened\" && ls -l")
        vm.notice = "Saved to ~/opened/$name"
      }
    }
  }

  Column(modifier = Modifier.fillMaxSize().background(TerminalBg).imePadding()) {
    // Terminal-only mode: the tab bar appears once there is something to switch between.
    TabsRow(vm) // always visible: + and Split must stay reachable
    if (!imeVisible) InstallBanner(vm, installState)

    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
      val session = vm.activeSession
      if (session != null) {
        TerminalHost(vm)
      } else {
        Column(
          modifier = Modifier.fillMaxSize().padding(24.dp),
          verticalArrangement = Arrangement.Center,
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text(
            if (vm.crashed) "The shell exited immediately." else "Starting shell…",
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
          )
          if (vm.crashed) {
            Button(onClick = vm::newSession, modifier = Modifier.padding(top = 12.dp)) { Text("Restart shell") }
          }
        }
      }
    }
    ExtraKeysRow(vm, onMenu)
  }
}

@Composable
private fun TerminalHost(vm: ShellViewModel) {
  if (vm.splitView && vm.sessions.size > 1) {
    SplitTerminals(vm)
  } else {
    val session = vm.activeSession ?: return
    TerminalPane(vm, session, selected = true, fontSp = vm.fontSp, modifier = Modifier.fillMaxSize())
  }
}

/** All tabs at once, in a grid. Drag the grey bars to resize rows and columns. */
@Composable
private fun SplitTerminals(vm: ShellViewModel) {
  val sessions = vm.sessions.toList()
  val columns = vm.splitColumns.coerceAtMost(sessions.size)
  val rows = sessions.chunked(columns)
  val rowWeights = remember(rows.size) { mutableStateListOf<Float>().apply { repeat(rows.size) { add(1f) } } }
  val columnWeights = remember(columns) { mutableStateListOf<Float>().apply { repeat(columns) { add(1f) } } }
  var heightPx by remember { mutableIntStateOf(1) }
  var widthPx by remember { mutableIntStateOf(1) }

  Column(
    modifier = Modifier.fillMaxSize().onSizeChanged {
      heightPx = it.height.coerceAtLeast(1)
      widthPx = it.width.coerceAtLeast(1)
    }
  ) {
    rows.forEachIndexed { r, row ->
      if (r > 0) {
        Box(
          modifier = Modifier.fillMaxWidth().height(10.dp).background(Color(0xFF2A3744))
            .draggable(
              orientation = Orientation.Vertical,
              state = rememberDraggableState { dy -> moveWeight(rowWeights, r - 1, dy / heightPx * rowWeights.sum()) },
            )
        )
      }
      Row(modifier = Modifier.weight(rowWeights[r]).fillMaxWidth()) {
        for (c in 0 until columns) {
          if (c > 0) {
            Box(
              modifier = Modifier.width(10.dp).fillMaxHeight().background(Color(0xFF2A3744))
                .draggable(
                  orientation = Orientation.Horizontal,
                  state = rememberDraggableState { dx -> moveWeight(columnWeights, c - 1, dx / widthPx * columnWeights.sum()) },
                )
            )
          }
          val session = row.getOrNull(c)
          if (session == null) {
            Box(modifier = Modifier.weight(columnWeights[c]).fillMaxHeight())
          } else {
            val index = r * columns + c
            val selected = index == vm.activeIndex
            key(session) {
              Column(
                modifier = Modifier.weight(columnWeights[c]).fillMaxHeight()
                  .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else Color(0xFF2A3744))
                  .padding(if (selected) 3.dp else 1.dp)
                  .alpha(if (selected) 1f else 0.55f)
              ) {
                Text(
                  (if (selected) "▶ TYPING HERE · " else "") +
                    "${index + 1}: ${session.title?.takeIf { it.isNotBlank() } ?: "shell"}",
                  color = if (selected) Color.Black else Color(0xFFB0BAC5),
                  fontSize = 11.sp,
                  fontFamily = FontFamily.Monospace,
                  maxLines = 1,
                  modifier = Modifier.fillMaxWidth()
                    .background(if (selected) MaterialTheme.colorScheme.primary else Color(0xFF111820))
                    .clickable { vm.selectSession(index) }.padding(horizontal = 6.dp),
                )
                TerminalPane(
                  vm, session, selected,
                  fontSp = (vm.fontSp - 2).coerceAtLeast(8),
                  modifier = Modifier.weight(1f).fillMaxWidth(),
                )
              }
            }
          }
        }
      }
    }
  }
}

/** Moves size from the neighbour after [index] to [index], keeping both usable. */
private fun moveWeight(weights: MutableList<Float>, index: Int, delta: Float) {
  if (index + 1 >= weights.size) return
  val pair = weights[index] + weights[index + 1]
  val min = minOf(0.3f, pair / 2)
  val first = (weights[index] + delta).coerceIn(min, pair - min)
  weights[index] = first
  weights[index + 1] = pair - first
}

@Composable
private fun TerminalPane(vm: ShellViewModel, session: TerminalSession, selected: Boolean, fontSp: Int, modifier: Modifier) {
  val context = LocalContext.current
  val typeface = remember(context) { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }
  val textPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, fontSp.toFloat(), context.resources.displayMetrics).toInt()

  AndroidView(
    modifier = modifier.clipToBounds(),
    factory = { ctx ->
      TerminalView(ctx, null).apply {
        val view = this
        // Same behaviour for every pane, except that a tap selects the tapped pane.
        setTerminalViewClient(
          object : TerminalViewClient by vm.viewClient {
            override fun onSingleTapUp(e: MotionEvent) {
              view.requestFocus()
              vm.activeView = view
              val index = vm.sessions.indexOf(view.currentSession)
              if (index >= 0) vm.selectSession(index)
              (ctx.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
            }
          }
        )
        // The text-selection "More" button calls showContextMenu(); without a listener the menu was empty.
        setOnCreateContextMenuListener { menu, _, _ -> buildTerminalMenu(this, vm, menu) }
        isFocusable = true
        isFocusableInTouchMode = true
        keepScreenOn = false
      }
    },
    update = { view ->
      // Order matters: setTextSize creates the renderer that setTypeface reads (NPE otherwise).
      view.setTextSize(textPx)
      typeface?.let { view.setTypeface(it) }
      // The renderer only paints cells that differ from the theme background, so the view paints it.
      vm.theme // recompose when the theme changes
      view.setBackgroundColor(TerminalColors.COLOR_SCHEME.mDefaultColors[TextStyle.COLOR_INDEX_BACKGROUND])
      val changed = view.currentSession !== session
      if (changed) view.attachSession(session)
      vm.paneViews.entries.removeAll { it.value === view && it.key !== session }
      vm.paneViews[session] = view
      if (selected) {
        vm.activeView = view
        // Request focus only when this pane becomes selected or shows another session: doing it on
        // every recomposition can steal focus from controls and repeatedly summon the IME.
        if (changed || view.tag != true) view.requestFocus()
      }
      view.tag = selected
      view.onScreenUpdated()
    },
    onRelease = { view ->
      vm.paneViews.entries.removeAll { it.value === view }
      if (vm.activeView === view) vm.activeView = null
    },
  )
}

private val urlRegex = Regex("""https?://[^\s"'<>)\]]+""")

private fun buildTerminalMenu(view: TerminalView, vm: ShellViewModel, menu: android.view.ContextMenu) {
  val ctx = view.context
  val session = view.currentSession

  fun transcript(): String = session?.emulator?.screen?.transcriptTextWithoutJoinedLines.orEmpty()

  fun copy(text: String) {
    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText("SA4C", text))
    android.widget.Toast.makeText(ctx, "Copied", android.widget.Toast.LENGTH_SHORT).show()
  }

  fun links(): List<String> = urlRegex.findAll(transcript()).map { it.value.trimEnd('.', ',', ';') }.distinct().toList().takeLast(30).reversed()

  fun pickLink(title: String, onPick: (String) -> Unit) {
    val urls = links()
    when {
      urls.isEmpty() -> android.widget.Toast.makeText(ctx, "No links found on the screen", android.widget.Toast.LENGTH_SHORT).show()
      urls.size == 1 -> onPick(urls[0])
      else -> android.app.AlertDialog.Builder(ctx).setTitle(title).setItems(urls.toTypedArray()) { _, i -> onPick(urls[i]) }.show()
    }
  }

  fun item(title: String, action: () -> Unit) {
    menu.add(0, 0, 0, title).setOnMenuItemClickListener {
      action()
      true
    }
  }

  item("Copy all text") { copy(transcript().trimEnd()) }
  item("Copy a link") { pickLink("Copy a link") { copy(it) } }
  item("Open a link") {
    pickLink("Open a link") { url ->
      try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
      } catch (_: Exception) {
        android.widget.Toast.makeText(ctx, "No app can open this link", android.widget.Toast.LENGTH_SHORT).show()
      }
    }
  }
  item("Share transcript") {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, transcript().trimEnd())
    ctx.startActivity(Intent.createChooser(send, "Share transcript").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  }
  item("Reset terminal") { session?.reset() }
  item("Kill process") { session?.finishIfRunning() }
  item(if (view.keepScreenOn) "Keep screen on: turn off" else "Keep screen on: turn on") { view.keepScreenOn = !view.keepScreenOn }
  item(if (vm.wakeLock) "Wake lock: turn off" else "Wake lock: turn on") { vm.setWakeLock(!vm.wakeLock) }
  item("Keep running in background") { vm.keepAlive() }
  item("Exit app (close all shells)") { vm.exitApp() }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TabsRow(vm: ShellViewModel) {
  var closing by remember { mutableStateOf<com.termux.terminal.TerminalSession?>(null) }
  Row(
    modifier = Modifier.fillMaxWidth().background(Color(0xFF111820)).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Surface(
      color = if (vm.splitView) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else Color(0xFF1B2530),
      shape = MaterialTheme.shapes.small,
      modifier = Modifier.clickable { vm.toggleSplit() },
    ) {
      Text(if (vm.splitView) "▦ Split on" else "▦ Split", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
    }
    if (vm.splitView) {
      Surface(color = Color(0xFF1B2530), shape = MaterialTheme.shapes.small, modifier = Modifier.clickable { vm.cycleSplitColumns() }) {
        Text("${vm.splitColumns} col", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
      }
    }
    // Compact numbered tabs without a close mark, so a stray tap cannot end a session.
    // Hold a tab (or tap the open one again) to close it; closing always asks first.
    vm.sessions.forEachIndexed { index, s ->
      val selected = index == vm.activeIndex
      Surface(
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else Color(0xFF1B2530),
        shape = MaterialTheme.shapes.small,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.combinedClickable(
          onClick = { if (selected) closing = s else vm.selectSession(index) },
          onLongClick = { closing = s },
        ),
      ) {
        Text("${index + 1}", color = Color.White, fontSize = 13.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
      }
    }
    closing?.let { target ->
      val index = vm.sessions.indexOf(target)
      if (index < 0) closing = null
      else AlertDialog(
        onDismissRequest = { closing = null },
        title = { Text("Close tab ${index + 1}?") },
        text = { Text("${target.title?.takeIf { it.isNotBlank() } ?: "shell"}\n\nAnything running in it will stop.") },
        confirmButton = { TextButton(onClick = { closing = null; vm.closeSession(index) }) { Text("Close") } },
        dismissButton = { TextButton(onClick = { closing = null }) { Text("Keep") } },
      )
    }
    Surface(color = Color(0xFF1B2530), shape = MaterialTheme.shapes.small, modifier = Modifier.clickable { vm.newSession() }) {
      Icon(Icons.Filled.Add, contentDescription = "New tab", tint = Color.White, modifier = Modifier.padding(6.dp))
    }
  }
}

@Composable
private fun InstallBanner(vm: ShellViewModel, state: InstallState) {
  var showKaliVariants by remember { mutableStateOf(false) }

  when {
    state is InstallState.Running -> {
      Card(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
        Column(modifier = Modifier.padding(12.dp)) {
          Text(state.step, style = MaterialTheme.typography.titleSmall)
          val f = state.fraction
          if (f != null) LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
          else LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
          TextButton(onClick = vm::cancelInstall) { Text("Cancel") }
        }
      }
    }
    state is InstallState.Failed -> {
      Card(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
        Column(modifier = Modifier.padding(12.dp)) {
          Text("Install failed", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
          Text(state.message, style = MaterialTheme.typography.bodySmall)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (vm.installingDistro != null) {
              Button(onClick = { vm.installLinux(vm.installingDistro!!, vm.installingVariant) }) { Text("Retry") }
            }
            OutlinedButton(onClick = vm::dismissInstallMessage) { Text("Dismiss") }
          }
        }
      }
    }
    else -> {
      // Linux distributions are optional: the native packages work without one, so do not ask for it.
      if (vm.showEnvironmentBanner && vm.installedDistros.isEmpty() && !vm.nativeReady) Card(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("Linux environments", style = MaterialTheme.typography.titleSmall)
            Icon(Icons.Filled.Close, contentDescription = "Close Linux environments panel", modifier = Modifier.clickable { vm.dismissEnvironmentBanner() }.padding(6.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Text("Choose a distribution to install or open. You can also launch it by typing its command in the shell.", style = MaterialTheme.typography.bodySmall)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Distro.values().forEach { distro ->
              val installed = distro in vm.installedDistros
              if (distro == Distro.KALI) {
                OutlinedButton(onClick = { showKaliVariants = true }) {
                  Text(if (installed) "Kali options" else "Install Kali")
                }
              } else if (installed) {
                Button(onClick = { vm.openOrInstall(distro) }) { Text("Open ${distro.title}") }
              } else {
                OutlinedButton(onClick = { vm.openOrInstall(distro) }) { Text("Install ${distro.title}") }
              }
            }
          }
          Text("SA4C command: sa update | sa install <package> | sa use <distro>. Ubuntu/Debian use apt internally; Alpine uses apk.", style = MaterialTheme.typography.bodySmall)
        }
      }
    }
  }

  if (showKaliVariants) {
    AlertDialog(
      onDismissRequest = { showKaliVariants = false },
      title = { Text("Choose Kali installation") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          KaliRootfsVariant.values().forEach { variant ->
            OutlinedButton(
              onClick = {
                showKaliVariants = false
                vm.openOrInstall(Distro.KALI, variant)
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              val installed = vm.installer.isInstalled(Distro.KALI, variant)
              Text("${if (installed) "Open" else "Install"} ${variant.title} • need about ${variant.minFreeMb / 1000} GB free")
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showKaliVariants = false }) { Text("Cancel") }
      },
    )
  }
}

// Commands offered by the CMD key. They are typed into the terminal, not run, so they can be edited.
private val commands =
  listOf(
    "sa4c-help",
    "sa update",
    "sa install python3 git curl",
    "sa search ",
    "sa use kali",
    "kali",
    "ns",
    "kali --root",
    "alpine",
    "ubuntu",
    "sa4c-html index.html",
    "exit",
    "clear",
  )

// Native runtime commands use the SA4C package interface.
private val nativeCommands =
  listOf("sa4c-help", "sa update && sa install sa4c-suite", "sa-help list", "sa update", "sa list-installed", "sa search ", "sa install ", "sa use alpine", "sa use ubuntu", "sa use kali", "sa4c-html index.html", "alpine", "ubuntu", "kali", "ns", "kali --root", "exit", "clear")

/** Two fixed rows of equally wide keys, so nothing scrolls out of sight. */
@Composable
private fun ExtraKeysRow(vm: ShellViewModel, onMenu: () -> Unit) {
  val context = LocalContext.current
  var allKeys by rememberSaveable { mutableStateOf(false) }
  var picker by remember { mutableStateOf<String?>(null) }

  fun float() {
    if (Settings.canDrawOverlays(context)) {
      ContextCompat.startForegroundService(context, Intent(context, FloatingTerminalService::class.java))
    } else {
      // The user grants "display over other apps" once, then picks this again.
      context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
    }
  }

  val more: List<Pair<String, () -> Unit>> =
    listOf(
      "New tab" to { vm.newSession() },
      "Paste" to { vm.paste() },
      "Bigger text" to { vm.changeFont(1) },
      "Smaller text" to { vm.changeFont(-1) },
      "Colour theme" to { picker = "theme" },
      "Run a shortcut" to { picker = "run" },
      "Floating window" to { float() },
      (if (vm.splitView) "Split screen: turn off" else "Split screen: turn on") to { vm.toggleSplit() },
      "Allow storage access" to { vm.requestStorage() },
      (if (vm.wakeLock) "Wake lock: turn off" else "Wake lock: turn on") to { vm.setWakeLock(!vm.wakeLock) },
      "Keep running in background" to { vm.keepAlive() },
      "Exit app (close all shells)" to { vm.exitApp() },
      "Type |" to { vm.sendText("|") },
      "Type ~" to { vm.sendText("~") },
      "Type _" to { vm.sendText("_") },
      "Type \$" to { vm.sendText("\$") },
      "Page up" to { vm.sendKey(KeyEvent.KEYCODE_PAGE_UP) },
      "Page down" to { vm.sendKey(KeyEvent.KEYCODE_PAGE_DOWN) },
    )

  when (picker) {
    "cmd" -> PickerDialog("Commands", if (vm.nativeReady) nativeCommands else commands, "", { picker = null }) { vm.sendText(it) }
    "linux" -> LinuxChooser(vm, onDismiss = { picker = null })
    "more" ->
      // onPick may open another picker, so dismissing must not reset it.
      PickerDialog("More", more.map { it.first }, "", { if (picker == "more") picker = null }) { choice ->
        picker = null
        more.firstOrNull { it.first == choice }?.second?.invoke()
      }
    "theme" ->
      PickerDialog("Colour theme", listOf("Default") + vm.themes, "", { picker = null }) {
        vm.selectTheme(it.takeIf { name -> name != "Default" })
      }
    "run" -> PickerDialog("Shortcuts", vm.shortcuts(), "Put scripts in ~/.shortcuts to list them here.", { picker = null }, vm::runShortcut)
  }

  Column(
    modifier = Modifier.fillMaxWidth().background(Color(0xFF111820)).padding(horizontal = 4.dp, vertical = 4.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    // The everyday keys; "⋯" opens the full set.
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
      val key = Modifier.weight(1f)
      KeyChip("ESC", key) { vm.sendKey(KeyEvent.KEYCODE_ESCAPE) }
      KeyChip("TAB", key) { vm.sendKey(KeyEvent.KEYCODE_TAB) }
      KeyChip("CTRL", key, active = vm.ctrlOn) { vm.ctrlOn = !vm.ctrlOn }
      KeyChip("ALT", key, active = vm.altOn) { vm.altOn = !vm.altOn }
      KeyChip("-", key) { vm.sendText("-") }
      KeyChip("/", key) { vm.sendText("/") }
      KeyChip("↑", key) { vm.sendKey(KeyEvent.KEYCODE_DPAD_UP) }
      KeyChip("⋯", key, active = allKeys) { allKeys = !allKeys }
      KeyChip("MENU", Modifier.weight(1.6f), onClick = onMenu)
    }
    // Only the keys that the first row does not already have.
    if (allKeys) {
      Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val key = Modifier.weight(1f)
        KeyChip("HOME", key) { vm.sendKey(KeyEvent.KEYCODE_MOVE_HOME) }
        KeyChip("←", key) { vm.sendKey(KeyEvent.KEYCODE_DPAD_LEFT) }
        KeyChip("↓", key) { vm.sendKey(KeyEvent.KEYCODE_DPAD_DOWN) }
        KeyChip("→", key) { vm.sendKey(KeyEvent.KEYCODE_DPAD_RIGHT) }
        KeyChip("END", key) { vm.sendKey(KeyEvent.KEYCODE_MOVE_END) }
        KeyChip("PGUP", key) { vm.sendKey(KeyEvent.KEYCODE_PAGE_UP) }
        KeyChip("PGDN", key) { vm.sendKey(KeyEvent.KEYCODE_PAGE_DOWN) }
        KeyChip("SHIFT", Modifier.weight(1.4f), active = vm.shiftOn) { vm.shiftOn = !vm.shiftOn }
        KeyChip("WIN", key, active = vm.altOn) { vm.altOn = !vm.altOn } // terminal Meta = ESC prefix
      }
      Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val key = Modifier.weight(1f)
        KeyChip("CMD", key) { picker = "cmd" }
        KeyChip("LINUX", key) { picker = "linux" }
        KeyChip("PASTE", key) { vm.paste() }
        KeyChip("|", key) { vm.sendText("|") }
        KeyChip("~", key) { vm.sendText("~") }
        KeyChip("MORE", key) { picker = "more" }
      }
    }
  }
}

/** Lists every distribution and version; [only] limits it to one distribution. */
@Composable
fun LinuxChooser(vm: ShellViewModel, only: Distro? = null, onDismiss: () -> Unit, onPicked: () -> Unit = {}) {
  var replace by remember { mutableStateOf<Pair<Distro, String>?>(null) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (replace == null) "Choose Linux version" else "Replace installed version?") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val pending = replace
        if (pending != null) {
          Text("Installing this version deletes the files inside your current ${pending.first.title}. Your app home folder is kept.")
          Button(onClick = { vm.openRelease(pending.first, pending.second); onPicked(); onDismiss() }) { Text("Delete and install") }
        } else {
          (only?.let { listOf(it) } ?: Distro.values().toList()).forEach { distro ->
            Text(distro.title, style = MaterialTheme.typography.titleSmall)
            val installed = if (distro in vm.installedDistros) vm.installer.installedRelease(distro) else null
            distro.releases.forEach { release ->
              OutlinedButton(
                onClick = {
                  if (installed != null && installed != release.id) replace = distro to release.id
                  else {
                    vm.openRelease(distro, release.id)
                    onPicked()
                    onDismiss()
                  }
                },
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text((if (installed == release.id) "Open " else "Install ") + release.title)
              }
            }
          }
        }
      }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@Composable
private fun PickerDialog(title: String, items: List<String>, empty: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      if (items.isEmpty()) Text(empty)
      else
        LazyColumn(Modifier.heightIn(max = 400.dp)) {
          items(items) { item ->
            Text(
              item,
              modifier = Modifier.fillMaxWidth().clickable {
                onPick(item)
                onDismiss()
              }.padding(vertical = 12.dp),
            )
          }
        }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
  )
}

@Composable
private fun KeyChip(label: String, modifier: Modifier = Modifier, active: Boolean = false, onClick: () -> Unit) {
  Surface(
    color = if (active) MaterialTheme.colorScheme.primary else Color(0xFF1B2530),
    shape = MaterialTheme.shapes.small,
    modifier = modifier.height(36.dp).clickable(onClick = onClick),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Text(label, color = if (active) Color.Black else Color.White, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false)
    }
  }
}
