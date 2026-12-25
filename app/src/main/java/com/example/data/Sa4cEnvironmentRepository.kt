package com.example.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.provider.DocumentsContract
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.DeviceTelemetry
import com.example.model.OsEnvironmentType
import com.example.model.PackageManagerType
import com.example.model.TerminalLineKind
import com.example.model.WorkspaceFile
import com.example.terminal.BuiltInCliTools
import com.example.terminal.PosixAndGitTools
import com.example.terminal.RootBridge
import com.example.terminal.Sa4cApiTools
import com.example.terminal.Sa4cScriptEngine
import com.example.terminal.SftpClient
import com.example.terminal.Ssh2Client
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.sa4cDataStore by preferencesDataStore(name = "sa4c_terminal_prefs")

class PersistentShellSession(
  private val homeDir: File,
  private val prefixDir: File,
  private val binDir: File,
  private val cacheDir: File,
  env: OsEnvironmentType,
) {
  private var process: Process? = null
  private var reader: BufferedReader? = null

  private fun isProcAlive(proc: Process?): Boolean {
    if (proc == null) return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      proc.isAlive
    } else {
      try {
        proc.exitValue()
        false
      } catch (_: IllegalThreadStateException) {
        true
      }
    }
  }

  private fun terminateProc(proc: Process?) {
    if (proc == null) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      proc.destroyForcibly()
    } else {
      proc.destroy()
    }
  }

  @Synchronized
  private fun ensureStarted(env: OsEnvironmentType) {
    if (isProcAlive(process)) return
    val pb = ProcessBuilder("/system/bin/sh")
    pb.directory(homeDir)
    pb.redirectErrorStream(true)
    val envMap = pb.environment()
    envMap["HOME"] = homeDir.absolutePath
    envMap["PREFIX"] = prefixDir.absolutePath
    envMap["TMPDIR"] = cacheDir.absolutePath
    envMap["TERM"] = "xterm-256color"
    envMap["USER"] = env.promptUser
    envMap["SA4C_ENV"] = env.shortName
    envMap["PATH"] = "${binDir.absolutePath}:/system/bin:/system/xbin:/vendor/bin"

    val proc = pb.start()
    process = proc
    reader = BufferedReader(InputStreamReader(proc.inputStream))
    val bashrc = File(homeDir, ".bashrc")
    if (bashrc.exists()) {
      proc.outputStream.write(". \"${bashrc.absolutePath}\" >/dev/null 2>&1\n".toByteArray())
      proc.outputStream.flush()
    }
  }

  fun runCommandStreaming(
    command: String,
    env: OsEnvironmentType,
    onLine: (String) -> Unit,
  ): Int {
    ensureStarted(env)
    val proc = process ?: return 1
    val out = proc.outputStream
    val rdr = reader ?: return 1
    val marker = "__SA4C_END_${UUID.randomUUID().toString().replace("-", "")}__"
    val wrapped = "$command\necho \"$marker:$?\"\n"
    out.write(wrapped.toByteArray())
    out.flush()

    while (true) {
      val line = rdr.readLine() ?: break
      if (line.startsWith("$marker:")) {
        return line.substringAfter("$marker:").trim().toIntOrNull() ?: 0
      }
      onLine(line)
    }
    return 0
  }

  fun sendRawInput(line: String) {
    process?.takeIf { isProcAlive(it) }?.let {
      it.outputStream.write("$line\n".toByteArray())
      it.outputStream.flush()
    }
  }

  fun interrupt() {
    terminateProc(process)
    process = null
    reader = null
  }
}

data class SafEntry(
  val name: String,
  val documentId: String,
  val mimeType: String,
  val isDirectory: Boolean,
  val sizeBytes: Long,
)

class Sa4cEnvironmentRepository(private val context: Context) {

  companion object {
    private val KEY_INSTALLED_PACKAGES = stringSetPreferencesKey("installed_packages")
    private val KEY_INSTALLED_SYSTEMS = stringSetPreferencesKey("installed_systems")
    private val KEY_RUNNING_SYSTEMS = stringSetPreferencesKey("running_systems")
    private val KEY_DARK_THEME = booleanPreferencesKey("dark_theme")
    private val KEY_SHOW_EXTRA_KEYS = booleanPreferencesKey("show_extra_keys")
    private val KEY_FONT_SIZE = floatPreferencesKey("terminal_font_size")
    private val KEY_BG_SERVICE = booleanPreferencesKey("bg_service_enabled")
    private val KEY_SAF_TREE_URI = stringPreferencesKey("saf_tree_uri")
  }

  val prefixDir: File = File(context.filesDir, "sim-usr") // never the native Termux prefix
  val binDir: File = File(prefixDir, "bin")
  val modulesDir: File = File(prefixDir, "lib/sa4c_modules")
  val pkgDbDir: File = File(prefixDir, "var/lib/pkg")
  val homeDir: File = File(context.filesDir, "home")
  val sharedDir: File = File(homeDir, "shared")
  val distrosDir: File = File(context.filesDir, "distros")
  val vmsDir: File = File(context.filesDir, "vms")

  private val shellDaemons = ConcurrentHashMap<String, PersistentShellSession>()
  private val sessionEnvVars = ConcurrentHashMap<String, String>(
    mapOf(
      "TERM" to "xterm-256color",
      "SHELL" to "/system/bin/sh",
      "LANG" to "en_US.UTF-8",
      "SA4C_VERSION" to "1.0.0",
    )
  )

  val installedPackageIdsFlow: Flow<Set<String>> =
    context.sa4cDataStore.data.map { prefs ->
      prefs[KEY_INSTALLED_PACKAGES]
        ?: Sa4cCatalog.packages.filter { it.isPreinstalled }.map { it.id }.toSet()
    }

  val installedSystemIdsFlow: Flow<Set<String>> =
    context.sa4cDataStore.data.map { prefs ->
      prefs[KEY_INSTALLED_SYSTEMS]
        ?: Sa4cCatalog.systems.filter { it.isInstalled }.map { it.id }.toSet()
    }

  val runningSystemIdsFlow: Flow<Set<String>> =
    context.sa4cDataStore.data.map { prefs -> prefs[KEY_RUNNING_SYSTEMS] ?: emptySet() }

  val darkThemeFlow: Flow<Boolean> =
    context.sa4cDataStore.data.map { prefs -> prefs[KEY_DARK_THEME] ?: true }

  val showExtraKeysFlow: Flow<Boolean> =
    context.sa4cDataStore.data.map { prefs -> prefs[KEY_SHOW_EXTRA_KEYS] ?: true }

  val fontSizeFlow: Flow<Float> =
    context.sa4cDataStore.data.map { prefs -> prefs[KEY_FONT_SIZE] ?: 13f }

  val backgroundServiceFlow: Flow<Boolean> =
    context.sa4cDataStore.data.map { prefs -> prefs[KEY_BG_SERVICE] ?: false }

  val safTreeUriFlow: Flow<String?> =
    context.sa4cDataStore.data.map { prefs -> prefs[KEY_SAF_TREE_URI] }

  fun getOrCreateShellDaemon(sessionId: String, env: OsEnvironmentType): PersistentShellSession =
    shellDaemons.getOrPut(sessionId) {
      PersistentShellSession(homeDir, prefixDir, binDir, context.cacheDir, env)
    }

  fun closeShellDaemon(sessionId: String) {
    shellDaemons.remove(sessionId)?.interrupt()
  }

  suspend fun bootstrapFilesystem() =
    withContext(Dispatchers.IO) {
      listOf(
          binDir,
          File(prefixDir, "etc"),
          File(prefixDir, "lib"),
          modulesDir,
          pkgDbDir,
          homeDir,
          sharedDir,
          File(homeDir, ".sa4c"),
          File(homeDir, "projects"),
          File(homeDir, "scripts"),
          distrosDir,
          vmsDir,
        )
        .forEach { if (!it.exists()) it.mkdirs() }

      val bashrc = File(homeDir, ".bashrc")
      if (!bashrc.exists()) {
        bashrc.writeText(
          """
          export TERM="xterm-256color"
          export SA4C_VERSION="1.0.0"
          alias ll="ls -la"
          """.trimIndent()
        )
      }
      // The real terminal's login shell also reads ~/.bashrc. Older versions exported the
      // simulator's PATH there, which hid apt, sa and every other command: remove those lines.
      if (bashrc.exists() && "sim-usr" in bashrc.readText()) {
        bashrc.writeText(
          bashrc.readLines()
            .filterNot { (it.startsWith("export PREFIX=") || it.startsWith("export PATH=")) && "sim-usr" in it }
            .joinToString("\n", postfix = "\n")
        )
      }

      val helloPy = File(homeDir, "projects/hello_sa4c.py")
      if (!helloPy.exists()) {
        helloPy.writeText(
          """
          arch = platform.machine()
          print("SA4C-TERMINAL Python Runtime Ready on", arch)
          for i in range(3):
              print(f"Task #{i+1} initialized")
          """.trimIndent()
        )
      }

      val helloC = File(homeDir, "projects/hello.c")
      if (!helloC.exists()) {
        helloC.writeText(
          """
          #include <stdio.h>
          int main() {
              printf("SA4C C Toolchain Ready!\n");
              return 0;
          }
          """.trimIndent()
        )
      }

      val sampleJson = File(homeDir, "projects/config.json")
      if (!sampleJson.exists()) {
        sampleJson.writeText("""{"terminal":"SA4C-TERMINAL","managers":12,"distros":["kali","ubuntu","arch","win11"]}""")
      }

      val kaliScript = File(homeDir, "scripts/kali_recon.sh")
      if (!kaliScript.exists()) {
        kaliScript.writeText(
          """
          #!/system/bin/sh
          echo "[SA4C] Starting Kali NetHunter workspace check..."
          uname -a
          id
          echo "Workspace home: ${'$'}HOME"
          """.trimIndent()
        )
      }
    }

  suspend fun saveSafTreeUri(uri: Uri) {
    try {
      context.contentResolver.takePersistableUriPermission(
        uri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
      )
    } catch (_: Exception) {
    }
    context.sa4cDataStore.edit { it[KEY_SAF_TREE_URI] = uri.toString() }
  }

