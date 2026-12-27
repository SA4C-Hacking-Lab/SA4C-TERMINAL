package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.DeviceTelemetry
import com.example.model.OsEnvironmentType
import com.example.model.TerminalLineKind
import com.example.model.TerminalSession
import com.example.terminal.AnsiTextParser
import com.example.ui.components.DesktopVncBridgeOverlay
import com.example.ui.components.InTerminalHtopOverlay
import com.example.ui.components.InTerminalNanoOverlay
import com.example.ui.components.InTerminalPagerOverlay
import com.example.ui.theme.AmberRoot
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.KaliCrimson
import com.example.ui.theme.PhosphorEmerald
import com.example.ui.theme.WindowsAzure

@Composable
fun TerminalScreen(
  sessions: List<TerminalSession>,
  activeSession: TerminalSession,
  splitPaneSession: TerminalSession?,
  inputBuffer: String,
  ctrlActive: Boolean,
  altActive: Boolean,
  showExtraKeys: Boolean,
  fontSize: Float,
  focusMode: Boolean,
  nanoPath: String?,
  nanoContent: String,
  htopActive: Boolean,
  desktopBridgeActive: Boolean,
  pagerTitle: String?,
  pagerLines: List<String>,
  runningSystemIds: Set<String>,
  telemetry: DeviceTelemetry,
  promptPrefix: String,
  onSelectSession: (String) -> Unit,
  onNewSession: (OsEnvironmentType) -> Unit,
  onCloseSession: (String) -> Unit,
  onToggleSplitPane: () -> Unit,
  onInputChange: (String) -> Unit,
  onSubmitCommand: (String?) -> Unit,
  onExtraKey: (String) -> Unit,
  onInterruptProcess: () -> Unit,
  onClearSession: () -> Unit,
  onChangeFontSize: (Float) -> Unit,
  onToggleFocusMode: () -> Unit,
  onUpdateNanoContent: (String) -> Unit,
  onSaveNano: () -> Unit,
  onCloseNano: () -> Unit,
  onOpenHtop: () -> Unit,
  onCloseHtop: () -> Unit,
  onOpenDesktop: () -> Unit,
  onCloseDesktop: () -> Unit,
  onClosePager: () -> Unit,
  onRefreshTelemetry: () -> Unit,
  onProbeVnc: suspend (String, Int) -> String,
) {
  if (nanoPath != null) {
    BackHandler { onCloseNano() }
    InTerminalNanoOverlay(
      filePath = nanoPath,
      content = nanoContent,
      onContentChange = onUpdateNanoContent,
      onSave = onSaveNano,
      onExit = onCloseNano,
    )
    return
  }

  if (pagerTitle != null) {
    BackHandler { onClosePager() }
    InTerminalPagerOverlay(
      title = pagerTitle,
      lines = pagerLines,
      onExit = onClosePager,
    )
    return
  }

  if (htopActive) {
    BackHandler { onCloseHtop() }
    InTerminalHtopOverlay(
      telemetry = telemetry,
      sessions = sessions,
      runningSystemIds = runningSystemIds,
      onRefresh = onRefreshTelemetry,
      onExit = onCloseHtop,
    )
    return
  }

  if (desktopBridgeActive) {
    BackHandler { onCloseDesktop() }
    DesktopVncBridgeOverlay(
      activeEnvironment = activeSession.environment,
      telemetry = telemetry,
      onProbeVnc = onProbeVnc,
      onQuickTerminalCommand = onSubmitCommand,
      onClose = onCloseDesktop,
    )
    return
  }

  if (focusMode) {
    BackHandler { onToggleFocusMode() }
  }

  var showNewSessionDialog by remember { mutableStateOf(false) }
  var showOverflowMenu by remember { mutableStateOf(false) }
  var showOtherApps by remember { mutableStateOf(false) }
  if (showOtherApps) com.example.update.AppStoreScreen(onClose = { showOtherApps = false })
  var showQuickTray by remember { mutableStateOf(false) }
  var showOutputSearch by remember { mutableStateOf(false) }
  var outputSearchQuery by remember { mutableStateOf("") }
  val context = LocalContext.current
  val haptics = LocalHapticFeedback.current

  Column(
    modifier =
      Modifier.fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
        .imePadding()
  ) {
    // Unified Sleek Header (Single compact row — zero visual clutter)
    Surface(
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 1.dp,
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        LazyRow(
          modifier = Modifier.weight(1f),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          items(sessions, key = { it.id }) { session ->
            val selected = session.id == activeSession.id
            val envColor = environmentAccentColor(session.environment)
            Surface(
              shape = RoundedCornerShape(8.dp),
              color =
                if (selected) MaterialTheme.colorScheme.surfaceContainerHighest
                else Color.Transparent,
              border =
                if (selected) BorderStroke(1.dp, envColor.copy(alpha = 0.65f))
                else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
              modifier =
                Modifier.testTag("session_tab_${session.id}").clickable {
                  onSelectSession(session.id)
                },
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(envColor))
                Text(
                  text = session.title,
                  style = MaterialTheme.typography.labelMedium,
                  color =
                    if (selected) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                )
                if (sessions.size > 1) {
                  Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close ${session.title}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp).clickable { onCloseSession(session.id) },
                  )
                }
              }
            }
          }
        }

        IconButton(
          onClick = { showNewSessionDialog = true },
          modifier = Modifier.size(38.dp).testTag("new_session_button"),
        ) {
          Icon(
            Icons.Default.Add,
            contentDescription = "New session",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
          )
        }

        IconButton(
          onClick = onOpenDesktop,
          modifier = Modifier.size(38.dp).testTag("open_desktop_bridge_button"),
        ) {
          Icon(
            Icons.Default.DesktopWindows,
            contentDescription = "Open X11/VNC Desktop",
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(19.dp),
          )
        }

        IconButton(
          onClick = onToggleFocusMode,
          modifier = Modifier.size(38.dp).testTag("toggle_focus_mode_button"),
        ) {
          Icon(
            imageVector = if (focusMode) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
            contentDescription = if (focusMode) "Exit focus mode" else "Focus mode",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
          )
        }

        Box {
          IconButton(
            onClick = { showOverflowMenu = true },
            modifier = Modifier.size(38.dp).testTag("terminal_overflow_button"),
          ) {
            Icon(
              Icons.Default.MoreVert,
              contentDescription = "Terminal menu",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(20.dp),
            )
          }

          DropdownMenu(
            expanded = showOverflowMenu,
            onDismissRequest = { showOverflowMenu = false },
          ) {
            DropdownMenuItem(
              text = { Text(if (splitPaneSession != null) "Close Split Pane" else "Split Pane (tmux)") },
              onClick = {
                showOverflowMenu = false
                onToggleSplitPane()
              },
              modifier = Modifier.testTag("split_pane_menu_item"),
            )
            DropdownMenuItem(
              text = { Text(if (showOutputSearch) "Hide Search Output" else "Search Output") },
              onClick = {
                showOverflowMenu = false
                showOutputSearch = !showOutputSearch
                if (!showOutputSearch) outputSearchQuery = ""
              },
            )
            DropdownMenuItem(
              text = { Text("System Monitor (htop)") },
              onClick = {
                showOverflowMenu = false
                onOpenHtop()
              },
            )
            DropdownMenuItem(
              text = { Text("Font Size + (${fontSize.toInt() + 1}sp)") },
              onClick = {
                showOverflowMenu = false
                onChangeFontSize(fontSize + 1f)
              },
            )
            DropdownMenuItem(
              text = { Text("Font Size - (${fontSize.toInt() - 1}sp)") },
              onClick = {
                showOverflowMenu = false
                onChangeFontSize(fontSize - 1f)
              },
            )
            DropdownMenuItem(
              text = { Text("Copy Output") },
              onClick = {
                showOverflowMenu = false
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val allText = activeSession.lines.joinToString("\n") { it.text }
                cm.setPrimaryClip(ClipData.newPlainText("SA4C Output", allText))
              },
            )
            DropdownMenuItem(
              text = { Text("Other Apps") },
              onClick = {
                showOverflowMenu = false
                showOtherApps = true
              },
            )
            DropdownMenuItem(
              text = { Text("Clear Screen") },
              onClick = {
                showOverflowMenu = false
                onClearSession()
              },
            )
          }
        }
      }
    }

    AnimatedVisibility(visible = showOutputSearch) {
      Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(Icons.Default.Search, contentDescription = null, tint = CyberCyan, modifier = Modifier.size(18.dp))
          OutlinedTextField(
            value = outputSearchQuery,
            onValueChange = { outputSearchQuery = it },
            singleLine = true,
            placeholder = { Text("Filter scrollback lines...") },
            modifier = Modifier.weight(1f).testTag("terminal_output_search"),
          )
          IconButton(
            onClick = {
              showOutputSearch = false
              outputSearchQuery = ""
            }
          ) {
            Icon(Icons.Default.Close, contentDescription = "Close output search")
          }
        }
      }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

    val filterQuery = if (showOutputSearch) outputSearchQuery.trim() else ""

    // Pure Spacious Terminal Output Buffer (Single or Dual Split tmux Mode)
    if (splitPaneSession == null) {
      TerminalOutputPane(
        session = activeSession,
        fontSize = fontSize,
        filterQuery = filterQuery,
        isFocused = true,
        showPaneHeader = false,
        onFocus = {},
        modifier = Modifier.weight(1f).fillMaxWidth().testTag("terminal_pane_single"),
      )
    } else {
      val orderedPanes =
        remember(sessions, activeSession.id, splitPaneSession.id) {
          val idxA = sessions.indexOfFirst { it.id == activeSession.id }
          val idxB = sessions.indexOfFirst { it.id == splitPaneSession.id }
          if (idxA <= idxB) activeSession to splitPaneSession else splitPaneSession to activeSession
        }
      Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
        TerminalOutputPane(
          session = orderedPanes.first,
          fontSize = fontSize,
          filterQuery = filterQuery,
          isFocused = orderedPanes.first.id == activeSession.id,
          showPaneHeader = true,
          onFocus = { onSelectSession(orderedPanes.first.id) },
          modifier = Modifier.weight(1f).fillMaxWidth().testTag("terminal_pane_top"),
        )
        Surface(
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = "tmux split • Tap a pane to focus input",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = "Close Split",
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.SemiBold,
              color = KaliCrimson,
              modifier = Modifier.clickable { onToggleSplitPane() }.padding(horizontal = 6.dp, vertical = 2.dp),
            )
          }
        }
        TerminalOutputPane(
          session = orderedPanes.second,
          fontSize = fontSize,
          filterQuery = filterQuery,
          isFocused = orderedPanes.second.id == activeSession.id,
          showPaneHeader = true,
          onFocus = { onSelectSession(orderedPanes.second.id) },
          modifier = Modifier.weight(1f).fillMaxWidth().testTag("terminal_pane_bottom"),
        )
      }
    }

    // Collapsible Quick Command Drawer (hidden by default to keep screen uncluttered!)
    AnimatedVisibility(visible = showQuickTray) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        val snippets =
          listOf(
            "neofetch",
            "tmux",
            "htop",
            "desktop",
            "managers",
            "proot-distro login kali",
            "winvm start win11",
            "http-serve 8080",
            "dig google.com",
            "sa4c-battery-status",
            "nano projects/hello_sa4c.py",
            "nmap 127.0.0.1",
            "help",
          )
        snippets.forEach { snippet ->
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
            modifier =
              Modifier.clickable {
                showQuickTray = false
                onSubmitCommand(snippet)
              },
          ) {
            Text(
              text = snippet,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.secondary,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
          }
        }
      }
    }

    // Clean Bottom Command Input Dock
    Surface(
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      tonalElevation = 2.dp,
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        IconButton(
          onClick = { showQuickTray = !showQuickTray },
          modifier = Modifier.size(34.dp).testTag("toggle_quick_commands"),
        ) {
          Icon(
            Icons.Default.Bolt,
            contentDescription = "Quick commands",
            tint = if (showQuickTray) AmberRoot else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
          )
        }

        Text(
          text = if (activeSession.isExecuting) "stdin>" else promptPrefix,
          style =
            TextStyle(
              fontFamily = JetBrainsMonoFamily,
              fontSize = fontSize.sp,
              fontWeight = FontWeight.Bold,
              color =
                if (activeSession.isExecuting) AmberRoot
                else environmentAccentColor(activeSession.environment),
            ),
        )
        Spacer(modifier = Modifier.width(8.dp))

        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
          if (inputBuffer.isEmpty()) {
            Text(
              text = if (activeSession.isExecuting) "Send stdin or tap Stop..." else "Type command...",
              style =
                TextStyle(
                  fontFamily = JetBrainsMonoFamily,
                  fontSize = fontSize.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                ),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          BasicTextField(
            value = inputBuffer,
            onValueChange = onInputChange,
            singleLine = true,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            textStyle =
              TextStyle(
                fontFamily = JetBrainsMonoFamily,
                fontSize = fontSize.sp,
                color = MaterialTheme.colorScheme.onSurface,
              ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSubmitCommand(null) }),
            modifier = Modifier.fillMaxWidth().testTag("terminal_command_input"),
          )
        }

        if (activeSession.isExecuting) {
          IconButton(
            onClick = onInterruptProcess,
            modifier = Modifier.size(38.dp).testTag("interrupt_process_button"),
          ) {
            Icon(
              Icons.Default.StopCircle,
              contentDescription = "Interrupt process (Ctrl+C)",
              tint = KaliCrimson,
            )
          }
        }

        IconButton(
          onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onSubmitCommand(null)
          },
          modifier = Modifier.size(38.dp).testTag("terminal_send_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Filled.Send,
            contentDescription = "Execute command",
            tint = MaterialTheme.colorScheme.primary,
          )
        }
      }
    }

    // Minimal Termux-style Extra Keys Bar
    if (showExtraKeys) {
      Surface(color = MaterialTheme.colorScheme.surface) {
        val extraKeys = listOf("ESC", "TAB", "CTRL", "ALT", "/", "-", "|", "~", "UP", "DOWN", "HOME")
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .horizontalScroll(rememberScrollState())
              .padding(horizontal = 8.dp, vertical = 5.dp),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          extraKeys.forEach { key ->
            val isActive = (key == "CTRL" && ctrlActive) || (key == "ALT" && altActive)
            val label =
              when (key) {
                "UP" -> "↑"
                "DOWN" -> "↓"
                else -> key
              }
            Surface(
              shape = RoundedCornerShape(7.dp),
              color =
                if (isActive) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant,
              modifier =
                Modifier.height(34.dp)
                  .clip(RoundedCornerShape(7.dp))
                  .clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onExtraKey(key)
                  }
                  .testTag("extra_key_$key"),
            ) {
              Box(modifier = Modifier.padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
                Text(
                  text = label,
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.Bold,
                  color =
                    if (isActive) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }
        }
      }
    }
  }

  if (showNewSessionDialog) {
    AlertDialog(
      onDismissRequest = { showNewSessionDialog = false },
      icon = { Icon(Icons.Default.Terminal, contentDescription = null) },
      title = { Text("Launch New Shell Session") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          val targets =
            listOf(
              OsEnvironmentType.SA4C_NATIVE to "SA4C Host Shell (zsh + 12 Pkg Managers)",
              OsEnvironmentType.KALI_LINUX to "Kali Linux NetHunter (PRoot apt)",
              OsEnvironmentType.UBUNTU to "Ubuntu 24.04 LTS (PRoot apt)",
              OsEnvironmentType.ARCH_LINUX to "Arch Linux (PRoot pacman)",
              OsEnvironmentType.ALPINE to "Alpine Linux 3.21 (apk)",
              OsEnvironmentType.WINDOWS_11 to "Windows 11 Pro (QEMU PowerShell)",
              OsEnvironmentType.WINDOWS_10 to "Windows 10 LTSC (QEMU CMD)",
              OsEnvironmentType.WINE_BOX64 to "Wine 9 + Box64 (.EXE Direct)",
            )
          targets.forEach { (env, desc) ->
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.surfaceVariant,
              modifier =
                Modifier.fillMaxWidth().clickable {
                  showNewSessionDialog = false
                  onNewSession(env)
                },
            ) {
              Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(environmentAccentColor(env)))
                Text(
                  text = desc,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showNewSessionDialog = false }) { Text("Cancel") }
      },
    )
  }
}

