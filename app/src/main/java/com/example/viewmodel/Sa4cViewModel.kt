package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.Sa4cCatalog
import com.example.data.Sa4cEnvironmentRepository
import com.example.data.SafEntry
import com.example.model.DeviceTelemetry
import com.example.model.OsEnvironmentType
import com.example.model.PackageCategory
import com.example.model.PackageItem
import com.example.model.PackageManagerType
import com.example.model.SystemProfile
import com.example.model.TerminalLine
import com.example.model.TerminalLineKind
import com.example.model.TerminalSession
import com.example.model.WorkspaceFile
import com.example.service.Sa4cSessionService
import com.example.terminal.Ssh2Client
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class BgJob(
  val id: Int,
  val command: String,
  val job: Job,
)

class Sa4cViewModel(application: Application) : AndroidViewModel(application) {

  private val appContext = application.applicationContext
  private val repository = Sa4cEnvironmentRepository(appContext)
  private val lineIdGen = AtomicLong(100L)
  private val bgJobIdGen = AtomicLong(1L)
  private val activeSockets = ConcurrentHashMap<String, Socket>()
  private val activeSshClients = ConcurrentHashMap<String, Ssh2Client>()
  private val backgroundJobs = ConcurrentHashMap<Int, BgJob>()

  val installedPackageIds: StateFlow<Set<String>> =
    repository.installedPackageIdsFlow.stateIn(
      viewModelScope,
      SharingStarted.WhileSubscribed(5000),
      Sa4cCatalog.packages.filter { it.isPreinstalled }.map { it.id }.toSet(),
    )

  val installedSystemIds: StateFlow<Set<String>> =
    repository.installedSystemIdsFlow.stateIn(
      viewModelScope,
      SharingStarted.WhileSubscribed(5000),
      Sa4cCatalog.systems.filter { it.isInstalled }.map { it.id }.toSet(),
    )

  val runningSystemIds: StateFlow<Set<String>> =
    repository.runningSystemIdsFlow.stateIn(
      viewModelScope,
      SharingStarted.WhileSubscribed(5000),
      emptySet(),
    )

  val darkTheme: StateFlow<Boolean> =
    repository.darkThemeFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

  val showExtraKeys: StateFlow<Boolean> =
    repository.showExtraKeysFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

