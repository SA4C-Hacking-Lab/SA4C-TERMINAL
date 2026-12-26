package com.example.blackhat.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.blackhat.data.OsintDatabase
import com.example.blackhat.data.ScanHistoryEntity
import com.example.blackhat.data.SettingsStore
import com.example.blackhat.engine.OsintOrchestrator
import com.example.blackhat.engine.WorkspaceShellEngine
import com.example.blackhat.model.AppLanguage
import com.example.blackhat.model.AppSettings
import com.example.blackhat.model.AppThemeMode
import com.example.blackhat.model.DohProvider
import com.example.blackhat.model.OsintCategory
import com.example.blackhat.model.OsintExecutionState
import com.example.blackhat.model.OsintReport
import com.example.blackhat.model.OsintToolCatalog
import com.example.blackhat.model.OsintToolId
import com.example.blackhat.model.OsintToolMeta
import com.example.blackhat.model.ScanMode
import com.example.blackhat.model.TerminalLine
import com.example.blackhat.model.TerminalLineType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val settingsStore = SettingsStore(application)
    private val historyDao = OsintDatabase.getInstance(application).scanHistoryDao()
    private val orchestrator = OsintOrchestrator(application)
    private val shellEngine = WorkspaceShellEngine(application)

    val settings: StateFlow<AppSettings> = settingsStore.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppSettings(),
    )

    val history: StateFlow<List<ScanHistoryEntity>> = historyDao.observeRecent().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    private val _selectedCategory = MutableStateFlow<OsintCategory?>(null)
    val selectedCategory: StateFlow<OsintCategory?> = _selectedCategory.asStateFlow()

    private val _quickReconTarget = MutableStateFlow("")
    val quickReconTarget: StateFlow<String> = _quickReconTarget.asStateFlow()

    private val _selectedTool = MutableStateFlow(OsintToolCatalog.byId(OsintToolId.DNS_LOOKUP))
    val selectedTool: StateFlow<OsintToolMeta> = _selectedTool.asStateFlow()

    private val _selectedScanMode = MutableStateFlow(ScanMode.ACTIVE)
    val selectedScanMode: StateFlow<ScanMode> = _selectedScanMode.asStateFlow()

    private val _toolTargetInput = MutableStateFlow("")
    val toolTargetInput: StateFlow<String> = _toolTargetInput.asStateFlow()

    private val _executionState = MutableStateFlow<OsintExecutionState>(OsintExecutionState.Idle)
    val executionState: StateFlow<OsintExecutionState> = _executionState.asStateFlow()

    private val lineIdCounter = AtomicLong(1L)
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _terminalLines = MutableStateFlow(initialTerminalBanner())
    val terminalLines: StateFlow<List<TerminalLine>> = _terminalLines.asStateFlow()

    private val _terminalCommandHistory = MutableStateFlow<List<String>>(emptyList())
    val terminalCommandHistory: StateFlow<List<String>> = _terminalCommandHistory.asStateFlow()

    private val _isTerminalBusy = MutableStateFlow(false)
    val isTerminalBusy: StateFlow<Boolean> = _isTerminalBusy.asStateFlow()

    private val _promptPath = MutableStateFlow(shellEngine.promptPath())
    val promptPath: StateFlow<String> = _promptPath.asStateFlow()

    private var activeTerminalJob: Job? = null

    fun selectCategory(category: OsintCategory?) {
        _selectedCategory.value = category
    }

    fun updateQuickReconTarget(value: String) {
        _quickReconTarget.value = value
    }

    fun selectScanMode(mode: ScanMode) {
        _selectedScanMode.value = mode
    }

    fun openTool(tool: OsintToolMeta, prefillTarget: String? = null) {
        _selectedTool.value = tool
        _toolTargetInput.value = when {
            !prefillTarget.isNullOrBlank() -> prefillTarget
            !tool.requiresTarget -> ""
            else -> ""
        }
        _executionState.value = OsintExecutionState.Idle
    }

    fun updateToolTarget(value: String) {
        _toolTargetInput.value = value
    }

    fun fillSampleTarget() {
        val tool = _selectedTool.value
        _toolTargetInput.value = if (tool.requiresTarget) tool.defaultSampleTarget else ""
    }

    fun executeSelectedTool() {
        val tool = _selectedTool.value
        val mode = _selectedScanMode.value
        val target = if (tool.requiresTarget) _toolTargetInput.value.trim() else "self"
        if (tool.requiresTarget && target.isEmpty()) {
            _executionState.value = OsintExecutionState.Error(
                toolTitle = tool.titleEn,
                target = "",
                message = "Target cannot be empty. Enter a valid input or tap Sample.",
            )
            return
        }

        viewModelScope.launch {
            _executionState.value = OsintExecutionState.Running(
                toolTitle = tool.titleEn,
                target = target,
                progressText = "Running ${tool.titleEn} (${mode.labelEn}) against $target...",
            )
            runCatching {
                orchestrator.runTool(tool.id, target, settings.value, mode = mode)
            }.onSuccess { report ->
                _executionState.value = OsintExecutionState.Success(report)
                saveReportToHistory(report, source = "GUI")
            }.onFailure { err ->
                _executionState.value = OsintExecutionState.Error(
                    toolTitle = tool.titleEn,
                    target = target,
                    message = err.message ?: "Network lookup failed.",
                )
            }
        }
    }

    fun executeFullRecon(rawTarget: String, mode: ScanMode = ScanMode.ACTIVE) {
        val target = rawTarget.trim()
        if (target.isEmpty()) {
            _executionState.value = OsintExecutionState.Error(
                toolTitle = "Full Recon",
                target = "",
                message = "Enter a domain or host (e.g. github.com) to run Recon.",
            )
            return
        }
        _selectedTool.value = OsintToolCatalog.byId(OsintToolId.DNS_LOOKUP)
        _selectedScanMode.value = mode
        _toolTargetInput.value = target

        val modCount = if (mode == ScanMode.DEEP) 11 else 6
        viewModelScope.launch {
            _executionState.value = OsintExecutionState.Running(
                toolTitle = if (mode == ScanMode.DEEP) "Deep Recon Pipeline" else "Full Passive Recon",
                target = target,
                progressText = "Correlating $modCount OSINT intelligence modules on $target...",
            )
            runCatching {
                orchestrator.runFullDomainRecon(target, settings.value, mode)
            }.onSuccess { report ->
                _executionState.value = OsintExecutionState.Success(report)
                saveReportToHistory(report, source = "GUI")
            }.onFailure { err ->
                _executionState.value = OsintExecutionState.Error(
                    toolTitle = "Full Recon",
                    target = target,
                    message = err.message ?: "Recon pipeline failed.",
                )
            }
        }
    }

    fun cancelTerminalTask() {
        val job = activeTerminalJob
        if (job != null && job.isActive) {
            job.cancel(CancellationException("Interrupted by user (Ctrl+C)"))
            appendTerminalLine(TerminalLineType.WARN, "^C  Operation cancelled.")
            _isTerminalBusy.value = false
        }
    }

    fun autocompleteTerminalInput(current: String): String {
        val trimmed = current.trimStart()
        val allCmds = listOf(
            "recon", "deeprecon", "theharvester", "dns", "dig", "nslookup", "whois", "rdap",
            "subdomains", "sublist3r", "crt", "dnssec", "emailsec", "ipinfo", "bgp", "ports",
            "nmap", "ping", "myip", "headers", "curl", "ssl", "openssl", "techstack", "whatweb",
            "webmeta", "wayback", "user", "sherlock", "email", "mac", "hash", "base64", "hex",
            "neofetch", "sysinfo", "pkg", "ls", "cd", "cat", "head", "tail", "wc", "mkdir",
            "touch", "rm", "pwd", "uname", "id", "whoami", "ip", "getprop", "history", "clear", "help",
        )
        if (!trimmed.contains(" ")) {
            val match = allCmds.firstOrNull { it.startsWith(trimmed, ignoreCase = true) }
            return if (match != null) "$match " else current
        }
        val lastToken = trimmed.substringAfterLast(" ")
        val fileMatch = shellEngine.listWorkspaceFiles().firstOrNull {
            it.startsWith(lastToken, ignoreCase = true)
        }
        return if (fileMatch != null) {
            trimmed.substringBeforeLast(" ") + " " + fileMatch.trimEnd('/')
        } else {
            current
        }
    }

    fun submitTerminalCommand(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty() || _isTerminalBusy.value) return

        _terminalCommandHistory.value = (_terminalCommandHistory.value + trimmed).takeLast(40)
        appendTerminalLine(TerminalLineType.COMMAND, "sa4c@blackhatl:${_promptPath.value}$ $trimmed")

        // Parse optional output redirection (> or >>)
        var redirectFile: String? = null
        var appendMode = false
        var commandAndPipe = trimmed

        if (trimmed.contains(" >> ")) {
            commandAndPipe = trimmed.substringBefore(" >> ").trim()
            redirectFile = trimmed.substringAfter(" >> ").trim().split(Regex("\\s+")).firstOrNull()
            appendMode = true
        } else if (trimmed.contains(" > ")) {
            commandAndPipe = trimmed.substringBefore(" > ").trim()
            redirectFile = trimmed.substringAfter(" > ").trim().split(Regex("\\s+")).firstOrNull()
            appendMode = false
        }

        // Parse optional pipe (| grep [-i] pattern)
        val pipeSplit = commandAndPipe.split("|", limit = 2)
        val mainCmdStr = pipeSplit[0].trim()
        val pipeFilterStr = pipeSplit.getOrNull(1)?.trim()

        val parts = mainCmdStr.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        val cmd = parts.firstOrNull()?.lowercase(Locale.US).orEmpty()
        val arg1 = parts.getOrNull(1).orEmpty()
        val arg2 = parts.getOrNull(2)

        when (cmd) {
            "clear", "cls" -> {
                clearTerminal()
                return
            }
            "help", "?" -> {
                printTerminalHelp()
                return
            }
            "about", "banner" -> {
                _terminalLines.value = _terminalLines.value + initialTerminalBanner()
                return
            }
            "history" -> {
                val items = history.value.take(15)
                if (items.isEmpty()) {
                    appendTerminalLine(TerminalLineType.WARN, "[!] No saved reconnaissance logs yet.")
                } else {
                    val out = buildString {
                        appendLine("[*] Recent Reconnaissance Logs (${items.size}):")
                        items.forEachIndexed { idx, item ->
                            appendLine("  ${idx + 1}. [${item.source}] ${item.toolTitle} -> ${item.target} (${item.durationMs}ms)")
                        }
                    }.trimEnd()
                    deliverOutput(out, pipeFilterStr, redirectFile, appendMode)
                }
                return
            }
        }

        if (shellEngine.isShellBuiltin(cmd)) {
            activeTerminalJob = viewModelScope.launch {
                _isTerminalBusy.value = true
                val (ok, output) = shellEngine.executeBuiltin(parts)
                _promptPath.value = shellEngine.promptPath()
                if (ok) {
                    deliverOutput(output, pipeFilterStr, redirectFile, appendMode)
                } else {
                    appendTerminalLine(TerminalLineType.ERROR, "[-] $output")
                }
                _isTerminalBusy.value = false
            }
            return
        }

        if (cmd == "recon" || cmd == "deeprecon" || cmd == "theharvester") {
            if (arg1.isEmpty()) {
                appendTerminalLine(TerminalLineType.ERROR, "[-] Usage: $cmd <domain>")
                return
            }
            val mode = if (cmd == "deeprecon") ScanMode.DEEP else ScanMode.ACTIVE
            runAsyncTerminalTask("Running ${if (mode == ScanMode.DEEP) "11-module Deep Recon" else "Full Recon"} on $arg1...", pipeFilterStr, redirectFile, appendMode) {
                val report = orchestrator.runFullDomainRecon(arg1, settings.value, mode)
                saveReportToHistory(report, source = "CLI")
                report
            }
            return
        }

        val toolId = orchestrator.findToolByCommand(cmd)
        if (toolId == null) {
            appendTerminalLine(
                TerminalLineType.ERROR,
                "[-] Command '$cmd' not found. Type 'help' or 'pkg list' to view available OSINT & shell commands.",
            )
            return
        }

        val meta = OsintToolCatalog.byId(toolId)
        val rawArgText = parts.drop(1).joinToString(" ").trim()
        if (meta.requiresTarget && rawArgText.isEmpty()) {
            appendTerminalLine(
                TerminalLineType.ERROR,
                "[-] Usage: ${meta.cliCommand} <target>  (e.g. ${meta.cliCommand} ${meta.defaultSampleTarget})",
            )
            return
        }

        val target = when {
            !meta.requiresTarget -> "self"
            toolId == OsintToolId.HASH_TOOLKIT -> rawArgText
            else -> arg1
        }
        val mode = if (parts.any { it.equals("--deep", true) || it.equals("-deep", true) }) {
            ScanMode.DEEP
        } else {
            ScanMode.ACTIVE
        }

        runAsyncTerminalTask("Executing ${meta.cliCommand} -> $target (${mode.labelEn})...", pipeFilterStr, redirectFile, appendMode) {
            val report = orchestrator.runTool(toolId, target, settings.value, mode = mode, extraDnsType = arg2)
            saveReportToHistory(report, source = "CLI")
            report
        }
    }

    private fun runAsyncTerminalTask(
        statusMsg: String,
        pipeFilter: String?,
        redirectFile: String?,
        appendMode: Boolean,
        block: suspend () -> OsintReport,
    ) {
        activeTerminalJob = viewModelScope.launch {
            _isTerminalBusy.value = true
            appendTerminalLine(TerminalLineType.INFO, "[*] $statusMsg")
            try {
                val report = block()
                appendTerminalLine(
                    TerminalLineType.SUCCESS,
                    "[+] Completed ${report.toolTitle} in ${report.durationMs}ms — ${report.summary}",
                )
                deliverOutput(report.rawText, pipeFilter, redirectFile, appendMode)
            } catch (_: CancellationException) {
                // Already handled in cancelTerminalTask
            } catch (err: Exception) {
                appendTerminalLine(TerminalLineType.ERROR, "[-] Error: ${err.message ?: "Request failed"}")
            }
            _isTerminalBusy.value = false
        }
    }

    private fun deliverOutput(
        rawText: String,
        pipeFilter: String?,
        redirectFile: String?,
        appendMode: Boolean,
    ) {
        var processed = rawText
        if (!pipeFilter.isNullOrBlank()) {
            val pipeParts = pipeFilter.split(Regex("\\s+"))
            if (pipeParts.firstOrNull()?.equals("grep", true) == true) {
                val pattern = pipeParts.drop(1).filterNot { it.startsWith("-") }.joinToString(" ")
                if (pattern.isNotEmpty()) {
                    val matched = rawText.lines().filter { it.contains(pattern, ignoreCase = true) }
                    processed = if (matched.isEmpty()) "(grep: 0 lines matched '$pattern')" else matched.joinToString("\n")
                }
            } else if (pipeParts.firstOrNull()?.equals("head", true) == true) {
                processed = rawText.lines().take(15).joinToString("\n")
            } else if (pipeParts.firstOrNull()?.equals("wc", true) == true) {
                processed = "Lines: ${rawText.lines().size}, Chars: ${rawText.length}"
            }
        }

        if (!redirectFile.isNullOrBlank()) {
            runCatching {
                val saved = shellEngine.saveTextToFile(redirectFile, processed, appendMode)
                appendTerminalLine(TerminalLineType.SUCCESS, "[+] Saved output (${processed.length} bytes) -> ${saved.name}")
            }.onFailure {
                appendTerminalLine(TerminalLineType.ERROR, "[-] Failed to write $redirectFile: ${it.message}")
            }
        } else {
            processed.lines().forEach { line ->
                appendTerminalLine(TerminalLineType.OUTPUT, line)
            }
        }
    }

    fun clearTerminal() {
        _terminalLines.value = listOf(
            TerminalLine(
                id = lineIdCounter.getAndIncrement(),
                timestamp = timeFmt.format(Date()),
                type = TerminalLineType.INFO,
                text = "[*] Terminal buffer cleared. Type 'help' or 'neofetch'.",
            )
        )
    }

    fun getFullTerminalText(): String =
        _terminalLines.value.joinToString("\n") { it.text }

    private fun printTerminalHelp() {
        val helpLines = listOf(
            "BlackHatL OSINT & Termux/Kali-Style Shell Reference:",
            "  [PIPELINES & DEEP RECON]",
            "    recon <domain>          6-module passive recon dossier",
            "    deeprecon <domain>      11-module deep recon (BGP+DNSSEC+Wayback+CT)",
            "    <cmd> | grep <word>     Filter output lines using Unix pipe",
            "    <cmd> > file.txt        Save scan output to workspace file",
            "  [19 OSINT COMMANDS]",
            "    dig/dns <domain> [type] DoH DNS records (--deep for SRV/DNSKEY/DS)",
            "    whois/rdap <domain|ip>  Live RDAP registration lookup",
            "    subdomains/sublist3r <d> Certificate Transparency (--deep resolves IPs)",
            "    dnssec <domain>         DNSSEC AD validation & CAA check",
            "    emailsec <domain>       SPF, DMARC & MX posture audit",
            "    ipinfo <ip|domain>      GeoIP, ISP & ASN details",
            "    bgp <ip|asn>            RIPEstat BGP prefixes & origin ASN",
            "    ports/nmap <host>       Service port reachability (--deep = 28 ports)",
            "    ping <host>             Reverse DNS & TCP RTT latency",
            "    myip                    Public IP & active Android network link",
            "    headers/curl <url>      HTTP security header grade",
            "    ssl/openssl <domain>    X.509 certificate & TLS cipher details",
            "    techstack/whatweb <url> CDN, framework, cookie & sitemap audit",
            "    webmeta <url>           HTML title, robots.txt & security.txt",
            "    wayback <domain>        Internet Archive historical URLs",
            "    user/sherlock <name>    Username footprint across 10 platforms",
            "    email <addr>            Email MX & Gravatar OSINT",
            "    mac <mac-addr>          IEEE OUI hardware vendor lookup",
            "    hash <text>             MD5/SHA256/SHA512, hash ID & Base64",
            "  [WORKSPACE & LINUX SHELL]",
            "    neofetch | pkg list     System banner & installed package list",
            "    ls, cd, pwd, cat, head, tail, wc, mkdir, touch, rm, echo",
            "    uname, id, whoami, ip addr, df, free, date, base64, hex, clear",
        )
        helpLines.forEach { appendTerminalLine(TerminalLineType.OUTPUT, it) }
    }

    private fun appendTerminalLine(type: TerminalLineType, text: String) {
        val line = TerminalLine(
            id = lineIdCounter.getAndIncrement(),
            timestamp = timeFmt.format(Date()),
            type = type,
            text = text,
        )
        _terminalLines.value = (_terminalLines.value + line).takeLast(500)
    }

    private fun initialTerminalBanner(): List<TerminalLine> {
        val ts = timeFmt.format(Date())
        return listOf(
            TerminalLine(lineIdCounter.getAndIncrement(), ts, TerminalLineType.BANNER, "╔══════════════════════════════════════════════╗"),
            TerminalLine(lineIdCounter.getAndIncrement(), ts, TerminalLineType.BANNER, "║  BlackHatL v2.0 • SA4C Information Gathering ║"),
            TerminalLine(lineIdCounter.getAndIncrement(), ts, TerminalLineType.BANNER, "║  19 Live OSINT Modules + Workspace Shell     ║"),
            TerminalLine(lineIdCounter.getAndIncrement(), ts, TerminalLineType.BANNER, "╚══════════════════════════════════════════════╝"),
            TerminalLine(lineIdCounter.getAndIncrement(), ts, TerminalLineType.INFO, "[*] Type 'help', 'neofetch', or 'deeprecon github.com' to begin."),
        )
    }

    private suspend fun saveReportToHistory(report: OsintReport, source: String) {
        runCatching {
            historyDao.insert(
                ScanHistoryEntity(
                    toolId = report.toolId.name,
                    toolTitle = report.toolTitle,
                    target = report.target,
                    summary = report.summary,
                    rawReport = report.rawText,
                    durationMs = report.durationMs,
                    timestampMillis = report.timestampMillis,
                    source = source,
                )
            )
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch { historyDao.deleteById(id) }
    }

    fun clearHistory() {
        viewModelScope.launch { historyDao.clearAll() }
    }

    fun setDohProvider(provider: DohProvider) {
        viewModelScope.launch { settingsStore.setDohProvider(provider) }
    }

    fun setTimeoutSeconds(seconds: Int) {
        viewModelScope.launch { settingsStore.setTimeoutSeconds(seconds) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { settingsStore.setThemeMode(mode) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { settingsStore.setLanguage(language) }
    }
}