@Composable
private fun TerminalOutputPane(
  session: TerminalSession,
  fontSize: Float,
  filterQuery: String,
  isFocused: Boolean,
  showPaneHeader: Boolean,
  onFocus: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val listState = rememberLazyListState()
  val envColor = environmentAccentColor(session.environment)
  val displayedLines =
    remember(session.lines, filterQuery) {
      if (filterQuery.isBlank()) session.lines
      else session.lines.filter { it.text.contains(filterQuery, ignoreCase = true) }
    }

  val lastDisplayedLine = displayedLines.lastOrNull()
  LaunchedEffect(session.id, displayedLines.size, lastDisplayedLine?.id, lastDisplayedLine?.text) {
    if (displayedLines.isNotEmpty()) {
      listState.scrollToItem(displayedLines.lastIndex)
    }
  }

  Column(
    modifier =
      modifier
        .then(
          if (showPaneHeader) {
            Modifier.border(
                width = if (isFocused) 1.5.dp else 0.5.dp,
                color =
                  if (isFocused) PhosphorEmerald.copy(alpha = 0.85f)
                  else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
              )
              .clickable { onFocus() }
          } else {
            Modifier
          }
        )
  ) {
    if (showPaneHeader) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .background(
              if (isFocused) MaterialTheme.colorScheme.surfaceContainerHighest
              else MaterialTheme.colorScheme.surface
            )
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(envColor))
          Text(
            text = "${session.title} • ${session.workingDir}",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (isFocused) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (isFocused) {
          Text(
            text = "ACTIVE",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = PhosphorEmerald,
          )
        }
      }
    }

    SelectionContainer(modifier = Modifier.weight(1f).fillMaxWidth()) {
      LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
        contentPadding = PaddingValues(bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        items(displayedLines, key = { it.id }) { line ->
          val baseColor =
            when (line.kind) {
              TerminalLineKind.BANNER -> MaterialTheme.colorScheme.primary
              TerminalLineKind.COMMAND -> MaterialTheme.colorScheme.onBackground
              TerminalLineKind.SUCCESS -> PhosphorEmerald
              TerminalLineKind.INFO -> CyberCyan
              TerminalLineKind.WARNING -> AmberRoot
              TerminalLineKind.ERROR -> KaliCrimson
              TerminalLineKind.OUTPUT -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f)
            }
          val annotated = remember(line.text, baseColor) { AnsiTextParser.parse(line.text, baseColor) }
          Text(
            text = annotated,
            style =
              TextStyle(
                fontFamily = JetBrainsMonoFamily,
                fontSize = fontSize.sp,
                lineHeight = (fontSize * 1.45f).sp,
                fontWeight =
                  if (line.kind == TerminalLineKind.COMMAND || line.kind == TerminalLineKind.BANNER)
                    FontWeight.SemiBold
                  else FontWeight.Normal,
              ),
          )
        }
      }
    }
  }
}

fun environmentAccentColor(env: OsEnvironmentType): Color =
  when {
    env == OsEnvironmentType.KALI_LINUX || env == OsEnvironmentType.BLACKARCH -> KaliCrimson
    env.id.startsWith("win") || env == OsEnvironmentType.WINE_BOX64 -> WindowsAzure
    env == OsEnvironmentType.SA4C_NATIVE -> PhosphorEmerald
    else -> CyberCyan
  }
