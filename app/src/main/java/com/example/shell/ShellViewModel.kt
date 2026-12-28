package com.example.shell

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.Properties
import com.termux.terminal.TerminalColors
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.example.BuildConfig
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.service.Sa4cSessionService
import java.io.File
import com.termux.terminal.KeyHandler
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the real PTY shell sessions, the toggle state of the
 * Ctrl/Alt extra keys and the Linux installer.
 */
class ShellViewModel(application: Application) : AndroidViewModel(application) {

  private val ctx: Context = application.applicationContext
  private val prefs = ctx.getSharedPreferences("sa4c_shell", Context.MODE_PRIVATE)
  val installer = LinuxInstaller(ctx)

  val sessions = mutableStateListOf<TerminalSession>()
  var activeIndex by mutableIntStateOf(0)
  private val terminalModifierState = TerminalModifierState()
  var ctrlOn: Boolean
    get() = terminalModifierState.ctrlOn
    set(value) { terminalModifierState.ctrlOn = value }
  var altOn: Boolean
    get() = terminalModifierState.altOn
    set(value) { terminalModifierState.altOn = value }
  var shiftOn: Boolean
    get() = terminalModifierState.shiftOn
    set(value) { terminalModifierState.shiftOn = value }
  var fontSp by mutableIntStateOf(prefs.getInt("font_sp", 12).coerceIn(8, 30))
  var titleTick by mutableIntStateOf(0)
  val installedDistros = mutableStateListOf<Distro>().apply { addAll(Distro.values().filter { installer.isInstalled(it) }) }
  /** Linux-environments banner: dismissal is remembered (it used to reset whenever the keyboard opened). */
  var showEnvironmentBanner by mutableStateOf(prefs.getBoolean("env_banner", true))
    private set

  /** One-shot message for the UI (permission results etc.); the screen clears it after showing. */
  var notice by mutableStateOf<String?>(null)

  fun dismissEnvironmentBanner() {
    showEnvironmentBanner = false
    prefs.edit().putBoolean("env_banner", false).apply()
  }

  var installingDistro by mutableStateOf<Distro?>(null)
  var installingVariant by mutableStateOf(KaliRootfsVariant.MINIMAL)
  var ready by mutableStateOf(false)
  var nativeReady by mutableStateOf(false)
  var crashed by mutableStateOf(false)
  var wakeLock by mutableStateOf(false)
  var theme by mutableStateOf(prefs.getString("theme", null))

  private val _storageRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
  val storageRequests: SharedFlow<Unit> = _storageRequests
  private var apiBridge: ApiBridge? = null
  private var lastCreateElapsedRealtime = 0L
  @Volatile private var isClearing = false

  private val _installState = MutableStateFlow<InstallState>(InstallState.Idle)
  val installState: StateFlow<InstallState> = _installState
  private var installJob: Job? = null

  /** The focused TerminalView; extra keys and paste go here. */
  var activeView: TerminalView? = null

  /** Every TerminalView on screen, so that all split panes redraw while their programs run. */
  val paneViews = mutableMapOf<TerminalSession, TerminalView>()

  /** Counts "menu" commands typed in the terminal; the app opens the menu page on each. */
  var menuRequest by mutableIntStateOf(0)
    private set

  var splitView by mutableStateOf(prefs.getBoolean("split_view", false))
    private set
  var splitColumns by mutableIntStateOf(prefs.getInt("split_columns", 1).coerceIn(1, MAX_SPLIT_COLUMNS))
    private set

  fun toggleSplit() {
    splitView = !splitView
    prefs.edit().putBoolean("split_view", splitView).apply()
    if (splitView && sessions.size < 2) newSession()
  }

  fun cycleSplitColumns() {
    splitColumns = splitColumns % MAX_SPLIT_COLUMNS + 1
    prefs.edit().putInt("split_columns", splitColumns).apply()
  }

  val activeSession: TerminalSession?
    get() = sessions.getOrNull(activeIndex)