  suspend fun listSafEntries(treeUriStr: String): List<SafEntry> =
    withContext(Dispatchers.IO) {
      val treeUri = Uri.parse(treeUriStr)
      val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
      val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
      val entries = mutableListOf<SafEntry>()
      val projection =
        arrayOf(
          DocumentsContract.Document.COLUMN_DOCUMENT_ID,
          DocumentsContract.Document.COLUMN_DISPLAY_NAME,
          DocumentsContract.Document.COLUMN_MIME_TYPE,
          DocumentsContract.Document.COLUMN_SIZE,
        )
      context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
        while (cursor.moveToNext()) {
          val docId = cursor.getString(0) ?: continue
          val name = cursor.getString(1) ?: "item"
          val mime = cursor.getString(2) ?: ""
          val size = if (cursor.isNull(3)) 0L else cursor.getLong(3)
          entries.add(
            SafEntry(
              name = name,
              documentId = docId,
              mimeType = mime,
              isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
              sizeBytes = size,
            )
          )
        }
      }
      entries.sortedWith(compareBy<SafEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
    }

  suspend fun importSafFileToShared(treeUriStr: String, entry: SafEntry): String =
    withContext(Dispatchers.IO) {
      val treeUri = Uri.parse(treeUriStr)
      val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, entry.documentId)
      val dest = SafImportPathPolicy.destination(sharedDir, entry.name)
      val input = context.contentResolver.openInputStream(docUri)
        ?: throw IOException("Unable to open the selected SAF document for import.")
      input.use { SafImportFileWriter.copy(it, dest) }
      "~/shared/${dest.name}"
    }

  suspend fun exportWorkspaceFileToSaf(treeUriStr: String, relativePath: String): Boolean =
    withContext(Dispatchers.IO) {
      val src = SafExportPathPolicy.source(homeDir, relativePath)
        ?: return@withContext false
      val treeUri = Uri.parse(treeUriStr)
      val parentDocUri =
        DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
      val createdUri =
        DocumentsContract.createDocument(
          context.contentResolver,
          parentDocUri,
          "application/octet-stream",
          src.name,
        ) ?: return@withContext false
      SafExportFileWriter.copy(
        src,
        { context.contentResolver.openOutputStream(createdUri) },
        { DocumentsContract.deleteDocument(context.contentResolver, createdUri) },
      )
    }

  suspend fun setPackageInstalled(packageId: String, installed: Boolean) {
    val pkg = Sa4cCatalog.packages.find { it.id == packageId }
    withContext(Dispatchers.IO) {
      if (pkg != null) {
        val manifest = File(pkgDbDir, "${pkg.manager.id}_${pkg.name}.pkg")
        val binStub = File(binDir, pkg.binaryName)
        if (installed) {
          manifest.writeText("name=${pkg.name}\nversion=${pkg.version}\nmanager=${pkg.manager.id}\n")
          binStub.writeText("#!/system/bin/sh\necho \"[SA4C] ${pkg.binaryName} (${pkg.version}) via ${pkg.manager.displayName}\"\n")
          binStub.setExecutable(true)
        } else {
          manifest.delete()
          binStub.delete()
        }
      }
    }
    context.sa4cDataStore.edit { prefs ->
      val current =
        (prefs[KEY_INSTALLED_PACKAGES]
            ?: Sa4cCatalog.packages.filter { it.isPreinstalled }.map { it.id }.toSet())
          .toMutableSet()
      if (installed) current.add(packageId) else current.remove(packageId)
      prefs[KEY_INSTALLED_PACKAGES] = current
    }
  }

  suspend fun setSystemInstalled(systemId: String, installed: Boolean) {
    val sys = Sa4cCatalog.systems.find { it.id == systemId }
    withContext(Dispatchers.IO) {
      if (sys != null) {
        val targetDir =
          if (sys.envType.id.startsWith("win") || sys.envType == OsEnvironmentType.WINE_BOX64) {
            File(vmsDir, sys.id)
          } else {
            File(distrosDir, sys.id)
          }
        if (installed) {
          targetDir.mkdirs()
          File(targetDir, "profile.conf").writeText(
            "id=${sys.id}\nname=${sys.name}\narch=${sys.architecture}\nram=${sys.ramMb}\ncores=${sys.cpuCores}\ndisplay=${sys.displayBackend}\n"
          )
        } else {
          targetDir.deleteRecursively()
        }
      }
    }
    context.sa4cDataStore.edit { prefs ->
      val current =
        (prefs[KEY_INSTALLED_SYSTEMS]
            ?: Sa4cCatalog.systems.filter { it.isInstalled }.map { it.id }.toSet())
          .toMutableSet()
      if (installed) current.add(systemId) else current.remove(systemId)
      prefs[KEY_INSTALLED_SYSTEMS] = current
      if (!installed) {
        val running = (prefs[KEY_RUNNING_SYSTEMS] ?: emptySet()).toMutableSet()
        running.remove(systemId)
        prefs[KEY_RUNNING_SYSTEMS] = running
      }
    }
  }

  suspend fun setSystemRunning(systemId: String, running: Boolean) {
    context.sa4cDataStore.edit { prefs ->
      val current = (prefs[KEY_RUNNING_SYSTEMS] ?: emptySet()).toMutableSet()
      if (running) current.add(systemId) else current.remove(systemId)
      prefs[KEY_RUNNING_SYSTEMS] = current
    }
  }

  suspend fun setDarkTheme(enabled: Boolean) {
    context.sa4cDataStore.edit { it[KEY_DARK_THEME] = enabled }
  }

  suspend fun setShowExtraKeys(enabled: Boolean) {
    context.sa4cDataStore.edit { it[KEY_SHOW_EXTRA_KEYS] = enabled }
  }

  suspend fun setFontSize(sizeSp: Float) {
    context.sa4cDataStore.edit { it[KEY_FONT_SIZE] = sizeSp.coerceIn(10f, 22f) }
  }

  suspend fun setBackgroundServiceEnabled(enabled: Boolean) {
    context.sa4cDataStore.edit { it[KEY_BG_SERVICE] = enabled }
  }

  fun listWorkspaceFiles(relativeSubPath: String = ""): List<WorkspaceFile> {
    val target =
      if (relativeSubPath.isBlank()) homeDir else File(homeDir, relativeSubPath).canonicalFile
    if (!CanonicalPathPolicy.isWithin(homeDir, target) || !target.exists()) {
      return emptyList()
    }
    return (target.listFiles() ?: emptyArray())
      .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
      .map { file ->
        val rel = file.canonicalPath.removePrefix(homeDir.canonicalPath).trimStart('/')
        WorkspaceFile(
          name = file.name,
          relativePath = rel,
          isDirectory = file.isDirectory,
          sizeBytes = if (file.isDirectory) (file.listFiles()?.size?.toLong() ?: 0L) else file.length(),
          lastModified = file.lastModified(),
        )
      }
  }

  fun readWorkspaceFile(relativePath: String): String {
    val base = if (relativePath.startsWith("rootfs/")) context.filesDir else homeDir
    val file = File(base, relativePath).canonicalFile
    if (!CanonicalPathPolicy.isWithin(base, file) || !file.exists() || file.isDirectory) {
      return ""
    }
    return file.readText()
  }

  fun writeWorkspaceFile(relativePath: String, content: String): Boolean {
    val base = if (relativePath.startsWith("rootfs/")) context.filesDir else homeDir
    val file = File(base, relativePath).canonicalFile
    if (!CanonicalPathPolicy.isWithin(base, file)) return false
    file.parentFile?.mkdirs()
    file.writeText(content)
    return true
  }

  fun createWorkspaceFolder(relativePath: String): Boolean {
    val dir = File(homeDir, relativePath).canonicalFile
    if (!CanonicalPathPolicy.isWithin(homeDir, dir)) return false
    return dir.mkdirs()
  }

  fun deleteWorkspaceEntry(relativePath: String): Boolean {
    val target = File(homeDir, relativePath).canonicalFile
    if (!CanonicalPathPolicy.isWithin(homeDir, target) || target == homeDir) return false
    return target.deleteRecursively()
  }

  fun resolveWorkspaceRelativePath(
    workingDir: String,
    fileName: String,
    env: OsEnvironmentType = OsEnvironmentType.SA4C_NATIVE,
  ): String {
    val dir = resolveDir(workingDir, env)
    val target = File(dir, fileName).canonicalFile
    val homeCanon = homeDir.canonicalFile
    val filesCanon = context.filesDir.canonicalFile
    return when {
      CanonicalPathPolicy.isWithin(homeCanon, target) -> target.path.removePrefix(homeCanon.path).trimStart('/')
      CanonicalPathPolicy.isWithin(filesCanon, target) -> target.path.removePrefix(filesCanon.path).trimStart('/')
      else -> fileName.trimStart('/')
    }
  }

  fun getDeviceTelemetry(): DeviceTelemetry {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val memInfo = ActivityManager.MemoryInfo()
    am.getMemoryInfo(memInfo)

    val stat = StatFs(context.filesDir.absolutePath)
    val availGb = stat.availableBytes / (1024.0 * 1024.0 * 1024.0)
    val totalGb = stat.totalBytes / (1024.0 * 1024.0 * 1024.0)

    return DeviceTelemetry(
      cpuArch = Build.SUPPORTED_ABIS?.firstOrNull() ?: "arm64-v8a",
      cores = Runtime.getRuntime().availableProcessors(),
      totalRamMb = memInfo.totalMem / (1024L * 1024L),
      availRamMb = memInfo.availMem / (1024L * 1024L),
      freeStorageGb = availGb,
      totalStorageGb = totalGb,
      androidVersion = Build.VERSION.RELEASE ?: "14",
      apiLevel = Build.VERSION.SDK_INT,
      kernelVersion = System.getProperty("os.version") ?: "Linux",
      isRooted = RootBridge.isDeviceRooted(),
    )
  }

  suspend fun probeVncEndpoint(host: String, port: Int): String =
    withContext(Dispatchers.IO) {
      try {
        Socket().use { sock ->
          sock.soTimeout = 1500
          sock.connect(InetSocketAddress(host, port), 1500)
          val bytes = ByteArray(12)
          val read = sock.getInputStream().read(bytes)
          if (read > 0) "RFB Connected: ${String(bytes, 0, read).trim()}"
          else "TCP Connected on $host:$port"
        }
      } catch (e: Exception) {
        "Local Desktop Bridge Ready ($host:$port standby — ${e.javaClass.simpleName})"
      }
    }

  sealed class CommandResult {
    data class Immediate(
      val outputLines: List<Pair<String, TerminalLineKind>>,
      val newWorkingDir: String? = null,
      val switchEnvironment: OsEnvironmentType? = null,
      val clearScreen: Boolean = false,
      val openNanoPath: String? = null,
      val openHtop: Boolean = false,
      val openDesktop: Boolean = false,
      val toggleSplitPane: Boolean = false,
      val openPagerTitle: String? = null,
      val openPagerLines: List<String>? = null,
    ) : CommandResult()

    data class PersistentShell(val command: String) : CommandResult()

    data class TcpStream(val host: String, val port: Int, val socket: Socket) : CommandResult()

    data class SshStream(
      val host: String,
      val port: Int,
      val username: String,
      val client: Ssh2Client,
    ) : CommandResult()
  }

  suspend fun executeCommand(
    rawCommand: String,
    currentEnv: OsEnvironmentType,
    currentWorkingDir: String,
  ): CommandResult =
    withContext(Dispatchers.IO) {
      val trimmed = rawCommand.trim()
      if (trimmed.isEmpty()) return@withContext CommandResult.Immediate(emptyList())

      // Support command chaining (&&, ;) and pipelines (|) / redirection (>, >>) outside quotes
      val chains = splitTopLevelOperators(trimmed, listOf("&&", ";"))
      if (chains.size > 1 || hasTopLevelPipeOrRedirect(trimmed)) {
        return@withContext executeChainedOrPiped(chains, currentEnv, currentWorkingDir)
      }

      executeSingleSegment(trimmed, currentEnv, currentWorkingDir, stdinLines = null)
    }

  private suspend fun executeChainedOrPiped(
    segments: List<String>,
    initialEnv: OsEnvironmentType,
    initialWorkingDir: String,
  ): CommandResult {
    val combinedOut = mutableListOf<Pair<String, TerminalLineKind>>()
    var curEnv = initialEnv
    var curDir = initialWorkingDir
    var openNanoPath: String? = null
    var openHtop = false
    var openDesktop = false
    var toggleSplitPane = false
    var clearScreen = false
    var openPagerTitle: String? = null
    var openPagerLines: List<String>? = null

    for (seg in segments) {
      val trimmedSeg = seg.trim()
      if (trimmedSeg.isEmpty()) continue
      val (cmdPart, redirectAppend, redirectFile) = extractTopLevelRedirect(trimmedSeg)
      val pipeStages = splitTopLevelOperators(cmdPart, listOf("|"))

      var pipeLines: List<String>? = null
      var stageResults = emptyList<Pair<String, TerminalLineKind>>()
      for ((idx, stageRaw) in pipeStages.withIndex()) {
        val stageResult =
          executeSingleSegment(
            rawCommand = stageRaw.trim(),
            currentEnv = curEnv,
            currentWorkingDir = curDir,
            stdinLines = if (idx == 0) null else pipeLines,
          )
        when (stageResult) {
          is CommandResult.Immediate -> {
            if (stageResult.clearScreen) clearScreen = true
            if (stageResult.newWorkingDir != null) curDir = stageResult.newWorkingDir
            if (stageResult.switchEnvironment != null) curEnv = stageResult.switchEnvironment
            if (stageResult.openNanoPath != null) openNanoPath = stageResult.openNanoPath
            if (stageResult.openHtop) openHtop = true
            if (stageResult.openDesktop) openDesktop = true
            if (stageResult.toggleSplitPane) toggleSplitPane = true
            if (stageResult.openPagerTitle != null && stageResult.openPagerLines != null) {
              openPagerTitle = stageResult.openPagerTitle
              openPagerLines = stageResult.openPagerLines
            }
            stageResults = stageResult.outputLines
            pipeLines = stageResult.outputLines.map { it.first }
          }
          is CommandResult.PersistentShell -> {
            val captured = runOneShotShell(stageResult.command, resolveDir(curDir, curEnv), pipeLines)
            stageResults = captured
            pipeLines = captured.map { it.first }
          }
          is CommandResult.TcpStream, is CommandResult.SshStream -> {
            return stageResult
          }
        }
      }

      if (redirectFile != null) {
        val outFile = File(resolveDir(curDir, curEnv), redirectFile)
        outFile.parentFile?.mkdirs()
        val text = (pipeLines ?: emptyList()).joinToString("\n") + if ((pipeLines ?: emptyList()).isNotEmpty()) "\n" else ""
        if (redirectAppend) outFile.appendText(text) else outFile.writeText(text)
      } else {
        combinedOut.addAll(stageResults)
      }
    }

    return CommandResult.Immediate(
      outputLines = combinedOut,
      newWorkingDir = curDir.takeIf { it != initialWorkingDir },
      switchEnvironment = curEnv.takeIf { it != initialEnv },
      clearScreen = clearScreen,
      openNanoPath = openNanoPath,
      openHtop = openHtop,
      openDesktop = openDesktop,
      toggleSplitPane = toggleSplitPane,
      openPagerTitle = openPagerTitle,
      openPagerLines = openPagerLines,
    )
  }

  private fun runOneShotShell(
    command: String,
    workDir: File,
    stdinLines: List<String>?,
  ): List<Pair<String, TerminalLineKind>> {
    return try {
      val environment = buildMap {
        put("HOME", homeDir.absolutePath)
        put("PREFIX", prefixDir.absolutePath)
        put("PATH", "${binDir.absolutePath}:/system/bin:/system/xbin:/vendor/bin")
        putAll(sessionEnvVars)
      }
      val stdin = stdinLines?.let { (it.joinToString("\n") + "\n").toByteArray() }
      val result = OneShotShellProcessRunner.run(
        command = listOf("/system/bin/sh", "-c", command),
        workDir = workDir,
        environment = environment,
        stdin = stdin,
      )
      buildList {
        addAll(result.output.lineSequence().filter { it.isNotEmpty() }.map { it to TerminalLineKind.OUTPUT })
        if (result.outputTruncated) {
          add("sh warning: output truncated at ${OneShotShellProcessRunner.DEFAULT_MAX_OUTPUT_BYTES} bytes." to TerminalLineKind.ERROR)
        }
        if (result.timedOut) {
          add("sh error: command timed out after ${OneShotShellProcessRunner.DEFAULT_TIMEOUT_MILLIS} ms." to TerminalLineKind.ERROR)
        }
      }
    } catch (e: Exception) {
      listOf("sh error: ${e.message}" to TerminalLineKind.ERROR)
    }
  }

  private suspend fun executeSingleSegment(
    rawCommand: String,
    currentEnv: OsEnvironmentType,
    currentWorkingDir: String,
    stdinLines: List<String>?,
  ): CommandResult {
      val trimmed = rawCommand.trim()
      if (trimmed.isEmpty()) return CommandResult.Immediate(emptyList())

      val tokens = splitArgs(trimmed)
      val cmd = tokens.firstOrNull()?.lowercase() ?: return CommandResult.Immediate(emptyList())
      val args = tokens.drop(1)
      val workDir = resolveDir(currentWorkingDir, currentEnv)

      if (currentEnv.id.startsWith("win")) {
        val winOut = handleWindowsShellBuiltins(cmd, args, workDir, currentEnv)
        if (winOut != null) return winOut
      }

      when (cmd) {
        "clear", "cls" -> return CommandResult.Immediate(emptyList(), clearScreen = true)
        "help", "?" -> return CommandResult.Immediate(buildHelpLines(currentEnv))
        "neofetch", "fastfetch" -> return CommandResult.Immediate(buildNeofetch(currentEnv))
        "sysinfo" -> return CommandResult.Immediate(buildSysinfo())
        "whoami" ->
          return CommandResult.Immediate(listOf(currentEnv.promptUser to TerminalLineKind.SUCCESS))
        "echo" ->
          return CommandResult.Immediate(listOf(args.joinToString(" ") to TerminalLineKind.OUTPUT))
        "cat" -> {
          val fileArg = args.firstOrNull()
          return if (fileArg != null) {
            val target = File(workDir, fileArg)
            if (!target.exists() || target.isDirectory) {
              CommandResult.Immediate(listOf("cat: $fileArg: No such file" to TerminalLineKind.ERROR))
            } else {
              CommandResult.Immediate(target.readLines().map { it to TerminalLineKind.OUTPUT })
            }
          } else if (stdinLines != null) {
            CommandResult.Immediate(stdinLines.map { it to TerminalLineKind.OUTPUT })
          } else {
            CommandResult.Immediate(listOf("Usage: cat <file>" to TerminalLineKind.INFO))
          }
        }
        "env", "printenv" ->
          return CommandResult.Immediate(
            sessionEnvVars.entries.sortedBy { it.key }.map { (k, v) -> "$k=$v" to TerminalLineKind.OUTPUT }
          )
        "export" -> {
          val assign = args.joinToString(" ")
          if (assign.contains("=")) {
            val k = assign.substringBefore("=").trim()
            val v = assign.substringAfter("=").trim().trim('"', '\'')
            if (k.isNotEmpty()) sessionEnvVars[k] = v
            return CommandResult.Immediate(listOf("export $k=$v" to TerminalLineKind.SUCCESS))
          }
          return CommandResult.Immediate(listOf("Usage: export KEY=VALUE" to TerminalLineKind.INFO))
        }
        "which" -> {
          val target = args.firstOrNull() ?: return CommandResult.Immediate(listOf("Usage: which <command>" to TerminalLineKind.INFO))
          val builtIns = setOf(
            "pkg", "pip", "npm", "bun", "cargo", "go", "gem", "composer", "pacman", "apk", "dnf", "brew",
            "python3", "node", "gcc", "clang", "ssh", "curl", "nmap", "dig", "whois", "john", "git", "tar",
            "grep", "sed", "find", "head", "tail", "wc", "ping", "sqlite3", "jq", "zip", "unzip", "tmux", "nano", "htop",
          )
          val binFile = File(binDir, target)
          val sysFile = File("/system/bin/$target")
          return when {
            target in builtIns -> CommandResult.Immediate(listOf("${binDir.absolutePath}/$target (SA4C built-in)" to TerminalLineKind.SUCCESS))
            binFile.exists() -> CommandResult.Immediate(listOf(binFile.absolutePath to TerminalLineKind.SUCCESS))
            sysFile.exists() -> CommandResult.Immediate(listOf(sysFile.absolutePath to TerminalLineKind.OUTPUT))
            else -> CommandResult.Immediate(listOf("$target not found in \$PATH" to TerminalLineKind.WARNING))
          }
        }
        "tmux" ->
          return CommandResult.Immediate(
            listOf("Toggling SA4C tmux dual-pane multiplexer..." to TerminalLineKind.INFO),
            toggleSplitPane = true,
          )
        "sa4c-battery-status", "termux-battery-status" ->
          return CommandResult.Immediate(Sa4cApiTools.batteryStatus(context))
        "sa4c-net-info", "sa4c-wifi-info", "termux-wifi-connectioninfo" ->
          return CommandResult.Immediate(Sa4cApiTools.networkInfo(context))
        "sa4c-sensor-list", "termux-sensor" ->
          return CommandResult.Immediate(Sa4cApiTools.sensorList(context))
        "sa4c-clipboard-get", "termux-clipboard-get" ->
          return CommandResult.Immediate(Sa4cApiTools.clipboardGet(context))
        "sa4c-clipboard-set", "termux-clipboard-set" ->
          return CommandResult.Immediate(Sa4cApiTools.clipboardSet(context, args.joinToString(" ")))
        "sa4c-vibrate", "termux-vibrate" ->
          return CommandResult.Immediate(Sa4cApiTools.vibrate(context, args.firstOrNull()?.toLongOrNull() ?: 120L))
        "sa4c-toast", "termux-toast" ->
          return CommandResult.Immediate(Sa4cApiTools.showToast(context, args.joinToString(" ").ifBlank { "SA4C-TERMINAL" }))
        "less", "more" -> {
          val fileArg = args.firstOrNull()
          return if (fileArg != null) {
            val target = File(workDir, fileArg)
            if (!target.exists() || target.isDirectory) {
              CommandResult.Immediate(listOf("$cmd: $fileArg: No such file" to TerminalLineKind.ERROR))
            } else {
              CommandResult.Immediate(
                outputLines = emptyList(),
                openPagerTitle = target.name,
                openPagerLines = target.readLines(),
              )
            }
          } else if (!stdinLines.isNullOrEmpty()) {
            CommandResult.Immediate(
              outputLines = emptyList(),
              openPagerTitle = "stdin ($cmd)",
              openPagerLines = stdinLines,
            )
          } else {
            CommandResult.Immediate(listOf("Usage: $cmd <file>  (or pipe: cat file | $cmd)" to TerminalLineKind.INFO))
          }
        }
        "nano", "vim", "vi", "edit" -> {
          val fileName = args.firstOrNull() ?: "untitled.txt"
          val rel = resolveWorkspaceRelativePath(currentWorkingDir, fileName, currentEnv)
          return CommandResult.Immediate(
            listOf("Opening TUI editor for ~/$rel..." to TerminalLineKind.INFO),
            openNanoPath = rel,
          )
        }
        "htop", "top", "btop" ->
          return CommandResult.Immediate(
            listOf("Launching live system monitor TUI..." to TerminalLineKind.INFO),
            openHtop = true,
          )
        "kex", "vncviewer", "sa4c-x11", "desktop" ->
          return CommandResult.Immediate(
            listOf("Opening SA4C RFB/VNC + X11 Desktop Bridge..." to TerminalLineKind.INFO),
            openDesktop = true,
          )
        "http-serve", "http-server" -> {
          val port = args.firstOrNull()?.toIntOrNull() ?: 8080
          return try {
            BuiltInCliTools.startHttpServer(port, workDir) {}
            CommandResult.Immediate(
              listOf(
                "HTTP Server listening on http://127.0.0.1:$port" to TerminalLineKind.SUCCESS,
                "Serving files from ${workDir.absolutePath} • Run 'http-stop' to stop." to TerminalLineKind.INFO,
              )
            )
          } catch (e: Exception) {
            CommandResult.Immediate(listOf("http-serve error: ${e.message}" to TerminalLineKind.ERROR))
          }
        }
        "http-stop" -> {
          BuiltInCliTools.stopHttpServer()
          return CommandResult.Immediate(listOf("HTTP Server stopped." to TerminalLineKind.INFO))
        }
        "nc", "netcat", "telnet" -> {
          val cleanArgs = args.filter { !it.startsWith("-") }
          val host = cleanArgs.getOrNull(0)
          val port = cleanArgs.getOrNull(1)?.toIntOrNull()
          if (host.isNullOrBlank() || port == null) {
            return CommandResult.Immediate(
              listOf("Usage: $cmd <host> <port> (opens live bidirectional TCP stream)" to TerminalLineKind.INFO)
            )
          }
          return try {
            val sock = BuiltInCliTools.openTcpSocket(host, port)
            CommandResult.TcpStream(host, port, sock)
          } catch (e: Exception) {
            CommandResult.Immediate(listOf("$cmd: connect failed: ${e.message}" to TerminalLineKind.ERROR))
          }
        }
        "su", "sudo" -> {
          val subCmd = if (cmd == "sudo") args.joinToString(" ") else args.dropWhile { it == "-c" }.joinToString(" ")
          return if (subCmd.isBlank()) {
            if (RootBridge.isDeviceRooted()) {
              CommandResult.Immediate(listOf("Root binary (su) ready. Use 'sudo <command>' to run elevated." to TerminalLineKind.SUCCESS))
            } else {
              CommandResult.Immediate(listOf("Device is standard (unrooted) — running in SA4C user sandbox." to TerminalLineKind.INFO))
            }
          } else {
            val (executed, lines) = RootBridge.runRootCommand(subCmd, workDir)
            if (executed) {
              CommandResult.Immediate(lines)
            } else {
              val fallback = executeSingleSegment(subCmd, currentEnv, currentWorkingDir, stdinLines)
              when (fallback) {
                is CommandResult.Immediate ->
                  fallback.copy(
                    outputLines = listOf("[root authorization not confirmed: running in standard mode]" to TerminalLineKind.WARNING) + fallback.outputLines
                  )
                else -> fallback
              }
            }
          }
        }
        "ssh-keygen" -> {
          val sshDir = File(homeDir, ".ssh")
          val tIdx = args.indexOf("-t")
          val algo = if (tIdx != -1) args.getOrNull(tIdx + 1)?.lowercase() else "rsa"
          val isEcdsa = algo == "ecdsa" || algo == "ecdsa-sha2-nistp256"
          val (priv, pub) =
            if (isEcdsa) Ssh2Client.generateEcdsaKeyPair(sshDir)
            else Ssh2Client.generateRsaKeyPair(sshDir)
          val label = if (isEcdsa) "ECDSA P-256 (ecdsa-sha2-nistp256)" else "2048-bit RSA (ssh-rsa)"
          return CommandResult.Immediate(
            listOf(
              "Generated $label SSH-2 keypair:" to TerminalLineKind.SUCCESS,
              "  Private key: ${priv.absolutePath}" to TerminalLineKind.OUTPUT,
              "  Public key : ${pub.absolutePath}" to TerminalLineKind.INFO,
              pub.readText().trim() to TerminalLineKind.OUTPUT,
            )
          )
        }
        "scp" -> return handleScpCommand(args, workDir)
        "sftp" -> return handleSftpCommand(args, workDir)
        "ssh" -> return handleSshCommand(args)
        "exit" ->
          return if (currentEnv != OsEnvironmentType.SA4C_NATIVE) {
            CommandResult.Immediate(
              listOf("Exited ${currentEnv.shortName} -> returning to SA4C host shell." to TerminalLineKind.INFO),
              switchEnvironment = OsEnvironmentType.SA4C_NATIVE,
              newWorkingDir = "~",
            )
          } else {
            CommandResult.Immediate(
              listOf("Primary shell active. Use 'clear' or close tab from header." to TerminalLineKind.INFO)
            )
          }
        "cd" -> {
          val res = handleCd(args.firstOrNull() ?: "~", currentWorkingDir, currentEnv)
          if (res.newWorkingDir != null) {
            val targetPath = resolveDir(res.newWorkingDir, currentEnv).absolutePath
            shellDaemons.values.forEach { it.sendRawInput("cd \"$targetPath\"") }
          }
          return res
        }
        "pwd" ->
          return CommandResult.Immediate(listOf(workDir.absolutePath to TerminalLineKind.OUTPUT))
        "uname" -> return CommandResult.Immediate(handleUname(args, currentEnv))
        "git" -> return CommandResult.Immediate(PosixAndGitTools.runGit(args, workDir))
        "tar" -> return CommandResult.Immediate(PosixAndGitTools.runTar(args, workDir))
        "grep" -> return CommandResult.Immediate(PosixAndGitTools.runGrep(args, workDir, stdinLines))
        "head" -> return CommandResult.Immediate(PosixAndGitTools.runHeadOrTail(true, args, workDir, stdinLines))
        "tail" -> return CommandResult.Immediate(PosixAndGitTools.runHeadOrTail(false, args, workDir, stdinLines))
        "wc" -> return CommandResult.Immediate(PosixAndGitTools.runWc(args, workDir, stdinLines))
        "find" -> return CommandResult.Immediate(PosixAndGitTools.runFind(args, workDir))
        "sed" -> return CommandResult.Immediate(PosixAndGitTools.runSed(args, workDir, stdinLines))
        "ping" -> return CommandResult.Immediate(PosixAndGitTools.runPing(args))
        "curl" -> return CommandResult.Immediate(BuiltInCliTools.runCurl(args, workDir))
        "dig", "nslookup" -> return CommandResult.Immediate(BuiltInCliTools.runDig(args))
        "whois" -> return CommandResult.Immediate(BuiltInCliTools.runWhois(args))
        "john" -> return CommandResult.Immediate(BuiltInCliTools.runJohnCracker(args, workDir))
        "nmap" -> return CommandResult.Immediate(BuiltInCliTools.runNmap(args))
        "sqlite3" -> return CommandResult.Immediate(BuiltInCliTools.runSqlite(args, workDir))
        "jq" -> return CommandResult.Immediate(BuiltInCliTools.runJq(args, workDir))
        "zip" -> return CommandResult.Immediate(BuiltInCliTools.runZip(args, workDir))
        "unzip" -> return CommandResult.Immediate(BuiltInCliTools.runUnzip(args, workDir))
        "sha256sum" -> return CommandResult.Immediate(BuiltInCliTools.runHash("SHA-256", args, workDir))
        "md5sum" -> return CommandResult.Immediate(BuiltInCliTools.runHash("MD5", args, workDir))
        "base64" -> return CommandResult.Immediate(BuiltInCliTools.runBase64(args, workDir))
        "python", "python3" ->
          return CommandResult.Immediate(Sa4cScriptEngine.runPython(args, workDir, stdinLines, modulesDir))
        "node", "js" ->
          return CommandResult.Immediate(Sa4cScriptEngine.runNode(args, workDir, stdinLines, modulesDir))
        "gcc", "clang", "g++" ->
          return CommandResult.Immediate(Sa4cScriptEngine.checkAndCompileC(cmd, args, workDir, binDir))
        "pkg", "apt", "apt-get", "sa4c" ->
          return CommandResult.Immediate(handlePackageManager(PackageManagerType.SA4C_PKG, args))
        "pip", "pip3" -> return CommandResult.Immediate(handlePackageManager(PackageManagerType.PIP, args))
        "npm" -> return CommandResult.Immediate(handlePackageManager(PackageManagerType.NPM, args))
        "bun", "yarn", "pnpm" ->
          return CommandResult.Immediate(handlePackageManager(PackageManagerType.BUN_YARN_PNPM, args))
        "cargo" -> return CommandResult.Immediate(handlePackageManager(PackageManagerType.CARGO, args))
        "go" -> return CommandResult.Immediate(handlePackageManager(PackageManagerType.GO, args))
        "gem" -> return CommandResult.Immediate(handlePackageManager(PackageManagerType.GEM, args))
        "composer" ->
          return CommandResult.Immediate(handlePackageManager(PackageManagerType.COMPOSER, args))
        "pacman" -> return CommandResult.Immediate(handlePackageManager(PackageManagerType.PACMAN, args))
        "apk" -> return CommandResult.Immediate(handlePackageManager(PackageManagerType.APK, args))
        "dnf" -> return CommandResult.Immediate(handlePackageManager(PackageManagerType.DNF, args))
        "brew", "nix" ->
          return CommandResult.Immediate(handlePackageManager(PackageManagerType.NIX_BREW, args))
        "proot-distro" -> return handleProotDistro(args)
        "winvm", "qemu-system-x86_64", "wine", "wine64", "box64" ->
          return handleWindowsCommand(cmd, args)
        "managers", "pm-list" -> return CommandResult.Immediate(buildManagersOverview())
        else -> {
          val firstTok = tokens.firstOrNull().orEmpty()
          if (firstTok.startsWith("./")) {
            val relBin = firstTok.removePrefix("./")
            val localTarget = File(workDir, relBin)
            if (localTarget.exists() && localTarget.isFile) {
              return when {
                relBin.endsWith(".py") ->
                  CommandResult.Immediate(Sa4cScriptEngine.runPython(listOf(localTarget.name) + args, workDir, stdinLines, modulesDir))
                relBin.endsWith(".js") ->
                  CommandResult.Immediate(Sa4cScriptEngine.runNode(listOf(localTarget.name) + args, workDir, stdinLines, modulesDir))
                else ->
                  CommandResult.PersistentShell(
                    "/system/bin/sh \"${localTarget.absolutePath}\" ${args.joinToString(" ")}".trim()
                  )
              }
            }
          }
          return CommandResult.PersistentShell(trimmed)
        }
      }
    }

  private fun findDefaultSshKey(): File? =
    File(homeDir, ".ssh/id_ecdsa").takeIf { it.exists() }
      ?: File(homeDir, ".ssh/id_rsa").takeIf { it.exists() }

  private fun handleSshCommand(args: List<String>): CommandResult {
    if (args.isEmpty() || args.contains("-h") || args.contains("--help")) {
      return CommandResult.Immediate(
        listOf(
          "Usage: ssh user@host [-p port] [-pw password] [-i keyfile] [-L lport:host:rport] [cmd]" to TerminalLineKind.INFO,
          "Supports ECDSA/RSA keys ('ssh-keygen [-t ecdsa]'), TOFU known_hosts, PTY, & -L tunnels." to TerminalLineKind.OUTPUT,
        )
      )
    }
    var port = 22
    var password: String? = null
    var keyFilePath: String? = null
    var tunnelSpec: String? = null
    val positionals = mutableListOf<String>()
    var idx = 0
    while (idx < args.size) {
      when (args[idx]) {
        "-p" -> { port = args.getOrNull(idx + 1)?.toIntOrNull() ?: 22; idx += 2 }
        "-pw", "--password" -> { password = args.getOrNull(idx + 1); idx += 2 }
        "-i" -> { keyFilePath = args.getOrNull(idx + 1); idx += 2 }
        "-L" -> { tunnelSpec = args.getOrNull(idx + 1); idx += 2 }
        else -> { positionals.add(args[idx]); idx++ }
      }
    }
    val target = positionals.firstOrNull()
      ?: return CommandResult.Immediate(listOf("ssh: missing user@host" to TerminalLineKind.ERROR))
    val user = if (target.contains("@")) target.substringBefore("@") else "root"
    val host = target.substringAfter("@").substringBefore(":")
    val inlineCmd = positionals.drop(1).takeIf { it.isNotEmpty() }?.joinToString(" ")
    val privKey = keyFilePath?.let { File(homeDir, it.removePrefix("~/")) } ?: findDefaultSshKey()
    val knownHostsFile = File(homeDir, ".ssh/known_hosts")

    val client = Ssh2Client()
    return try {
      val bannerNotes = mutableListOf<String>()
      client.connect(
        host = host,
        port = port,
        username = user,
        password = password,
        privateKeyFile = privKey,
        knownHostsFile = knownHostsFile,
        execCommand = inlineCmd,
        openShell = tunnelSpec == null && inlineCmd == null,
      ) { note -> bannerNotes.add(note) }

      if (tunnelSpec != null) {
        val parts = tunnelSpec.split(":")
        val lport = parts.getOrNull(0)?.toIntOrNull() ?: 8080
        val thost = parts.getOrNull(1) ?: "127.0.0.1"
        val rport = parts.getOrNull(2)?.toIntOrNull() ?: 80
        client.startPortForward(lport, thost, rport) {}
        return CommandResult.Immediate(
          bannerNotes.map { it to TerminalLineKind.INFO } +
            listOf("SSH Tunnel active: 127.0.0.1:$lport -> $thost:$rport (via $user@$host)" to TerminalLineKind.SUCCESS)
        )
      }

      if (inlineCmd != null) {
        val out = StringBuilder()
        client.readLoop { chunk -> out.append(chunk) }
        val lines = bannerNotes.map { it to TerminalLineKind.INFO } +
          out.toString().lines().map { it to TerminalLineKind.OUTPUT }
        CommandResult.Immediate(lines)
      } else {
        CommandResult.SshStream(host, port, user, client)
      }
    } catch (e: Exception) {
      client.close()
      CommandResult.Immediate(listOf("ssh ($host:$port): ${e.message}" to TerminalLineKind.ERROR))
    }
  }

  private fun handleScpCommand(args: List<String>, workDir: File): CommandResult {
    var port = 22
    var password: String? = null
    val positionals = mutableListOf<String>()
    var idx = 0
    while (idx < args.size) {
      when (args[idx]) {
        "-P", "-p" -> { port = args.getOrNull(idx + 1)?.toIntOrNull() ?: 22; idx += 2 }
        "-pw", "--password" -> { password = args.getOrNull(idx + 1); idx += 2 }
        else -> { positionals.add(args[idx]); idx++ }
      }
    }
    if (positionals.size < 2) {
      return CommandResult.Immediate(
        listOf("Usage: scp [-P port] [-pw pass] <local> user@host:<remote> | user@host:<remote> <local>" to TerminalLineKind.INFO)
      )
    }
    val src = positionals[0]
    val dst = positionals[1]
    val privKey = findDefaultSshKey()
    val knownHostsFile = File(homeDir, ".ssh/known_hosts")
    val client = Ssh2Client()
    return try {
      if (dst.contains(":") && dst.contains("@")) {
        val userHost = dst.substringBefore(":")
        val remotePath = dst.substringAfter(":")
        val user = userHost.substringBefore("@")
        val host = userHost.substringAfter("@")
        val localFile = File(workDir, src)
        if (!localFile.exists()) return CommandResult.Immediate(listOf("scp: $src: No such file" to TerminalLineKind.ERROR))
        client.connect(
          host = host,
          port = port,
          username = user,
          password = password,
          privateKeyFile = privKey,
          knownHostsFile = knownHostsFile,
          execCommand = "scp -t $remotePath",
          openShell = false,
        ) {}
        client.scpUploadFile(localFile)
        client.close()
        CommandResult.Immediate(listOf("Uploaded ${localFile.name} (${localFile.length()} bytes) -> $dst" to TerminalLineKind.SUCCESS))
      } else if (src.contains(":") && src.contains("@")) {
        val userHost = src.substringBefore(":")
        val remotePath = src.substringAfter(":")
        val user = userHost.substringBefore("@")
        val host = userHost.substringAfter("@")
        val destFile = File(workDir, dst)
        client.connect(
          host = host,
          port = port,
          username = user,
          password = password,
          privateKeyFile = privKey,
          knownHostsFile = knownHostsFile,
          execCommand = "scp -f $remotePath",
          openShell = false,
        ) {}
        val bytes = client.scpDownloadFile(destFile)
        client.close()
        CommandResult.Immediate(listOf("Downloaded $remotePath ($bytes bytes) -> ${destFile.name}" to TerminalLineKind.SUCCESS))
      } else {
        CommandResult.Immediate(listOf("scp: one path must be remote (user@host:/path)" to TerminalLineKind.ERROR))
      }
    } catch (e: Exception) {
      client.close()
      CommandResult.Immediate(listOf("scp failed: ${e.message}" to TerminalLineKind.ERROR))
    }
  }

  private fun handleSftpCommand(args: List<String>, workDir: File): CommandResult {
    if (args.isEmpty() || args.contains("-h") || args.contains("--help")) {
      return CommandResult.Immediate(
        listOf(
          "Usage: sftp [-P port] [-pw pass] [-i key] user@host [ls [dir] | pwd | get <rem> [loc] | put <loc> [rem] | mkdir <dir> | rm <rem>]" to TerminalLineKind.INFO
        )
      )
    }
    var port = 22
    var password: String? = null
    var keyPath: String? = null
    val positionals = mutableListOf<String>()
    var idx = 0
    while (idx < args.size) {
      when (args[idx]) {
        "-P", "-p" -> { port = args.getOrNull(idx + 1)?.toIntOrNull() ?: 22; idx += 2 }
        "-pw", "--password" -> { password = args.getOrNull(idx + 1); idx += 2 }
        "-i" -> { keyPath = args.getOrNull(idx + 1); idx += 2 }
        else -> { positionals.add(args[idx]); idx++ }
      }
    }
    val target = positionals.firstOrNull()
      ?: return CommandResult.Immediate(listOf("sftp: missing user@host" to TerminalLineKind.ERROR))
    val user = if (target.contains("@")) target.substringBefore("@") else "root"
    val host = target.substringAfter("@").substringBefore(":")
    val subOp = positionals.getOrNull(1)?.lowercase() ?: "ls"
    val arg1 = positionals.getOrNull(2)
    val arg2 = positionals.getOrNull(3)
    val privKey = keyPath?.let { File(homeDir, it.removePrefix("~/")) } ?: findDefaultSshKey()
    val knownHostsFile = File(homeDir, ".ssh/known_hosts")

    val client = Ssh2Client()
    return try {
      val notes = mutableListOf<String>()
      client.connect(
        host = host,
        port = port,
        username = user,
        password = password,
        privateKeyFile = privKey,
        knownHostsFile = knownHostsFile,
        subsystem = "sftp",
        openShell = false,
      ) { notes.add(it) }
      val sftp = SftpClient(client)
      val ver = sftp.initSession()
      val pwd = sftp.realPath(".")
      val opLines =
        when (subOp) {
          "pwd" -> listOf("Remote working directory: $pwd" to TerminalLineKind.SUCCESS)
          "ls", "dir" -> {
            val dir = arg1 ?: pwd
            val items = sftp.listDirectory(dir)
            listOf("SFTP v$ver ($dir):" to TerminalLineKind.INFO) +
              if (items.isEmpty()) listOf("(empty directory)" to TerminalLineKind.OUTPUT)
              else items.map { it to TerminalLineKind.OUTPUT }
          }
          "get" -> {
            val rem = arg1 ?: return CommandResult.Immediate(listOf("sftp get: missing remote path" to TerminalLineKind.ERROR))
            val loc = File(workDir, arg2 ?: File(rem).name)
            val bytes = sftp.downloadFile(rem, loc)
            listOf("sftp get: $rem -> ${loc.name} ($bytes bytes)" to TerminalLineKind.SUCCESS)
          }
          "put" -> {
            val loc = File(workDir, arg1 ?: return CommandResult.Immediate(listOf("sftp put: missing local path" to TerminalLineKind.ERROR)))
            if (!loc.exists()) return CommandResult.Immediate(listOf("sftp put: ${loc.name}: No such file" to TerminalLineKind.ERROR))
            val rem = arg2 ?: loc.name
            val bytes = sftp.uploadFile(loc, rem)
            listOf("sftp put: ${loc.name} -> $rem ($bytes bytes)" to TerminalLineKind.SUCCESS)
          }
          "mkdir" -> {
            val dir = arg1 ?: return CommandResult.Immediate(listOf("sftp mkdir: missing path" to TerminalLineKind.ERROR))
            sftp.mkdir(dir)
            listOf("Created remote directory $dir" to TerminalLineKind.SUCCESS)
          }
          "rm", "delete" -> {
            val rem = arg1 ?: return CommandResult.Immediate(listOf("sftp rm: missing path" to TerminalLineKind.ERROR))
            sftp.remove(rem)
            listOf("Removed remote file $rem" to TerminalLineKind.SUCCESS)
          }
          else -> listOf("Unknown sftp op '$subOp'. Use ls, pwd, get, put, mkdir, or rm." to TerminalLineKind.WARNING)
        }
      client.close()
      CommandResult.Immediate(notes.map { it to TerminalLineKind.INFO } + opLines)
    } catch (e: Exception) {
      client.close()
      CommandResult.Immediate(listOf("sftp ($host:$port): ${e.message}" to TerminalLineKind.ERROR))
    }
  }

  private fun handleWindowsShellBuiltins(
    cmd: String,
    args: List<String>,
    workDir: File,
    env: OsEnvironmentType,
  ): CommandResult.Immediate? {
    return when (cmd) {
      "dir", "get-childitem", "gci" -> {
        val files = (workDir.listFiles() ?: emptyArray()).sortedBy { it.name.lowercase() }
        val lines = mutableListOf<Pair<String, TerminalLineKind>>()
        lines.add(" Directory: C:\\Users\\${env.promptUser}" to TerminalLineKind.INFO)
        lines.add("Mode                 Length Name" to TerminalLineKind.OUTPUT)
        files.forEach { f ->
          val mode = if (f.isDirectory) "d-----" else "-a----"
          val len = if (f.isDirectory) "" else f.length().toString()
          lines.add("${mode.padEnd(10)}${len.padStart(14)} ${f.name}" to TerminalLineKind.OUTPUT)
        }
        CommandResult.Immediate(lines)
      }
      "ver" ->
        CommandResult.Immediate(
          listOf("Microsoft Windows [Version 10.0.26100] • SA4C ${env.shortName}" to TerminalLineKind.INFO)
        )
      "ipconfig" -> CommandResult.Immediate(Sa4cApiTools.networkInfo(context))
      "systeminfo" -> CommandResult.Immediate(buildSysinfo())
      "type", "get-content", "gc" -> {
        val target = args.firstOrNull()?.let { File(workDir, it) }
        if (target == null || !target.exists() || target.isDirectory) {
          CommandResult.Immediate(listOf("The system cannot find the file specified." to TerminalLineKind.ERROR))
        } else {
          CommandResult.Immediate(target.readLines().map { it to TerminalLineKind.OUTPUT })
        }
      }
      "tasklist", "get-process", "gps" ->
        CommandResult.Immediate(
          listOf(
            "Image Name                     PID Session Name        Mem Usage" to TerminalLineKind.INFO,
            "System                           4 Services             12,480 K" to TerminalLineKind.OUTPUT,
            "pwsh.exe                      1024 Console              64,200 K" to TerminalLineKind.SUCCESS,
            "sa4c-qemu-bridge.exe          2048 Console              128,900 K" to TerminalLineKind.OUTPUT,
          )
        )
      else -> null
    }
  }

  private fun resolveDir(
    workingDir: String,
    env: OsEnvironmentType = OsEnvironmentType.SA4C_NATIVE,
  ): File {
    val envHome = Sa4cRegistryAndRootfs.environmentHomeDir(context.filesDir, homeDir, env)
    val rel =
      when {
        workingDir == "~" || workingDir.isBlank() || workingDir.startsWith("C:\\Users\\", ignoreCase = true) -> {
          val afterWin = workingDir.substringAfter("\\Users\\", "").substringAfter("\\", "")
          afterWin.replace('\\', '/')
        }
        workingDir.startsWith("~/") -> workingDir.removePrefix("~/")
        workingDir.startsWith(envHome.absolutePath) ->
          workingDir.removePrefix(envHome.absolutePath).trimStart('/')
        else -> workingDir.trimStart('/')
      }
    val candidate = if (rel.isEmpty()) envHome else File(envHome, rel).canonicalFile
    return if (CanonicalPathPolicy.isWithin(envHome, candidate) && candidate.exists()) {
      candidate
    } else {
      envHome
    }
  }

  private fun handleCd(
    target: String,
    currentWorkingDir: String,
    env: OsEnvironmentType = OsEnvironmentType.SA4C_NATIVE,
  ): CommandResult.Immediate {
    val envHome = Sa4cRegistryAndRootfs.environmentHomeDir(context.filesDir, homeDir, env)
    val currentFile = resolveDir(currentWorkingDir, env)
    val nextFile =
      when (target) {
        "~", "" -> envHome
        ".." -> currentFile.parentFile ?: envHome
        else ->
          if (target.startsWith("~/")) File(envHome, target.removePrefix("~/"))
          else if (target.startsWith("/")) File(target)
          else File(currentFile, target)
      }.canonicalFile

    return if (!nextFile.exists() || !nextFile.isDirectory) {
      CommandResult.Immediate(listOf("cd: no such directory: $target" to TerminalLineKind.ERROR))
    } else if (!CanonicalPathPolicy.isWithin(envHome, nextFile)) {
      CommandResult.Immediate(
        listOf("cd: sandbox boundary reached (staying inside ${env.shortName} home)" to TerminalLineKind.WARNING),
        newWorkingDir = if (env.id.startsWith("win")) "C:\\Users\\${env.promptUser}" else "~",
      )
    } else {
      val rel = nextFile.canonicalPath.removePrefix(envHome.canonicalPath).trimStart('/')
      val display =
        if (env.id.startsWith("win")) {
          if (rel.isEmpty()) "C:\\Users\\${env.promptUser}" else "C:\\Users\\${env.promptUser}\\${rel.replace('/', '\\')}"
        } else {
          if (rel.isEmpty()) "~" else "~/$rel"
        }
      CommandResult.Immediate(emptyList(), newWorkingDir = display)
    }
  }

  private suspend fun handlePackageManager(
    manager: PackageManagerType,
    args: List<String>,
  ): List<Pair<String, TerminalLineKind>> {
    val sub = args.firstOrNull()?.lowercase() ?: "help"
    val installedIds = installedPackageIdsFlow.first()

    return when (sub) {
      "update", "sync" ->
        listOf(
          "[${manager.cliCommand}] Console catalog: ${Sa4cCatalog.packages.count { it.manager == manager }} built-in entries for ${manager.displayName} (offline list)." to TerminalLineKind.INFO,
          "Real packages: open the Shell tab and run 'pkg update' / 'pkg install <name>'." to TerminalLineKind.SUCCESS,
        )
      "upgrade" -> {
        val count = Sa4cCatalog.packages.count { it.manager == manager && it.id in installedIds }
        listOf(
          "[${manager.cliCommand}] $count catalog entries are enabled in the Console sandbox." to TerminalLineKind.INFO,
          "The catalog has no remote versions. For real upgrades use the Shell tab: pkg upgrade." to TerminalLineKind.WARNING,
        )
      }
      "list", "list-installed", "freeze" -> {
        val list = Sa4cCatalog.packages.filter { it.manager == manager && it.id in installedIds }
        val customPkgFiles =
          (pkgDbDir.listFiles() ?: emptyArray()).filter {
            it.name.startsWith("${manager.id}_") && it.name.endsWith(".pkg")
          }.filter { f ->
            val pkgName = f.name.removePrefix("${manager.id}_").removeSuffix(".pkg")
            list.none { it.name.equals(pkgName, ignoreCase = true) }
          }
        if (list.isEmpty() && customPkgFiles.isEmpty()) {
          listOf("No packages currently installed under ${manager.displayName}." to TerminalLineKind.WARNING)
        } else {
          buildList {
            add("Installed under ${manager.displayName} (${list.size + customPkgFiles.size}):" to TerminalLineKind.INFO)
            list.forEach { pkg ->
              add("  ${pkg.name.padEnd(24)} ${pkg.version.padEnd(12)} [${pkg.sizeLabel}]" to TerminalLineKind.OUTPUT)
            }
            customPkgFiles.forEach { f ->
              val props = f.readLines().associate { l -> l.substringBefore("=") to l.substringAfter("=", "") }
              val name = props["name"] ?: f.nameWithoutExtension
              val ver = props["version"] ?: "latest"
              add("  ${name.padEnd(24)} ${ver.padEnd(12)} [${props["source"] ?: "registry"}]" to TerminalLineKind.OUTPUT)
            }
          }
        }
      }
      "list-all", "avail" ->
        buildList {
          val list = Sa4cCatalog.packages.filter { it.manager == manager }
          add("Catalog for ${manager.displayName} (${list.size}):" to TerminalLineKind.INFO)
          list.forEach { pkg ->
            val badge = if (pkg.id in installedIds) "[installed]" else "[available]"
            add("  ${pkg.name.padEnd(24)} ${pkg.version.padEnd(12)} $badge" to TerminalLineKind.OUTPUT)
          }
        }
      "search" -> {
        val query = args.drop(1).joinToString(" ").lowercase()
        val matches =
          Sa4cCatalog.packages.filter {
            query.isBlank() ||
              it.name.lowercase().contains(query) ||
              it.description.lowercase().contains(query)
          }
        if (matches.isEmpty()) {
          listOf("No packages matching '$query'." to TerminalLineKind.WARNING)
        } else {
          buildList {
            add("Search results (${matches.size}):" to TerminalLineKind.INFO)
            matches.take(20).forEach { pkg ->
              val mark = if (pkg.id in installedIds) "*" else " "
              add("[$mark] ${pkg.manager.cliCommand}: ${pkg.name} (${pkg.version}) - ${pkg.description}" to TerminalLineKind.OUTPUT)
            }
          }
        }
      }
      "install", "add", "-s", "global" -> {
        val targetArgs = args.drop(1).filterNot { it == "-y" || it == "-g" || it == "add" || it == "require" }
        val pkgQuery = targetArgs.firstOrNull()?.lowercase()
        if (pkgQuery.isNullOrBlank()) {
          return listOf("Usage: ${manager.installPrefix} <package-name>" to TerminalLineKind.WARNING)
        }
        val match =
          Sa4cCatalog.packages.find {
            it.manager == manager && (it.name.lowercase() == pkgQuery || it.binaryName.lowercase() == pkgQuery)
          } ?: Sa4cCatalog.packages.find { it.name.lowercase() == pkgQuery }

        if (match == null) {
          val liveFetched = Sa4cRegistryAndRootfs.fetchLivePackageMetadata(manager, pkgQuery, pkgDbDir, binDir)
          return liveFetched
            ?: listOf("${manager.cliCommand}: '$pkgQuery' not in catalog; browse Packages tab." to TerminalLineKind.WARNING)
        }
        setPackageInstalled(match.id, true)
        listOf(
          "Enabled ${match.name} (${match.version}) in the Console sandbox catalog." to TerminalLineKind.INFO,
          "This is a catalog entry, not a downloaded binary. For the real package open the Shell tab and run: pkg install ${match.binaryName}" to TerminalLineKind.WARNING,
        )
      }
      "uninstall", "remove", "rm", "-r" -> {
        val pkgQuery = args.drop(1).firstOrNull()?.lowercase()
        val match = Sa4cCatalog.packages.find { it.manager == manager && it.name.lowercase() == pkgQuery }
        if (match == null) {
          listOf("Package '$pkgQuery' not found in ${manager.displayName}." to TerminalLineKind.ERROR)
        } else {
          setPackageInstalled(match.id, false)
          listOf("Removed ${match.name} from ${manager.displayName}." to TerminalLineKind.SUCCESS)
        }
      }
      else ->
        listOf(
          "${manager.displayName} (${manager.ecosystem}) commands:" to TerminalLineKind.INFO,
          "  ${manager.cliCommand} update | upgrade | list | list-all" to TerminalLineKind.OUTPUT,
          "  ${manager.cliCommand} search <query>" to TerminalLineKind.OUTPUT,
          "  ${manager.installPrefix} <package>" to TerminalLineKind.OUTPUT,
        )
    }
  }

  private suspend fun handleProotDistro(args: List<String>): CommandResult.Immediate {
    val sub = args.firstOrNull()?.lowercase() ?: "list"
    val installedSystems = installedSystemIdsFlow.first()
    val linuxSystems =
      Sa4cCatalog.systems.filter {
        it.envType.id != "sa4c" && !it.envType.id.startsWith("win") && it.envType != OsEnvironmentType.WINE_BOX64
      }

    return when (sub) {
      "list" -> {
        val lines = mutableListOf("SA4C PRoot Linux Distributions:" to TerminalLineKind.INFO)
        linuxSystems.forEach { sys ->
          val status = if (sys.id in installedSystems) "[INSTALLED]" else "[available]"
          lines.add("  ${sys.envType.id.padEnd(12)} ${sys.name.padEnd(26)} ${sys.packageManagerHint.padEnd(22)} $status" to TerminalLineKind.OUTPUT)
        }
        CommandResult.Immediate(lines)
      }
      "install" -> {
        val target = args.getOrNull(1)?.lowercase()
        val sys = linuxSystems.find { it.envType.id == target || it.id == target }
        if (sys == null) {
          CommandResult.Immediate(listOf("Unknown distro '$target'. Run 'proot-distro list'." to TerminalLineKind.ERROR))
        } else {
          setSystemInstalled(sys.id, true)
          val rootHome = Sa4cRegistryAndRootfs.provisionEnvironmentRootfs(context.filesDir, sys.envType)
          CommandResult.Immediate(
            listOf(
              "Provisioning isolated ${sys.name} rootfs at ${rootHome.parentFile?.parent ?: ""}..." to TerminalLineKind.INFO,
              "${sys.name} ready! Run: proot-distro login ${sys.envType.id}" to TerminalLineKind.SUCCESS,
            )
          )
        }
      }
      "login" -> {
        val target = args.getOrNull(1)?.lowercase()
        val sys = linuxSystems.find { it.envType.id == target || it.id == target }
        if (sys == null) {
          CommandResult.Immediate(listOf("Unknown distro '$target'. Run 'proot-distro list'." to TerminalLineKind.ERROR))
        } else {
          if (sys.id !in installedSystems) setSystemInstalled(sys.id, true)
          setSystemRunning(sys.id, true)
          Sa4cRegistryAndRootfs.provisionEnvironmentRootfs(context.filesDir, sys.envType)
          CommandResult.Immediate(
            listOf(
              "Mounting isolated PRoot rootfs for ${sys.name} (${sys.kernelOrBuild})..." to TerminalLineKind.INFO,
              "Active package manager: ${sys.packageManagerHint} • Tip: type 'desktop' for RFB VNC/X11 view." to TerminalLineKind.SUCCESS,
            ),
            switchEnvironment = sys.envType,
            newWorkingDir = "~",
          )
        }
      }
      else ->
        CommandResult.Immediate(
          listOf(
            "Usage: proot-distro [list | install <alias> | login <alias>]" to TerminalLineKind.INFO,
            "Aliases: kali, parrot, blackarch, ubuntu, debian, archlinux, alpine, fedora" to TerminalLineKind.OUTPUT,
          )
        )
    }
  }

  private suspend fun handleWindowsCommand(cmd: String, args: List<String>): CommandResult.Immediate {
    val sub = args.firstOrNull()?.lowercase() ?: "status"
    val installedSystems = installedSystemIdsFlow.first()
    val winSystems =
      Sa4cCatalog.systems.filter { it.envType.id.startsWith("win") || it.envType == OsEnvironmentType.WINE_BOX64 }

    if (cmd == "wine" || cmd == "wine64" || cmd == "box64") {
      val exe = args.joinToString(" ").ifBlank { "explorer.exe" }
      val wineSys = winSystems.find { it.envType == OsEnvironmentType.WINE_BOX64 }
      if (wineSys != null) setSystemRunning(wineSys.id, true)
      Sa4cRegistryAndRootfs.provisionEnvironmentRootfs(context.filesDir, OsEnvironmentType.WINE_BOX64)
      return CommandResult.Immediate(
        listOf(
          "[Box64 + Wine 9.22] Initializing isolated WoW64 prefix..." to TerminalLineKind.INFO,
          "Executing target: $exe (type 'desktop' to open virtual desktop)" to TerminalLineKind.SUCCESS,
        ),
        switchEnvironment = OsEnvironmentType.WINE_BOX64,
        newWorkingDir = "~",
      )
    }

    return when (sub) {
      "list" -> {
        val lines = mutableListOf("Windows VMs & Wine Environments:" to TerminalLineKind.INFO)
        winSystems.forEach { sys ->
          val st = if (sys.id in installedSystems) "[READY]" else "[not-created]"
          lines.add("  ${sys.envType.id.padEnd(10)} ${sys.name.padEnd(30)} ${sys.ramMb}MB RAM  $st" to TerminalLineKind.OUTPUT)
        }
        CommandResult.Immediate(lines)
      }
      "start", "boot", "login" -> {
        val target = args.getOrNull(1)?.lowercase() ?: "win11"
        val sys = winSystems.find { it.envType.id == target || it.id == target } ?: winSystems.first()
        if (sys.id !in installedSystems) setSystemInstalled(sys.id, true)
        setSystemRunning(sys.id, true)
        Sa4cRegistryAndRootfs.provisionEnvironmentRootfs(context.filesDir, sys.envType)
        CommandResult.Immediate(
          listOf(
            "[QEMU 9.2] Booting ${sys.name} (${sys.architecture})..." to TerminalLineKind.INFO,
            "Isolated C:\\ drive mounted • Allocated ${sys.ramMb} MB RAM • Type 'desktop' for RFB VNC view" to TerminalLineKind.SUCCESS,
          ),
          switchEnvironment = sys.envType,
          newWorkingDir = "C:\\Users\\${sys.envType.promptUser}",
        )
      }
      else ->
        CommandResult.Immediate(
          listOf(
            "SA4C Windows Orchestrator (QEMU + Wine/Box64):" to TerminalLineKind.INFO,
            "  winvm list | winvm start win11 | winvm start win10 | wine64 <app.exe>" to TerminalLineKind.OUTPUT,
          )
        )
    }
  }

  private fun handleUname(args: List<String>, env: OsEnvironmentType): List<Pair<String, TerminalLineKind>> {
    val t = getDeviceTelemetry()
    val flagAll = args.contains("-a")
    val line =
      when {
        env.id.startsWith("win") -> "Windows_NT ${env.promptHost} 10.0.26100 x86_64 QEMU-VirtIO"
        flagAll -> "Linux ${env.promptHost} ${t.kernelVersion} #1 SMP PREEMPT ${t.cpuArch} ${env.shortName}/SA4C"
        else -> if (env.id.startsWith("win")) "Windows_NT" else "Linux"
      }
    return listOf(line to TerminalLineKind.OUTPUT)
  }

  private fun buildNeofetch(env: OsEnvironmentType): List<Pair<String, TerminalLineKind>> {
    val t = getDeviceTelemetry()
    val ramUsed = t.totalRamMb - t.availRamMb
    val rootLabel = if (t.isRooted) "ROOTED (su ready)" else "Standard (Unrooted)"
    return listOf(
      "  ███████╗ █████╗ ██╗  ██╗ ██████╗" to TerminalLineKind.BANNER,
      "  ██╔════╝██╔══██╗██║  ██║██╔════╝   ${env.promptUser}@${env.promptHost}" to TerminalLineKind.BANNER,
      "  ███████╗███████║███████║██║        ──────────────────────────" to TerminalLineKind.BANNER,
      "  ╚════██║██╔══██║╚════██║██║        OS: ${env.shortName} on Android ${t.androidVersion}" to TerminalLineKind.INFO,
      "  ███████║██║  ██║     ██║╚██████╗   Arch: ${t.cpuArch} (${t.cores} cores) • $rootLabel" to TerminalLineKind.INFO,
      "  ╚══════╝╚═╝  ╚═╝     ╚═╝ ╚═════╝   Memory: ${ramUsed}MB / ${t.totalRamMb}MB" to TerminalLineKind.SUCCESS,
      String.format(Locale.US, "                                     Disk: %.1f GB free / %.1f GB", t.freeStorageGb, t.totalStorageGb) to TerminalLineKind.SUCCESS,
    )
  }

  private fun buildSysinfo(): List<Pair<String, TerminalLineKind>> {
    val t = getDeviceTelemetry()
    return listOf(
      "SA4C-TERMINAL Telemetry" to TerminalLineKind.INFO,
      "  CPU/ABI  : ${t.cpuArch} (${t.cores} cores)" to TerminalLineKind.OUTPUT,
      "  Privilege: ${if (t.isRooted) "ROOTED (su available for sudo/su)" else "Standard Sandbox (unrooted)"}" to TerminalLineKind.OUTPUT,
      "  RAM      : ${t.availRamMb} MB free / ${t.totalRamMb} MB total" to TerminalLineKind.OUTPUT,
      String.format(Locale.US, "  Storage  : %.2f GB free / %.2f GB total", t.freeStorageGb, t.totalStorageGb) to TerminalLineKind.OUTPUT,
      "  Android  : ${t.androidVersion} (API ${t.apiLevel})" to TerminalLineKind.OUTPUT,
    )
  }

  private fun buildManagersOverview(): List<Pair<String, TerminalLineKind>> =
    buildList {
      add("12 Integrated Package Managers:" to TerminalLineKind.INFO)
      PackageManagerType.entries.forEach { pm ->
        add("  ${pm.cliCommand.padEnd(10)} -> ${pm.displayName}" to TerminalLineKind.OUTPUT)
      }
    }

  private fun buildHelpLines(env: OsEnvironmentType): List<Pair<String, TerminalLineKind>> =
    listOf(
      "SA4C-TERMINAL v1.0.0 (${env.shortName})" to TerminalLineKind.BANNER,
      "  nano | less | htop | desktop | tmux   TUI editor, pager, monitor, 2-way VNC, split" to TerminalLineKind.INFO,
      "  sudo | su <cmd>   •   <cmd> & | jobs  Adaptive root/sandbox & background jobs" to TerminalLineKind.INFO,
      "  python3 | node | gcc | ./app          Imports/require/modules, C loops, direct run" to TerminalLineKind.OUTPUT,
      "  ssh | ssh-keygen -t ecdsa | sftp | scp ECDSA/RSA, TOFU known_hosts, SFTP v3, -L" to TerminalLineKind.OUTPUT,
      "  git | tar | grep | sed | find         Branches/stash/merge/diff/show, .tar.gz, pipes" to TerminalLineKind.OUTPUT,
      "  curl | dig | whois | nmap | ping      Real HTTP, DNS, WHOIS, TCP scanner & ping" to TerminalLineKind.OUTPUT,
      "  http-serve | john | sqlite3 | jq      HTTP server, hash auditor, SQLite & JSON" to TerminalLineKind.OUTPUT,
      "  sa4c-battery-status | sa4c-net-info | sa4c-sensor-list | sa4c-clipboard-get" to TerminalLineKind.OUTPUT,
      "  pkg | pip | npm | bun | cargo         Live PyPI/npm/crates.io lookup + 12 managers" to TerminalLineKind.OUTPUT,
      "  proot-distro login kali               Isolated per-distro Linux rootfs container" to TerminalLineKind.OUTPUT,
      "  winvm start win11 | wine64            Isolated Windows 11/10/7 VM or Box64+Wine64" to TerminalLineKind.OUTPUT,
    )

  private fun splitArgs(input: String): List<String> {
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    var inQuotes = false
    var quoteChar = '"'
    for (ch in input) {
      when {
        inQuotes && ch == quoteChar -> inQuotes = false
        !inQuotes && (ch == '"' || ch == '\'') -> {
          inQuotes = true
          quoteChar = ch
        }
        !inQuotes && ch.isWhitespace() -> {
          if (cur.isNotEmpty()) {
            out.add(cur.toString())
            cur.clear()
          }
        }
        else -> cur.append(ch)
      }
    }
    if (cur.isNotEmpty()) out.add(cur.toString())
    return out
  }

  private fun splitTopLevelOperators(input: String, operators: List<String>): List<String> {
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    var inQuote: Char? = null
    var i = 0
    while (i < input.length) {
      val ch = input[i]
      if (inQuote != null) {
        cur.append(ch)
        if (ch == inQuote) inQuote = null
        i++
      } else if (ch == '"' || ch == '\'') {
        inQuote = ch
        cur.append(ch)
        i++
      } else {
        val matchedOp = operators.firstOrNull { op -> input.startsWith(op, startIndex = i) }
        if (matchedOp != null) {
          out.add(cur.toString())
          cur.clear()
          i += matchedOp.length
        } else {
          cur.append(ch)
          i++
        }
      }
    }
    if (cur.isNotEmpty()) out.add(cur.toString())
    return out
  }

  private fun hasTopLevelPipeOrRedirect(input: String): Boolean {
    var inQuote: Char? = null
    for (ch in input) {
      if (inQuote != null) {
        if (ch == inQuote) inQuote = null
      } else if (ch == '"' || ch == '\'') {
        inQuote = ch
      } else if (ch == '|' || ch == '>') {
        return true
      }
    }
    return false
  }

  private fun extractTopLevelRedirect(input: String): Triple<String, Boolean, String?> {
    var inQuote: Char? = null
    var i = 0
    while (i < input.length) {
      val ch = input[i]
      if (inQuote != null) {
        if (ch == inQuote) inQuote = null
        i++
      } else if (ch == '"' || ch == '\'') {
        inQuote = ch
        i++
      } else if (ch == '>') {
        val append = input.getOrNull(i + 1) == '>'
        val cmdPart = input.substring(0, i).trim()
        val filePart = input.substring(i + if (append) 2 else 1).trim().trim('"', '\'')
        return Triple(cmdPart, append, filePart.takeIf { it.isNotEmpty() })
      } else {
        i++
      }
    }
    return Triple(input, false, null)
  }
}
