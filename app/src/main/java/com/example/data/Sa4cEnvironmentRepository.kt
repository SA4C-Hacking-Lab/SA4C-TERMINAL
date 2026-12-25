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
          if (read > 0) "