  init {
    loadTheme(theme)
    viewModelScope.launch {
      withContext(Dispatchers.IO) {
        installer.installScripts()
        installSa4cExtras()
        setUpNative()
        repairNative()
        // Finishes (or times out and retries on the next start) before the shell opens, so nothing
        // installs invisibly in the background while the user is already typing commands.
        installSmartShell()
      }
      apiBridge =
        ApiBridge(
            File(installer.prefixDir, "var/api"),
            AndroidApiBackend(ctx, { on -> viewModelScope.launch { setWakeLock(on) } }, { requestStorage() }),
          )
          .also { it.start() }
      ready = true
      if (sessions.isEmpty()) newSession()
    }
  }

  /** First start: verifies and installs the bundled or remote SA4C bootstrap on ARM64. */
  private fun setUpNative() {
    val files = ShellEnv.filesDir(ctx)
    if (NativeBootstrap.isInstalled(files)) {
      nativeReady = true
      return
    }
    if (NativeBootstrap.ABI !in Build.SUPPORTED_ABIS) return

    val bundled = NativeBootstrap.ASSET in ctx.assets.list("").orEmpty()
    val repository = BuildConfig.SA4C_BOOTSTRAP_BASE_URL.trim()
    if (!bundled && repository.isBlank()) {
      _installState.value = InstallState.Failed("SA4C bootstrap source is not configured.")
      return
    }

    _installState.value = InstallState.Running("Preparing SA4C bootstrap", null)
    var downloaded: File? = null
    try {
      val source = if (bundled) {
        ctx.assets.open(NativeBootstrap.ASSET)
      } else {
        downloaded = BootstrapVerifier.downloadVerified(
          baseUrl = repository,
          expectedPackage = ctx.packageName,
          abi = NativeBootstrap.ABI,
          destination = File(ctx.cacheDir, "sa4c-bootstrap-aarch64.zip"),
        ) { done, total ->
          _installState.value = InstallState.Running(
            "Downloading SA4C bootstrap",
            if (total > 0L) (done.toFloat() / total).coerceIn(0f, 1f) else null,
          )
        }
        downloaded!!.inputStream()
      }
      _installState.value = InstallState.Running("Installing verified SA4C environment", null)
      source.use { NativeBootstrap.install(files, it, ShellEnv.build(ctx, native = true)) }
      nativeReady = true
      _installState.value = InstallState.Idle
    } catch (e: Exception) {
      Log.e(TAG, "SA4C native bootstrap failed", e)
      runCatching {
        File(files, "bootstrap.log").appendText(
          "\n[SA4C bootstrap failure] ${System.currentTimeMillis()}\n" +
            e.stackTraceToString() + "\n"
        )
      }
      _installState.value = InstallState.Failed(
        "SA4C setup could not finish. Diagnostic details are saved in bootstrap.log."
      )
    } finally {
      downloaded?.delete()
    }
  }
  /** Fixes known problems of the native runtime, so that users never have to type repair commands. */
  private fun repairNative() {
    if (!nativeReady) return
    val prefix = NativeBootstrap.prefix(ShellEnv.filesDir(ctx))
    // The repository only publishes Packages and Packages.gz: asking for .xz etc. first printed 404 errors.
    runCatching {
      val dir = File(prefix, "etc/apt/apt.conf.d").apply { mkdirs() }
      File(dir, "99sa4c").writeText("Acquire::CompressionTypes::Order:: \"gz\";\n")
    }.onFailure { Log.w(TAG, "Could not write apt settings", it) }
    // Old bootstraps contain dpkg-perl without its dependency clang, which makes every apt install fail.
    if (File(prefix, "var/lib/dpkg/info/dpkg-perl.list").exists() && !File(prefix, "bin/clang").exists()) {
      runCatching {
        runNative("repair.log", "dpkg", "--remove", "dpkg-scanpackages", "dpkg-perl")
      }.onFailure { Log.w(TAG, "Could not repair the package database", it) }
    }
  }