  val fontSize: StateFlow<Float> =
    repository.fontSizeFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 13f)

  val backgroundServiceEnabled: StateFlow<Boolean> =
    repository.backgroundServiceFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

  val safTreeUri: StateFlow<String?> =
    repository.safTreeUriFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

  private val _safEntries = MutableStateFlow<List<SafEntry>>(emptyList())
  val safEntries: StateFlow<List<SafEntry>> = _safEntries.asStateFlow()

  private val _sessions = MutableStateFlow(listOf(createInitialSession(OsEnvironmentType.SA4C_NATIVE)))
  val sessions: StateFlow<List<TerminalSession>> = _sessions.asStateFlow()

  private val _activeSessionId = MutableStateFlow(_sessions.value.first().id)
  val activeSessionId: StateFlow<String> = _activeSessionId.asStateFlow()

  private val _splitPaneSessionId = MutableStateFlow<String?>(null)
  val splitPaneSessionId: StateFlow<String?> = _splitPaneSessionId.asStateFlow()

  private val _inputBuffer = MutableStateFlow("")
  val inputBuffer: StateFlow<String> = _inputBuffer.asStateFlow()

  private val _ctrlActive = MutableStateFlow(false)
  val ctrlActive: StateFlow<Boolean> = _ctrlActive.asStateFlow()

  private val _altActive = MutableStateFlow(false)
  val altActive: StateFlow<Boolean> = _altActive.asStateFlow()

  private val _focusMode = MutableStateFlow(false)
  val focusMode: StateFlow<Boolean> = _focusMode.asStateFlow()

  private val _nanoTargetPath = MutableStateFlow<String?>(null)
  val nanoTargetPath: StateFlow<String?> = _nanoTargetPath.asStateFlow()

  private val _nanoContent = MutableStateFlow("")
  val nanoContent: StateFlow<String> = _nanoContent.asStateFlow()

  private val _htopActive = MutableStateFlow(false)
  val htopActive: StateFlow<Boolean> = _htopActive.asStateFlow()

  private val _desktopBridgeActive = MutableStateFlow(false)
  val desktopBridgeActive: StateFlow<Boolean> = _desktopBridgeActive.asStateFlow()

  private val _pagerTitle = MutableStateFlow<String?>(null)
  val pagerTitle: StateFlow<String?> = _pagerTitle.asStateFlow()

  private val _pagerLines = MutableStateFlow<List<String>>(emptyList())
  val pagerLines: StateFlow<List<String>> = _pagerLines.asStateFlow()

  private val _historyCursor = MutableStateFlow(-1)

  private val _selectedManager = MutableStateFlow<PackageManagerType?>(null)
  val selectedManager: StateFlow<PackageManagerType?> = _selectedManager.asStateFlow()

  private val _selectedCategory = MutableStateFlow(PackageCategory.ALL)
  val selectedCategory: StateFlow<PackageCategory> = _selectedCategory.asStateFlow()

  private val _packageQuery = MutableStateFlow("")
  val packageQuery: StateFlow<String> = _packageQuery.asStateFlow()

  val filteredPackages: StateFlow<List<PackageItem>> =
    combine(_selectedManager, _selectedCategory, _packageQuery) { mgr, cat, q ->
        val query = q.trim().lowercase()
        Sa4cCatalog.packages.filter { item ->
          (mgr == null || item.manager == mgr) &&
            (cat == PackageCategory.ALL || item.category == cat) &&
            (query.isEmpty() ||
              item.name.lowercase().contains(query) ||
              item.description.lowercase().contains(query) ||
              item.manager.cliCommand.lowercase().contains(query))
        }
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Sa4cCatalog.packages)

  private val _workspaceSubPath = MutableStateFlow("")
  val workspaceSubPath: StateFlow<String> = _workspaceSubPath.asStateFlow()

  private val _workspaceFiles = MutableStateFlow<List<WorkspaceFile>>(emptyList())
  val workspaceFiles: StateFlow<List<WorkspaceFile>> = _workspaceFiles.asStateFlow()

  private val _editingFilePath = MutableStateFlow<String?>(null)
  val editingFilePath: StateFlow<String?> = _editingFilePath.asStateFlow()

  private val _editingFileContent = MutableStateFlow("")
  val editingFileContent: StateFlow<String> = _editingFileContent.asStateFlow()

  private val _telemetry = MutableStateFlow(repository.getDeviceTelemetry())
  val telemetry: StateFlow<DeviceTelemetry> = _telemetry.asStateFlow()

  private val _snackbarMessage = MutableStateFlow<String?>(null)
  val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

  init {
    viewModelScope.launch {
      repository.bootstrapFilesystem()
      refreshWorkspaceFiles()
      refreshTelemetry()
      safTreeUri.collect { uri ->
        if (!uri.isNullOrBlank()) {
          _safEntries.value = repository.listSafEntries(uri)
        }
      }
    }
  }

  private fun nextLineId(): Long = lineIdGen.incrementAndGet()

  private fun createInitialSession(env: OsEnvironmentType): TerminalSession {
    val welcomeLines =
      when {
        env == OsEnvironmentType.KALI_LINUX ->
          listOf(
            TerminalLine(nextLineId(), "┌──[SA4C PRoot]──[Kali Linux NetHunter Rolling]", TerminalLineKind.BANNER),
            TerminalLine(nextLineId(), "│ Tools: apt, nmap, curl, nc, sqlite3, nano, htop, desktop", TerminalLineKind.INFO),
          )
        env.id.startsWith("win") ->
          listOf(
            TerminalLine(nextLineId(), "Microsoft Windows [QEMU VirtIO Bridge]", TerminalLineKind.BANNER),
            TerminalLine(nextLineId(), "PowerShell / winget ready • Type 'desktop' for RFB VNC view.", TerminalLineKind.SUCCESS),
          )
        env == OsEnvironmentType.WINE_BOX64 ->
          listOf(
            TerminalLine(nextLineId(), "[Box64 + Wine 9.22] x86_64 Windows Layer Active", TerminalLineKind.BANNER),
            TerminalLine(nextLineId(), "Type 'wine64 <app.exe>' or 'desktop' for virtual desktop.", TerminalLineKind.INFO),
          )
        else ->
          listOf(
            TerminalLine(nextLineId(), "SA4C-TERMINAL v1.0.0  •  Persistent POSIX + Multi-OS", TerminalLineKind.BANNER),
            TerminalLine(nextLineId(), "12 Pkg Managers • Python/JS/C • RFB VNC • sa4c-api • 'help'", TerminalLineKind.INFO),
          )
      }

    return TerminalSession(
      id = UUID.randomUUID().toString(),
      title = env.shortName,
      environment = env,
      workingDir = if (env.id.startsWith("win")) "C:\\Users\\${env.promptUser}" else "~",
      lines = welcomeLines,
    )
  }

  fun updateInputBuffer(newValue: String) {
    val ctrl = _ctrlActive.value
    if (ctrl && newValue.length > _inputBuffer.value.length) {
      val addedChar = newValue.lastOrNull()?.lowercaseChar()
      _ctrlActive.value = false
      when (addedChar) {
        'c' -> {
          interruptActiveProcess()
          _inputBuffer.value = ""
          return
        }
        'd' -> {
          _inputBuffer.value = ""
          val active = _sessions.value.find { it.id == _activeSessionId.value }
          if (active != null && active.environment != OsEnvironmentType.SA4C_NATIVE) {
            submitCommand("exit")
          } else if (_sessions.value.size > 1) {
            closeSession(_activeSessionId.value)
          } else {
            interruptActiveProcess()
          }
          return
        }
        'l' -> {
          clearActiveSession()
          _inputBuffer.value = ""
          return
        }
        'u' -> {
          _inputBuffer.value = ""
          return
        }
      }
    }
    _inputBuffer.value = newValue
  }

  fun sendExtraKey(key: String) {
    when (key) {
      "CTRL" -> _ctrlActive.update { !it }
      "ALT" -> _altActive.update { !it }
      "ESC" -> {
        _ctrlActive.value = false
        _altActive.value = false
      }
      "TAB" -> {
        val current = _inputBuffer.value.trim()
        val suggestions =
          listOf(
            "pkg install ",
            "proot-distro login kali",
            "winvm start win11",
            "sa4c-battery-status",
            "sa4c-net-info",
            "python3 projects/hello_sa4c.py",
            "neofetch",
            "nano ",
            "htop",
            "desktop",
          )
        val hit = suggestions.firstOrNull { it.startsWith(current) && current.isNotEmpty() }
        _inputBuffer.value = hit ?: (_inputBuffer.value + "  ")
      }
      "UP" -> cycleHistory(up = true)
      "DOWN" -> cycleHistory(up = false)
      "HOME" -> _inputBuffer.value = ""
      else -> _inputBuffer.update { it + key }
    }
  }

  private fun cycleHistory(up: Boolean) {
    val session = _sessions.value.find { it.id == _activeSessionId.value } ?: return
    val hist = session.commandHistory
    if (hist.isEmpty()) return
    val currentIdx = _historyCursor.value
    val nextIdx =
      if (up) {
        if (currentIdx == -1) hist.lastIndex else (currentIdx - 1).coerceAtLeast(0)
      } else {
        if (currentIdx == -1) -1 else if (currentIdx >= hist.lastIndex) -1 else currentIdx + 1
      }
    _historyCursor.value = nextIdx
    _inputBuffer.value = if (nextIdx == -1) "" else hist[nextIdx]
  }

  fun interruptActiveProcess() {
    val sessionId = _activeSessionId.value
    val sock = activeSockets.remove(sessionId)
    val ssh = activeSshClients.remove(sessionId)
    when {
      sock != null -> try { sock.close() } catch (_: Exception) {}
      ssh != null -> try { ssh.close() } catch (_: Exception) {}
      else -> repository.closeShellDaemon(sessionId)
    }
    _sessions.update { list ->
      list.map { if (it.id == sessionId) it.copy(isExecuting = false) else it }
    }
    appendLineToSession(sessionId, "^C", TerminalLineKind.WARNING)
  }

  fun submitCommand(commandOverride: String? = null) {
    val raw = (commandOverride ?: _inputBuffer.value).trim()
    if (commandOverride == null) _inputBuffer.value = ""
    _historyCursor.value = -1

    val sessionId = _activeSessionId.value
    val liveSsh = activeSshClients[sessionId]
    if (liveSsh != null && liveSsh.isConnected && commandOverride == null) {
      viewModelScope.launch(Dispatchers.IO) {
        try {
          liveSsh.sendChannelData("$raw\n")
          appendLineToSession(sessionId, "ssh> $raw", TerminalLineKind.COMMAND)
        } catch (e: Exception) {
          appendLineToSession(sessionId, "ssh write error: ${e.message}", TerminalLineKind.ERROR)
        }
      }
      return
    }

    val liveSocket = activeSockets[sessionId]
    if (liveSocket != null && !liveSocket.isClosed && commandOverride == null) {
      viewModelScope.launch(Dispatchers.IO) {
        try {
          liveSocket.getOutputStream().write("$raw\n".toByteArray())
          liveSocket.getOutputStream().flush()
          appendLineToSession(sessionId, "> $raw", TerminalLineKind.COMMAND)
        } catch (e: Exception) {
          appendLineToSession(sessionId, "socket write error: ${e.message}", TerminalLineKind.ERROR)
        }
      }
      return
    }

    val currentSession = _sessions.value.find { it.id == sessionId } ?: return
    if (currentSession.isExecuting && commandOverride == null) {
      viewModelScope.launch(Dispatchers.IO) {
        repository.getOrCreateShellDaemon(sessionId, currentSession.environment).sendRawInput(raw)
        appendLineToSession(sessionId, raw, TerminalLineKind.COMMAND)
      }
      return
    }

    if (raw.isEmpty()) return
    val promptPrefix = formatPromptPrefix(currentSession)

    if (raw.equals("jobs", ignoreCase = true)) {
      _sessions.update { list ->
        list.map { s ->
          if (s.id != sessionId) s
          else {
            val activeList =
              if (backgroundJobs.isEmpty()) listOf(TerminalLine(nextLineId(), "No active background jobs.", TerminalLineKind.INFO))
              else backgroundJobs.values.sortedBy { it.id }.map {
                TerminalLine(nextLineId(), "[${it.id}]+  Running    ${it.command} &", TerminalLineKind.OUTPUT)
              }
            s.copy(
              lines = (s.lines + TerminalLine(nextLineId(), "$promptPrefix $raw", TerminalLineKind.COMMAND) + activeList).takeLast(500),
              commandHistory = (s.commandHistory + raw).takeLast(60),
            )
          }
        }
      }
      return
    }

    if (raw.startsWith("kill ", ignoreCase = true)) {
      val idToken = raw.substringAfter("kill").trim().removePrefix("%").toIntOrNull()
      val bg = idToken?.let { backgroundJobs.remove(it) }
      val msg =
        if (bg != null) {
          bg.job.cancel()
          "[${bg.id}] Killed    ${bg.command}" to TerminalLineKind.WARNING
        } else {
          "kill: job '${raw.substringAfter("kill").trim()}' not found (run 'jobs')" to TerminalLineKind.ERROR
        }
      _sessions.update { list ->
        list.map { s ->
          if (s.id != sessionId) s
          else s.copy(
            lines = (s.lines + TerminalLine(nextLineId(), "$promptPrefix $raw", TerminalLineKind.COMMAND) + TerminalLine(nextLineId(), msg.first, msg.second)).takeLast(500),
            commandHistory = (s.commandHistory + raw).takeLast(60),
          )
        }
      }
      return
    }

    if (raw.endsWith("&") && !raw.endsWith("&&")) {
      val bgCmd = raw.dropLast(1).trim()
      if (bgCmd.isNotEmpty()) {
        val jobId = bgJobIdGen.getAndIncrement().toInt()
        _sessions.update { list ->
          list.map { s ->
            if (s.id != sessionId) s
            else s.copy(
              lines = (s.lines + TerminalLine(nextLineId(), "$promptPrefix $raw", TerminalLineKind.COMMAND) + TerminalLine(nextLineId(), "[$jobId] Started background: $bgCmd", TerminalLineKind.INFO)).takeLast(500),
              commandHistory = (s.commandHistory + raw).takeLast(60),
            )
          }
        }
        val bgJob =
          viewModelScope.launch(Dispatchers.IO) {
            try {
              when (val res = repository.executeCommand(bgCmd, currentSession.environment, currentSession.workingDir)) {
                is Sa4cEnvironmentRepository.CommandResult.Immediate -> {
                  res.outputLines.forEach { (txt, kind) -> appendLineToSession(sessionId, txt, kind) }
                }
                is Sa4cEnvironmentRepository.CommandResult.PersistentShell -> {
                  val daemon = repository.getOrCreateShellDaemon("${sessionId}_bg_$jobId", currentSession.environment)
                  daemon.runCommandStreaming(res.command, currentSession.environment) { line ->
                    appendLineToSession(sessionId, line, TerminalLineKind.OUTPUT)
                  }
                  repository.closeShellDaemon("${sessionId}_bg_$jobId")
                }
                else -> {}
              }
              appendLineToSession(sessionId, "[$jobId]+ Done    $bgCmd", TerminalLineKind.SUCCESS)
            } finally {
              backgroundJobs.remove(jobId)
              refreshWorkspaceFiles()
            }
          }
        backgroundJobs[jobId] = BgJob(jobId, bgCmd, bgJob)
        return
      }
    }

    _sessions.update { list ->
      list.map { s ->
        if (s.id == sessionId) {
          s.copy(
            lines =
              (s.lines + TerminalLine(nextLineId(), "$promptPrefix $raw", TerminalLineKind.COMMAND))
                .takeLast(500),
            commandHistory = (s.commandHistory + raw).takeLast(60),
            isExecuting = true,
          )
        } else s
      }
    }

    viewModelScope.launch {
      when (
        val result =
          repository.executeCommand(raw, currentSession.environment, currentSession.workingDir)
      ) {
        is Sa4cEnvironmentRepository.CommandResult.Immediate -> {
          _sessions.update { list ->
            list.map { s ->
              if (s.id != sessionId) return@map s
              if (result.clearScreen) return@map s.copy(lines = emptyList(), isExecuting = false)
              val newLines =
                result.outputLines.map { (txt, kind) -> TerminalLine(nextLineId(), txt, kind) }
              val nextEnv = result.switchEnvironment ?: s.environment
              val nextTitle = if (result.switchEnvironment != null) nextEnv.shortName else s.title
              s.copy(
                environment = nextEnv,
                title = nextTitle,
                workingDir = result.newWorkingDir ?: s.workingDir,
                lines = (s.lines + newLines).takeLast(500),
                isExecuting = false,
              )
            }
          }
          if (result.openNanoPath != null) {
            _nanoTargetPath.value = result.openNanoPath
            _nanoContent.value = repository.readWorkspaceFile(result.openNanoPath)
          }
          if (result.openHtop) {
            refreshTelemetry()
            _htopActive.value = true
          }
          if (result.openDesktop) {
            refreshTelemetry()
            _desktopBridgeActive.value = true
          }
          if (result.toggleSplitPane) {
            toggleSplitPane()
          }
          if (result.openPagerTitle != null && result.openPagerLines != null) {
            _pagerTitle.value = result.openPagerTitle
            _pagerLines.value = result.openPagerLines
          }
          refreshWorkspaceFiles()
        }
        is Sa4cEnvironmentRepository.CommandResult.PersistentShell -> {
          withContext(Dispatchers.IO) {
            try {
              val daemon =
                repository.getOrCreateShellDaemon(sessionId, currentSession.environment)
              val exitCode =
                daemon.runCommandStreaming(result.command, currentSession.environment) { line ->
                  appendLineToSession(sessionId, line, TerminalLineKind.OUTPUT)
                }
              if (exitCode != 0) {
                appendLineToSession(sessionId, "[exit $exitCode]", TerminalLineKind.WARNING)
              }
            } catch (e: Exception) {
              appendLineToSession(sessionId, "Shell error: ${e.message}", TerminalLineKind.ERROR)
            } finally {
              _sessions.update { list ->
                list.map { if (it.id == sessionId) it.copy(isExecuting = false) else it }
              }
              refreshWorkspaceFiles()
            }
          }
        }
        is Sa4cEnvironmentRepository.CommandResult.TcpStream -> {
          val sock = result.socket
          activeSockets[sessionId] = sock
          appendLineToSession(
            sessionId,
            "Connected to ${result.host}:${result.port} (type input or tap Stop to close)",
            TerminalLineKind.SUCCESS,
          )
          withContext(Dispatchers.IO) {
            try {
              BufferedReader(InputStreamReader(sock.getInputStream())).use { rdr ->
                var line: String? = rdr.readLine()
                while (line != null && !sock.isClosed) {
                  appendLineToSession(sessionId, line, TerminalLineKind.OUTPUT)
                  line = rdr.readLine()
                }
              }
            } catch (_: Exception) {
            } finally {
              activeSockets.remove(sessionId)
              try {
                sock.close()
              } catch (_: Exception) {
              }
              _sessions.update { list ->
                list.map { if (it.id == sessionId) it.copy(isExecuting = false) else it }
              }
              appendLineToSession(sessionId, "[Connection closed]", TerminalLineKind.INFO)
            }
          }
        }
        is Sa4cEnvironmentRepository.CommandResult.SshStream -> {
          val client = result.client
          activeSshClients[sessionId] = client
          appendLineToSession(
            sessionId,
            "Encrypted SSH-2 PTY active (${result.username}@${result.host}:${result.port})",
            TerminalLineKind.SUCCESS,
          )
          withContext(Dispatchers.IO) {
            try {
              client.readLoop { chunk ->
                val clean = chunk.replace("\r\n", "\n").replace("\r", "")
                clean.lines().filter { it.isNotEmpty() }.forEach { line ->
                  appendLineToSession(sessionId, line, TerminalLineKind.OUTPUT)
                }
              }
            } finally {
              activeSshClients.remove(sessionId)
              client.close()
              _sessions.update { list ->
                list.map { if (it.id == sessionId) it.copy(isExecuting = false) else it }
              }
              appendLineToSession(sessionId, "[SSH session closed]", TerminalLineKind.INFO)
            }
          }
        }
      }
    }
  }

  private fun appendLineToSession(sessionId: String, text: String, kind: TerminalLineKind) {
    _sessions.update { list ->
      list.map { s ->
        if (s.id == sessionId) {
          s.copy(lines = (s.lines + TerminalLine(nextLineId(), text, kind)).takeLast(500))
        } else s
      }
    }
  }

  fun formatPromptPrefix(session: TerminalSession): String {
    val env = session.environment
    return if (env.id.startsWith("win")) {
      "PS ${session.workingDir}>"
    } else {
      "${env.promptUser}@${env.promptHost}:${session.workingDir}$"
    }
  }

  fun clearActiveSession() {
    val id = _activeSessionId.value
    _sessions.update { list ->
      list.map { if (it.id == id) it.copy(lines = emptyList()) else it }
    }
  }

  fun selectSession(sessionId: String) {
    if (_splitPaneSessionId.value == sessionId) {
      _splitPaneSessionId.value = _activeSessionId.value
    }
    _activeSessionId.value = sessionId
    _historyCursor.value = -1
  }

  fun toggleSplitPane() {
    if (_splitPaneSessionId.value != null) {
      _splitPaneSessionId.value = null
      return
    }
    val activeId = _activeSessionId.value
    val existingOther = _sessions.value.firstOrNull { it.id != activeId }
    if (existingOther != null) {
      _splitPaneSessionId.value = existingOther.id
    } else {
      val paneSession = createInitialSession(OsEnvironmentType.SA4C_NATIVE)
      _sessions.update { it + paneSession }
      _splitPaneSessionId.value = paneSession.id
      if (backgroundServiceEnabled.value) {
        Sa4cSessionService.start(appContext, _sessions.value.size, wakeLock = true)
      }
    }
  }

  fun openNewSession(env: OsEnvironmentType = OsEnvironmentType.SA4C_NATIVE) {
    val newSession = createInitialSession(env)
    _sessions.update { it + newSession }
    _activeSessionId.value = newSession.id
    if (backgroundServiceEnabled.value) {
      Sa4cSessionService.start(appContext, _sessions.value.size, wakeLock = true)
    }
  }

  fun closeSession(sessionId: String) {
    activeSockets.remove(sessionId)?.close()
    activeSshClients.remove(sessionId)?.close()
    repository.closeShellDaemon(sessionId)
    val current = _sessions.value
    if (current.size <= 1) return
    val updated = current.filterNot { it.id == sessionId }
    _sessions.value = updated
    if (_splitPaneSessionId.value == sessionId || updated.size <= 1) {
      _splitPaneSessionId.value = null
    }
    if (_activeSessionId.value == sessionId) {
      _activeSessionId.value = updated.last().id
    }
  }

  // TUI & Focus Overlays
  fun updateNanoContent(text: String) {
    _nanoContent.value = text
  }

  fun saveNanoFile() {
    val path = _nanoTargetPath.value ?: return
    val ok = repository.writeWorkspaceFile(path, _nanoContent.value)
    _snackbarMessage.value = if (ok) "Saved ~/$path" else "Unable to save file"
    refreshWorkspaceFiles()
  }

  fun closeNano() {
    _nanoTargetPath.value = null
    _nanoContent.value = ""
  }

  fun closeHtop() {
    _htopActive.value = false
  }

  fun openHtop() {
    refreshTelemetry()
    _htopActive.value = true
  }

  fun openDesktopBridge() {
    refreshTelemetry()
    _desktopBridgeActive.value = true
  }

  fun closeDesktopBridge() {
    _desktopBridgeActive.value = false
  }

  fun closePager() {
    _pagerTitle.value = null
    _pagerLines.value = emptyList()
  }

  fun toggleFocusMode() {
    _focusMode.update { !it }
  }

  suspend fun probeVnc(host: String, port: Int): String = repository.probeVncEndpoint(host, port)

  // SAF External Folder Mount
  fun onSafFolderPicked(uri: Uri) {
    viewModelScope.launch {
      repository.saveSafTreeUri(uri)
      _safEntries.value = repository.listSafEntries(uri.toString())
      _snackbarMessage.value = "External folder mounted via Storage Access Framework"
    }
  }

  fun importSafEntry(entry: SafEntry) {
    val uriStr = safTreeUri.value ?: return
    if (entry.isDirectory) return
    viewModelScope.launch {
      val dest = repository.importSafFileToShared(uriStr, entry)
      refreshWorkspaceFiles()
      _snackbarMessage.value = "Imported to $dest"
    }
  }

  fun exportFileToSaf(file: WorkspaceFile) {
    val uriStr = safTreeUri.value ?: return
    if (file.isDirectory) return
    viewModelScope.launch {
      val ok = repository.exportWorkspaceFileToSaf(uriStr, file.relativePath)
      _safEntries.value = repository.listSafEntries(uriStr)
      _snackbarMessage.value = if (ok) "Exported ${file.name} to external folder" else "Export failed"
    }
  }

  fun setBackgroundServiceEnabled(enabled: Boolean) {
    viewModelScope.launch {
      repository.setBackgroundServiceEnabled(enabled)
      if (enabled) {
        Sa4cSessionService.start(appContext, _sessions.value.size, wakeLock = true)
        _snackbarMessage.value = "Background Session Service & WakeLock active"
      } else {
        Sa4cSessionService.stop(appContext)
        _snackbarMessage.value = "Background Session Service stopped"
      }
    }
  }

  fun selectManagerFilter(manager: PackageManagerType?) {
    _selectedManager.value = manager
  }

  fun selectCategoryFilter(category: PackageCategory) {
    _selectedCategory.value = category
  }

  fun updatePackageQuery(query: String) {
    _packageQuery.value = query
  }

  fun togglePackageInstall(pkg: PackageItem) {
    val isCurrentlyInstalled = pkg.id in installedPackageIds.value
    viewModelScope.launch {
      repository.setPackageInstalled(pkg.id, !isCurrentlyInstalled)
      _snackbarMessage.value =
        if (!isCurrentlyInstalled) "Installed ${pkg.name} (${pkg.manager.displayName})"
        else "Removed ${pkg.name}"
    }
  }

  fun runUpdateAllInTerminal() {
    submitCommand("pkg update && pkg upgrade")
  }

  fun toggleSystemInstall(system: SystemProfile) {
    val installed = system.id in installedSystemIds.value
    viewModelScope.launch {
      repository.setSystemInstalled(system.id, !installed)
      _snackbarMessage.value =
        if (!installed) "${system.name} provisioned locally" else "${system.name} removed"
    }
  }

  fun launchSystemInTerminal(system: SystemProfile) {
    viewModelScope.launch {
      if (system.id !in installedSystemIds.value) {
        repository.setSystemInstalled(system.id, true)
      }
      repository.setSystemRunning(system.id, true)
      openNewSession(system.envType)
      _snackbarMessage.value = "${system.name}: simulated sandbox (real Linux: Alpine, Ubuntu, Debian, Kali in the Shell tab)"
    }
  }

  fun stopSystem(system: SystemProfile) {
    viewModelScope.launch {
      repository.setSystemRunning(system.id, false)
      _snackbarMessage.value = "Stopped ${system.name}"
    }
  }

  fun refreshWorkspaceFiles() {
    _workspaceFiles.value = repository.listWorkspaceFiles(_workspaceSubPath.value)
  }

  fun navigateWorkspaceUp() {
    val cur = _workspaceSubPath.value
    if (cur.isBlank()) return
    _workspaceSubPath.value = cur.substringBeforeLast('/', "")
    refreshWorkspaceFiles()
  }

  fun openFileForEditing(file: WorkspaceFile) {
    if (file.isDirectory) {
      _workspaceSubPath.value = file.relativePath
      refreshWorkspaceFiles()
    } else {
      _editingFilePath.value = file.relativePath
      _editingFileContent.value = repository.readWorkspaceFile(file.relativePath)
    }
  }

  fun updateEditingContent(newContent: String) {
    _editingFileContent.value = newContent
  }

  fun saveEditingFile() {
    val path = _editingFilePath.value ?: return
    val ok = repository.writeWorkspaceFile(path, _editingFileContent.value)
    _snackbarMessage.value = if (ok) "Saved ~/$path" else "Failed to save file"
    refreshWorkspaceFiles()
  }

  fun closeEditor() {
    _editingFilePath.value = null
    _editingFileContent.value = ""
  }

  fun createWorkspaceFile(fileName: String) {
    val clean = fileName.trim()
    if (clean.isEmpty()) return
    val base = _workspaceSubPath.value
    val rel = if (base.isBlank()) clean else "$base/$clean"
    repository.writeWorkspaceFile(rel, "# Created in SA4C-TERMINAL\n")
    refreshWorkspaceFiles()
    _snackbarMessage.value = "Created ~/$rel"
  }

  fun createWorkspaceFolder(folderName: String) {
    val clean = folderName.trim()
    if (clean.isEmpty()) return
    val base = _workspaceSubPath.value
    val rel = if (base.isBlank()) clean else "$base/$clean"
    repository.createWorkspaceFolder(rel)
    refreshWorkspaceFiles()
    _snackbarMessage.value = "Created folder ~/$rel"
  }

  fun deleteWorkspaceEntry(file: WorkspaceFile) {
    repository.deleteWorkspaceEntry(file.relativePath)
    refreshWorkspaceFiles()
    _snackbarMessage.value = "Deleted ${file.name}"
  }

  fun setDarkTheme(enabled: Boolean) {
    viewModelScope.launch { repository.setDarkTheme(enabled) }
  }

  fun setShowExtraKeys(enabled: Boolean) {
    viewModelScope.launch { repository.setShowExtraKeys(enabled) }
  }

  fun setFontSize(size: Float) {
    viewModelScope.launch { repository.setFontSize(size) }
  }

  fun refreshTelemetry() {
    _telemetry.value = repository.getDeviceTelemetry()
  }

  fun consumeSnackbar() {
    _snackbarMessage.value = null
  }

  override fun onCleared() {
    backgroundJobs.values.forEach { it.job.cancel() }
    backgroundJobs.clear()
    activeSockets.values.forEach { try { it.close() } catch (_: Exception) {} }
    activeSockets.clear()
    activeSshClients.values.forEach { try { it.close() } catch (_: Exception) {} }
    activeSshClients.clear()
    _sessions.value.forEach { repository.closeShellDaemon(it.id) }
    super.onCleared()
  }
}