  /**
   * Runs a program of the native runtime without a terminal; its output goes to [logName].
   * With [timeoutMs] > 0, the process is killed and -1 is returned once that much time has
   * passed, so a stalled network call cannot hang app startup indefinitely.
   */
  private fun runNative(logName: String, program: String, vararg args: String, timeoutMs: Long = 0): Int {
    val prefix = NativeBootstrap.prefix(ShellEnv.filesDir(ctx))
    val pb = ProcessBuilder(listOf(File(prefix, "bin/$program").path) + args)
    pb.environment().clear()
    ShellEnv.build(ctx, native = true).forEach { pb.environment()[it.substringBefore('=')] = it.substringAfter('=') }
    pb.environment()["DEBIAN_FRONTEND"] = "noninteractive"
    pb.redirectErrorStream(true).redirectOutput(File(ShellEnv.filesDir(ctx), logName))
    val process = pb.start()
    if (timeoutMs <= 0) return process.waitFor()
    if (!process.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)) {
      process.destroyForcibly()
      return -1
    }
    return process.exitValue()
  }

  private fun smartShellConfig() = File(NativeBootstrap.prefix(ShellEnv.filesDir(ctx)), "etc/sa4c.zshrc")

  /**
   * Installs zsh with suggestions and highlighting, before the shell opens. Bounded by a timeout
   * so a slow or missing connection cannot delay startup for long; if it does not finish in time,
   * nothing is installed and the same attempt is retried the next time the app starts.
   */
  private suspend fun installSmartShell() {
    if (!nativeReady || smartShellConfig().exists()) return
    withContext(Dispatchers.Main) {
      if (_installState.value !is InstallState.Failed) {
        _installState.value = InstallState.Running("Setting up smart shell", null)
      }
    }
    val installed =
      runCatching {
        runNative("smart-shell.log", "apt-get", "update", timeoutMs = 45_000) == 0 &&
          runNative("smart-shell.log", "apt-get", "install", "-y", "sa4c-zsh", timeoutMs = 60_000) == 0
      }.getOrDefault(false)
    withContext(Dispatchers.Main) {
      if (_installState.value.let { it is InstallState.Running && it.step == "Setting up smart shell" }) {
        _installState.value = InstallState.Idle
      }
      if (installed) notice = "Smart shell is ready."
    }
  }

  /** zsh once it is installed, unless the user created ~/.sa4c/use-bash. */
  private fun smartShell(): File? {
    val zsh = File(NativeBootstrap.prefix(ShellEnv.filesDir(ctx)), "bin/zsh")
    if (!zsh.canExecute() || !smartShellConfig().exists() || File(installer.homeDir, ".sa4c/use-bash").exists()) return null
    val rc = File(installer.homeDir, ".zshrc")
    if (!rc.exists()) rc.writeText("source ${smartShellConfig().path}\n$BANNER_HOOK$ZSH_ALIAS_HOOK# Your own settings go below this line.\n")
    return zsh
  }

  /** The "menu" and "sa4c-tool" commands and the welcome banner. */
  private fun installSa4cExtras() {
    runCatching {
      val bin = File(ShellEnv.filesDir(ctx), "sa4c/bin").apply { mkdirs() }
      for (name in listOf("menu", "sa4c-tool", "sa4c-quick", "run", "why", "new-project", "home-backup")) {
        val target = File(bin, name)
        ctx.assets.open("shell/$name").use { input -> target.outputStream().use { input.copyTo(it) } }
        target.setExecutable(true, false)
      }
      val dir = File(installer.homeDir, ".sa4c").apply { mkdirs() }
      if (!bannerReset) {
        File(dir, "banner.shown").delete()
        bannerReset = true
      }
      ctx.assets.open("shell/banner.sh").use { input -> File(dir, "banner.sh").outputStream().use { input.copyTo(it) } }
      for (name in listOf(".bashrc", ".profile", ".zshrc")) {
        val rc = File(installer.homeDir, name)
        // .zshrc is created together with the smart shell; creating it here would skip its setup.
        if (name == ".zshrc" && !rc.exists()) continue
        if (!rc.exists() || BANNER_HOOK !in rc.readText()) rc.appendText("\n$BANNER_HOOK")
      }
      // bash-only: a typed command that belongs to a known-but-not-yet-installed SA4C package
      // (e.g. "sa-help" before "sa install sa4c-help") gets a real hint instead of a bare
      // "command not found" — looked up from the same local apt Packages lists that the
      // "SA4C Tools (by sector)" page already reads, so this works fully offline.
      File(installer.homeDir, ".bashrc").let { rc ->
        if (!rc.exists() || NOT_FOUND_HOOK !in rc.readText()) rc.appendText("\n$NOT_FOUND_HOOK")
      }
      // A login bash reads only the profile files, so they must load ~/.bashrc (aliases such as vma).
      for (name in listOf(".profile", ".bash_profile", ".bash_login")) {
        val rc = File(installer.homeDir, name)
        if (rc.exists() && BASHRC_HOOK !in rc.readText()) rc.appendText("\n$BASHRC_HOOK")
      }
      val zshrc = File(installer.homeDir, ".zshrc")
      if (zshrc.exists() && ZSH_ALIAS_HOOK !in zshrc.readText()) zshrc.appendText("\n$ZSH_ALIAS_HOOK")
    }.onFailure { Log.w(TAG, "Could not install the SA4C extras", it) }
  }

  // ---- sessions ---------------------------------------------------------------------------------

  fun newSession(startCommand: String? = null) {
    if (isClearing) return
    val home = installer.homeDir.absolutePath
    val zsh = if (nativeReady && startCommand == null) smartShell() else null
    val shell =
      zsh?.path
        ?: if (nativeReady) "${NativeBootstrap.prefix(ShellEnv.filesDir(ctx)).path}/bin/bash" else "/system/bin/sh"
    val name = shell.substringAfterLast('/')
    val args =
      when {
        startCommand != null -> arrayOf(name, "-c", startCommand)
        nativeReady -> arrayOf(name, "-l")
        else -> arrayOf(name)
      }
    var env = ShellEnv.build(ctx, nativeReady)
    if (zsh != null) env = env.map { if (it.startsWith("SHELL=")) "SHELL=${zsh.path}" else it }.toTypedArray()
    val session = TerminalSession(shell, home, args, env, 4000, sessionClient)
    // A newly selected tab must never inherit Ctrl/Alt toggles from the previous session.
    terminalModifierState.clear()
    lastCreateElapsedRealtime = SystemClock.elapsedRealtime()
    crashed = false
    sessions.add(session)
    activeIndex = sessions.lastIndex
    syncService()
  }

  /** Runs [command] in a new tab and leaves an interactive shell open so the output stays visible. */
  fun runInNewTab(command: String) {
    newSession("$command; exec \"\$SHELL\"")
  }

  fun closeSession(index: Int) {
    val s = sessions.getOrNull(index) ?: return
    s.finishIfRunning()
    removeSession(s)
  }

  fun selectSession(index: Int) {
    if (index in sessions.indices && index != activeIndex) {
      terminalModifierState.clear()
      activeIndex = index
    }
  }

  private fun removeSession(s: TerminalSession) {
    val idx = sessions.indexOf(s)
    if (idx < 0) return
    paneViews.remove(s)
    if (idx == activeIndex) terminalModifierState.clear()
    sessions.removeAt(idx)
    if (sessions.isEmpty()) {
      // Do not respawn a PTY while the ViewModel is shutting down.
      val elapsed = (SystemClock.elapsedRealtime() - lastCreateElapsedRealtime).coerceAtLeast(0L)
      if (SessionLifecyclePolicy.didExitImmediately(isClearing, elapsed)) crashed = true
      else if (SessionLifecyclePolicy.shouldRestartAfterLastSession(isClearing, elapsed)) newSession()
    } else {
      // Removing a tab before the active one shifts its index; keep the same PTY selected.
      activeIndex = SessionSelection.afterRemoval(activeIndex, idx, sessions.size)
    }
    syncService()
  }

  private fun syncService() {
    try {
      if (sessions.isEmpty()) Sa4cSessionService.stop(ctx) else Sa4cSessionService.start(ctx, sessions.size, wakeLock)
    } catch (e: Exception) {
      Log.w(TAG, "Could not update background service", e)
    }
  }

  // ---- extra keys -------------------------------------------------------------------------------

  private fun consumeMods(): Int {
    var mod = 0
    if (ctrlOn) mod = mod or KeyHandler.KEYMOD_CTRL
    if (altOn) mod = mod or KeyHandler.KEYMOD_ALT
    ctrlOn = false
    altOn = false
    if (shiftOn) mod = mod or KeyHandler.KEYMOD_SHIFT
    shiftOn = false
    return mod
  }

  /** Sends a special key (arrows, Esc, Tab, ...) honouring the Ctrl/Alt toggles. */
  fun sendKey(keyCode: Int) {
    val v = activeView ?: return
    v.handleKeyCode(keyCode, consumeMods())
  }

  /** Sends literal text; Ctrl/Alt toggles apply to the first character only. */
  fun sendText(text: String) {
    val v = activeView ?: return
    var i = 0
    @Suppress("NAME_SHADOWING")
    val text = if (shiftOn) text.replaceFirstChar { it.uppercaseChar() } else text
    shiftOn = false
    val modifiers = OneShotTerminalModifiers(ctrlOn, altOn)
    ctrlOn = false
    altOn = false
    while (i < text.length) {
      val cp = text.codePointAt(i)
      val (ctrl, alt) = modifiers.take()
      v.inputCodePoint(TerminalView.KEY_EVENT_SOURCE_VIRTUAL_KEYBOARD, cp, ctrl, alt)
      i += Character.charCount(cp)
    }
  }

  @JvmName("updateWakeLock") // the wakeLock property already owns the JVM name setWakeLock
  fun setWakeLock(on: Boolean) {
    wakeLock = on
    syncService()
  }

  /** Wake lock on + ask Android to stop battery-optimising this app (keeps shells alive in background). */
  fun keepAlive() {
    setWakeLock(true)
    try {
      val i =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      ctx.startActivity(i)
    } catch (e: Exception) {
      Log.w(TAG, "Battery optimisation request failed", e)
    }
  }

  fun requestStorage() {
    _storageRequests.tryEmit(Unit)
  }

  /** Called with the result of the storage permission dialog; creates links under ~/storage. */
  fun onStorageResult(granted: Boolean) {
    if (!granted) {
      notice = "Storage permission was denied. Phone storage will not appear under ~/storage. " +
        "You can allow it in Android Settings > Apps > SA4C > Permissions."
      return
    }
    viewModelScope.launch(Dispatchers.IO) {
      val dir = File(installer.homeDir, "storage").apply { mkdirs() }
      val links =
        mapOf(
          "shared" to Environment.getExternalStorageDirectory(),
          "downloads" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
          "dcim" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
          "pictures" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
          "music" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
          "movies" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
        )
      for ((name, target) in links) {
        try {
          val link = File(dir, name)
          link.delete()
          android.system.Os.symlink(target.absolutePath, link.path)
        } catch (_: Exception) {}
      }
    }
  }

  fun paste() {
    sessionClient.onPasteTextFromClipboard(activeSession)
  }

  fun changeFont(delta: Int) {
    val next = (fontSp + delta).coerceIn(8, 30)
    if (next == fontSp) return
    fontSp = next
    prefs.edit().putInt("font_sp", next).apply()
  }

  // ---- colour themes and shortcuts -----------------------------------------------------------

  val themes: List<String> by lazy {
    ctx.assets.list("colors").orEmpty().map { it.removeSuffix(".properties") }.sorted()
  }

  private fun loadTheme(name: String?) {
    val props = Properties()
    try {
      if (name != null) ctx.assets.open("colors/$name.properties").use { props.load(it) }
      TerminalColors.COLOR_SCHEME.updateWith(props) // empty = built-in colours
    } catch (e: Exception) {
      Log.w(TAG, "Bad colour theme $name", e)
    }
  }

  fun selectTheme(name: String?) {
    loadTheme(name)
    theme = name
    prefs.edit().putString("theme", name).apply()
    sessions.forEach { it.emulator?.mColors?.reset() }
    paneViews.values.forEach { it.invalidate() }
  }

  /** User scripts stored in ~/.shortcuts. */
  fun shortcuts(): List<String> =
    File(installer.homeDir, ".shortcuts").listFiles { f -> f.isFile }.orEmpty().map { it.name }.sorted()

  fun runShortcut(name: String) {
    val quoted = "'" + name.replace("'", "'\\''") + "'"
    // Executable scripts use their own #! line, others run with sh.
    runInNewTab("f=\"\$HOME/.shortcuts/\"$quoted; if [ -x \"\$f\" ]; then \"\$f\"; else sh \"\$f\"; fi")
  }

  // ---- Linux installer --------------------------------------------------------------------------

  /** Opens the distro in a new tab; installs it first when missing. */
  fun openOrInstall(distro: Distro, variant: KaliRootfsVariant? = null) {
    val matchingInstall = if (distro == Distro.KALI && variant != null) installer.isInstalled(distro, variant) else distro in installedDistros
    if (matchingInstall) {
      runInNewTab(distro.id)
      return
    }
    installLinux(distro, variant ?: installedKaliVariant())
  }

  private fun installedKaliVariant() =
    KaliRootfsVariant.values().firstOrNull { it.id == installer.installedRelease(Distro.KALI) } ?: KaliRootfsVariant.MINIMAL

  /** Opens [distro] if version [release] is installed, otherwise downloads and installs that version. */
  fun openRelease(distro: Distro, release: String) {
    if (distro == Distro.KALI) {
      openOrInstall(distro, KaliRootfsVariant.values().first { it.id == release })
      return
    }
    installer.chooseRelease(distro, release)
    if (distro in installedDistros && installer.installedRelease(distro) == release) runInNewTab(distro.id)
    else installLinux(distro)
  }

  fun installLinux(
    distro: Distro,
    variant: KaliRootfsVariant = installedKaliVariant(),
    openWhenDone: Boolean = false,
  ) {
    if (installJob?.isActive == true) return
    installingDistro = distro
    installingVariant = variant
    _installState.value = InstallState.Running("Starting", null)
    installJob =
      viewModelScope.launch(Dispatchers.IO) {
        val job = coroutineContext[Job]
        installer.install(distro, variant, { st -> _installState.value = st }, { job?.isActive != false })
        if (installer.isInstalled(distro) && distro !in installedDistros) installedDistros.add(distro)
        if (!installer.isInstalled(distro)) installedDistros.remove(distro)
        if (openWhenDone && installer.isInstalled(distro)) withContext(Dispatchers.Main) { openOrInstall(distro) }
      }
  }

  /** The distribution being removed right now, for the UI. */
  var removingDistro by mutableStateOf<Distro?>(null)
    private set

  /** Removes only the selected app-managed Linux rootfs; shared home data is preserved. */
  fun removeLinux(distro: Distro) {
    if (installJob?.isActive == true || removingDistro != null) return
    removingDistro = distro
    viewModelScope.launch(Dispatchers.IO) {
      val root = installer.rootfsDir(distro)
      // Not File.deleteRecursively(): it walks through symbolic links and could delete files that a
      // link inside the distribution points to. rm removes the link itself.
      runCatching {
        ProcessBuilder("/system/bin/find", root.path, "-type", "d", "-exec", "chmod", "u+rwx", "{}", "+").start().waitFor()
        ProcessBuilder("/system/bin/rm", "-rf", root.path).start().waitFor()
      }.onFailure { Log.w(TAG, "Could not remove ${distro.id}", it) }
      withContext(Dispatchers.Main) {
        if (!root.exists()) installedDistros.remove(distro) else notice = "${distro.title} could not be removed completely."
        removingDistro = null
      }
    }
  }

  fun cancelInstall() {
    installJob?.cancel()
    _installState.value = InstallState.Idle
  }

  fun dismissInstallMessage() {
    if (_installState.value !is InstallState.Running) _installState.value = InstallState.Idle
  }

  /** Really quits: closes every shell, stops the background service and ends the app process. */
  fun exitApp() {
    isClearing = true
    sessions.toList().forEach { it.finishIfRunning() }
    try {
      Sa4cSessionService.stop(ctx)
    } catch (_: Exception) {}
    android.os.Process.killProcess(android.os.Process.myPid())
  }

  override fun onCleared() {
    isClearing = true
    installJob?.cancel()
    apiBridge?.stop()
    sessions.toList().forEach { it.finishIfRunning() }
    try {
      Sa4cSessionService.stop(ctx)
    } catch (_: Exception) {}
    super.onCleared()
  }

  // ---- clients ----------------------------------------------------------------------------------

  val sessionClient =
    object : TerminalSessionClient {
      override fun onTextChanged(changedSession: TerminalSession) {
        val v = paneViews[changedSession]
        if (v != null && v.currentSession === changedSession) v.onScreenUpdated()
      }

      override fun onTitleChanged(changedSession: TerminalSession) {
        if (changedSession.title == "sa4c:menu") menuRequest++
        titleTick++
      }

      override fun onSessionFinished(finishedSession: TerminalSession) {
        removeSession(finishedSession)
      }

      override fun onCopyTextToClipboard(session: TerminalSession, text: String?) {
        if (text.isNullOrEmpty()) return
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("SA4C", text))
      }

      override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
        if (!text.isNullOrEmpty()) (session ?: activeSession)?.emulator?.paste(text)
      }

      override fun onBell(session: TerminalSession) {
        activeView?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
      }

      override fun onColorsChanged(session: TerminalSession) {
        paneViews[session]?.onScreenUpdated()
      }

      override fun onTerminalCursorStateChange(state: Boolean) {
        paneViews.values.forEach { it.invalidate() }
      }

      override fun setTerminalShellPid(session: TerminalSession, pid: Int) {}

      override fun getTerminalCursorStyle(): Int? = TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE

      override fun logError(tag: String?, message: String?) { Log.e(tag ?: TAG, message ?: "") }
      override fun logWarn(tag: String?, message: String?) { Log.w(tag ?: TAG, message ?: "") }
      override fun logInfo(tag: String?, message: String?) { Log.i(tag ?: TAG, message ?: "") }
      override fun logDebug(tag: String?, message: String?) {}
      override fun logVerbose(tag: String?, message: String?) {}
      override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) { Log.e(tag ?: TAG, message ?: "", e) }
      override fun logStackTrace(tag: String?, e: Exception?) { Log.e(tag ?: TAG, "", e) }
      override fun hasLogLevelDebug(): Boolean = false
      override fun hasLogLevelVerbose(): Boolean = false
    }

  val viewClient =
    object : TerminalViewClient {
      override fun onScale(scale: Float): Float {
        if (scale < 0.9f || scale > 1.1f) {
          changeFont(if (scale > 1f) 1 else -1)
          return 1.0f
        }
        return scale
      }

      override fun onSingleTapUp(e: MotionEvent) {
        val v = activeView ?: return
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
      }

      override fun shouldBackButtonBeMappedToEscape(): Boolean = false
      override fun shouldEnforceCharBasedInput(): Boolean = false
      override fun shouldUseCtrlSpaceWorkaround(): Boolean = false
      override fun isTerminalViewSelected(): Boolean = true
      override fun copyModeChanged(copyMode: Boolean) {}
      override fun onKeyDown(keyCode: Int, e: KeyEvent?, session: TerminalSession?): Boolean = false
      override fun onKeyUp(keyCode: Int, e: KeyEvent?): Boolean = false
      override fun onLongPress(event: MotionEvent?): Boolean = false

      override fun readControlKey(): Boolean = ctrlOn.also { if (it) ctrlOn = false }
      override fun readAltKey(): Boolean = altOn.also { if (it) altOn = false }
      override fun readShiftKey(): Boolean = shiftOn.also { if (it) shiftOn = false }
      override fun readFnKey(): Boolean = false

      override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?): Boolean {
        // Ctrl+L: clear here too, in case the program cannot. ^L is still sent, so the shell redraws its prompt.
        val emulator = session?.emulator
        if (ctrlDown && (codePoint == 'l'.code || codePoint == 'L'.code) && emulator != null && !emulator.isAlternateBufferActive) {
          val clear = "\u001b[H\u001b[2J\u001b[3J".toByteArray()
          emulator.append(clear, clear.size)
          activeView?.onScreenUpdated()
        }
        return false
      }
      override fun onEmulatorSet() {}

      override fun logError(tag: String?, message: String?) { Log.e(tag ?: TAG, message ?: "") }
      override fun logWarn(tag: String?, message: String?) { Log.w(tag ?: TAG, message ?: "") }
      override fun logInfo(tag: String?, message: String?) { Log.i(tag ?: TAG, message ?: "") }
      override fun logDebug(tag: String?, message: String?) {}
      override fun logVerbose(tag: String?, message: String?) {}
      override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) { Log.e(tag ?: TAG, message ?: "", e) }
      override fun logStackTrace(tag: String?, e: Exception?) { Log.e(tag ?: TAG, "", e) }
    }

  companion object {
    private var bannerReset = false // per app process
    private const val TAG = "SA4C-Shell"
    private const val MAX_SPLIT_COLUMNS = 3
    private const val BANNER_HOOK = "[ -f ~/.sa4c/banner.sh ] && . ~/.sa4c/banner.sh\n"
    private const val BASHRC_HOOK =
      "if [ -n \"\$BASH_VERSION\" ] && [ -z \"\$SA4C_RC\" ] && [ -f ~/.bashrc ]; then SA4C_RC=1; . ~/.bashrc; unset SA4C_RC; fi\n"
    /** zsh cannot source a bash rc file safely, so only its one-line aliases are taken over. */
    private const val ZSH_ALIAS_HOOK =
      "eval \"\$(cat ~/.bashrc ~/.bash_aliases 2>/dev/null | grep -E '^[[:space:]]*alias ')\"\n"
    /**
     * Matches the "Description: SA4C <cmd> (<sector>)" lines the suite's packages publish
     * (the same lines Sa4cGuide.kt's readTools() parses) against the typed word, so a known
     * but not-yet-installed command tells you what to run instead of just "not found".
     */
    private const val NOT_FOUND_HOOK =
      "command_not_found_handle() {\n" +
        "  local cmd=\"\$1\" pkg=\"\"\n" +
        "  if [ -n \"\$PREFIX\" ] && [ -d \"\$PREFIX/var/lib/apt/lists\" ]; then\n" +
        "    pkg=\$(awk -v c=\"\$cmd\" '/^Package: /{p=\$2} /^Description: SA4C /{if (\$3==c) {print p; exit}}' \"\$PREFIX\"/var/lib/apt/lists/*Packages 2>/dev/null)\n" +
        "  fi\n" +
        "  if [ -n \"\$pkg\" ]; then\n" +
        "    echo \"bash: \$cmd: command not found - install it first: sa install \$pkg\" >&2\n" +
        "    echo \"bash: \$cmd: পাওয়া যায়নি, আগে ইনস্টল করুন: sa install \$pkg\" >&2\n" +
        "  else\n" +
        "    echo \"bash: \$cmd: command not found\" >&2\n" +
        "  fi\n" +
        "  return 127\n" +
        "}\n"
  }
}
