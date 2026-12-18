package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.DeviceTelemetry
import com.example.model.OsEnvironmentType
import com.example.model.TerminalSession
import com.example.terminal.VncConnectionState
import com.example.terminal.VncRfbClient
import com.example.ui.theme.AmberRoot
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.KaliCrimson
import com.example.ui.theme.PhosphorEmerald
import com.example.ui.theme.WindowsAzure
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun InTerminalNanoOverlay(
  filePath: String,
  content: String,
  onContentChange: (String) -> Unit,
  onSave: () -> Unit,
  onExit: () -> Unit,
) {
  Column(
    modifier =
      Modifier.fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
        .padding(12.dp)
  ) {
    Surface(
      color = MaterialTheme.colorScheme.primaryContainer,
      shape = RoundedCornerShape(8.dp),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "SA4C nano 8.2  •  ~/$filePath",
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Text(
          text = "${content.lines().size} lines",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
      }
    }

    Spacer(modifier = Modifier.height(8.dp))

    OutlinedTextField(
      value = content,
      onValueChange = onContentChange,
      textStyle =
        TextStyle(
          fontFamily = JetBrainsMonoFamily,
          fontSize = 13.sp,
          lineHeight = 19.sp,
          color = MaterialTheme.colorScheme.onSurface,
        ),
      modifier = Modifier.weight(1f).fillMaxWidth().testTag("tui_nano_editor"),
    )

    Spacer(modifier = Modifier.height(8.dp))

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Button(
        onClick = onSave,
        modifier = Modifier.weight(1f).testTag("tui_nano_save"),
      ) {
        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("^O Save")
      }
      OutlinedButton(
        onClick = onExit,
        modifier = Modifier.weight(1f).testTag("tui_nano_exit"),
      ) {
        Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("^X Exit")
      }
    }
  }
}

@Composable
fun InTerminalHtopOverlay(
  telemetry: DeviceTelemetry,
  sessions: List<TerminalSession>,
  runningSystemIds: Set<String>,
  onRefresh: () -> Unit,
  onExit: () -> Unit,
) {
  LaunchedEffect(Unit) {
    while (true) {
      onRefresh()
      delay(1500L)
    }
  }

  val usedRam = (telemetry.totalRamMb - telemetry.availRamMb).coerceAtLeast(0L)
  val ramPct =
    if (telemetry.totalRamMb > 0) (usedRam.toFloat() / telemetry.totalRamMb.toFloat()).coerceIn(0f, 1f)
    else 0f

  Column(
    modifier =
      Modifier.fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
        .padding(12.dp)
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = "SA4C htop 3.3.0 — Live System Monitor",
        style = MaterialTheme.typography.titleMedium,
        color = PhosphorEmerald,
      )
      OutlinedButton(onClick = onExit, modifier = Modifier.testTag("tui_htop_exit")) {
        Text("q Quit")
      }
    }

    Spacer(modifier = Modifier.height(10.dp))

    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
    ) {
      Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text = "CPU: ${telemetry.cpuArch} (${telemetry.cores} active cores) • Kernel ${telemetry.kernelVersion} • ${if (telemetry.isRooted) "ROOTED (su)" else "Unrooted"}",
          style = MaterialTheme.typography.labelMedium,
          color = CyberCyan,
        )
        Text(
          text = "MEM: ${usedRam}MB / ${telemetry.totalRamMb}MB (${(ramPct * 100).toInt()}%)",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
        LinearProgressIndicator(progress = { ramPct }, modifier = Modifier.fillMaxWidth().height(6.dp))
        Text(
          text = String.format(java.util.Locale.US, "DISK: %.1f GB free / %.1f GB total", telemetry.freeStorageGb, telemetry.totalStorageGb),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    Spacer(modifier = Modifier.height(10.dp))

    Text(
      text = "PID    USER       OS/ENV        STATE      COMMAND",
      style = TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = CyberCyan, fontWeight = FontWeight.Bold),
    )
    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      items(sessions.indices.toList()) { idx ->
        val s = sessions[idx]
        val pid = 1001 + idx * 14
        val state = if (s.isExecuting) "RUN" else "SLEEP"
        Text(
          text = "${pid.toString().padEnd(7)}${s.environment.promptUser.padEnd(11)}${s.environment.shortName.padEnd(14)}${state.padEnd(11)}${s.environment.defaultShell}",
          style = TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface),
        )
      }
      items(runningSystemIds.toList()) { sysId ->
        Text(
          text = "2400   root       container     ACTIVE     $sysId",
          style = TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, color = PhosphorEmerald),
        )
      }
    }
  }
}

@Composable
fun DesktopVncBridgeOverlay(
  activeEnvironment: OsEnvironmentType,
  telemetry: DeviceTelemetry,
  @Suppress("UNUSED_PARAMETER") onProbeVnc: suspend (String, Int) -> String,
  onQuickTerminalCommand: (String) -> Unit,
  onClose: () -> Unit,
) {
  val scope = rememberCoroutineScope()
  val vncClient = remember { VncRfbClient() }
  val vncState by vncClient.state.collectAsStateWithLifecycle()
  val frameBitmap by vncClient.frameBitmap.collectAsStateWithLifecycle()
  val serverClipboard by vncClient.serverClipboard.collectAsStateWithLifecycle()
  val appCtx = LocalContext.current

  LaunchedEffect(serverClipboard) {
    val incoming = serverClipboard
    if (!incoming.isNullOrEmpty()) {
      val cm = appCtx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
      cm.setPrimaryClip(ClipData.newPlainText("VNC Remote Clipboard", incoming))
    }
  }

  DisposableEffect(Unit) {
    onDispose { vncClient.disconnect() }
  }

  var vncHost by remember { mutableStateOf("127.0.0.1") }
  var vncPort by remember {
    mutableStateOf(if (activeEnvironment == OsEnvironmentType.KALI_LINUX) "5901" else "5900")
  }
  var vncPassword by remember { mutableStateOf("") }
  var openWindow by remember { mutableStateOf("terminal") }

  val isWindows =
    activeEnvironment.id.startsWith("win") || activeEnvironment == OsEnvironmentType.WINE_BOX64
  val isKali = activeEnvironment == OsEnvironmentType.KALI_LINUX || activeEnvironment == OsEnvironmentType.BLACKARCH
  val desktopTitle =
    when {
      isWindows -> "${activeEnvironment.shortName} RFB/VNC • QEMU"
      isKali -> "Kali NetHunter KeX • RFB/VNC"
      else -> "${activeEnvironment.shortName} RFB/X11 Viewer"
    }

  val statusText =
    when (val s = vncState) {
      is VncConnectionState.Disconnected -> "Virtual Desktop Ready (Enter VNC host/port to stream)"
      is VncConnectionState.Connecting -> "Handshaking RFB 3.8 with ${s.target}..."
      is VncConnectionState.Connected -> "Live RFB Stream: ${s.serverName} (${s.width}×${s.height})"
      is VncConnectionState.Error -> "VNC: ${s.reason}"
    }

  val desktopBg =
    when {
      isWindows -> Brush.linearGradient(listOf(Color(0xFF0A244D), Color(0xFF061226)))
      isKali -> Brush.linearGradient(listOf(Color(0xFF1E0B18), Color(0xFF090D16)))
      else -> Brush.linearGradient(listOf(Color(0xFF07232C), Color(0xFF080C12)))
    }

  Column(
    modifier =
      Modifier.fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
        .padding(12.dp)
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = desktopTitle,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = statusText,
          style = MaterialTheme.typography.labelSmall,
          color =
            when (vncState) {
              is VncConnectionState.Connected -> PhosphorEmerald
              is VncConnectionState.Error -> AmberRoot
              else -> CyberCyan
            },
        )
      }
      IconButton(onClick = onClose, modifier = Modifier.testTag("desktop_bridge_close")) {
        Icon(Icons.Default.Close, contentDescription = "Close desktop bridge")
      }
    }

    // Real RFB VNC Connect Bar (Host, Port, Password, Connect/Disconnect)
    Row(
      modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      OutlinedTextField(
        value = vncHost,
        onValueChange = { vncHost = it },
        singleLine = true,
        label = { Text("Host") },
        modifier = Modifier.weight(1.2f),
      )
      OutlinedTextField(
        value = vncPort,
        onValueChange = { vncPort = it },
        singleLine = true,
        label = { Text("Port") },
        modifier = Modifier.weight(0.75f),
      )
      OutlinedTextField(
        value = vncPassword,
        onValueChange = { vncPassword = it },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        label = { Text("Pass") },
        modifier = Modifier.weight(0.85f),
      )
      if (vncState is VncConnectionState.Connected) {
        OutlinedButton(onClick = { vncClient.disconnect() }) {
          Icon(Icons.Default.LinkOff, contentDescription = "Disconnect VNC", modifier = Modifier.size(16.dp))
        }
      } else {
        Button(
          onClick = {
            val portInt = vncPort.toIntOrNull() ?: 5900
            vncClient.connect(scope, vncHost.trim(), portInt, vncPassword)
          }
        ) {
          Icon(Icons.Default.Lan, contentDescription = "Connect VNC", modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text("VNC")
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      listOf("Kali KeX :5901" to "5901", "Win QEMU :5900" to "5900", "X11 :5902" to "5902").forEach { (label, port) ->
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = if (vncPort == port) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
          modifier =
            Modifier.clickable {
              vncHost = "127.0.0.1"
              vncPort = port
            },
        ) {
          Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
          )
        }
      }
    }

    // Live RFB Framebuffer Canvas OR Interactive Virtual Desktop
    val liveBmp = frameBitmap
    val connectedState = vncState as? VncConnectionState.Connected
    var remoteInput by remember { mutableStateOf("") }
    val ctx = LocalContext.current
    if (liveBmp != null && connectedState != null) {
      Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
        Box(
          modifier =
            Modifier.weight(1f)
              .fillMaxWidth()
              .clip(RoundedCornerShape(14.dp))
              .background(Color.Black)
              .pointerInput(connectedState) {
                detectTapGestures(
                  onTap = { offset ->
                    val scaledX = ((offset.x / size.width.coerceAtLeast(1)) * connectedState.width).toInt()
                    val scaledY = ((offset.y / size.height.coerceAtLeast(1)) * connectedState.height).toInt()
                    vncClient.sendPointerEvent(scope, scaledX, scaledY, buttonMask = 1)
                    vncClient.sendPointerEvent(scope, scaledX, scaledY, buttonMask = 0)
                  },
                  onLongPress = { offset ->
                    val scaledX = ((offset.x / size.width.coerceAtLeast(1)) * connectedState.width).toInt()
                    val scaledY = ((offset.y / size.height.coerceAtLeast(1)) * connectedState.height).toInt()
                    vncClient.sendPointerEvent(scope, scaledX, scaledY, buttonMask = 4)
                    vncClient.sendPointerEvent(scope, scaledX, scaledY, buttonMask = 0)
                  },
                )
              }
              .pointerInput(connectedState) {
                var dragX = 0f
                var dragY = 0f
                detectDragGestures(
                  onDragStart = { start ->
                    dragX = start.x
                    dragY = start.y
                    val sx = ((dragX / size.width.coerceAtLeast(1)) * connectedState.width).toInt()
                    val sy = ((dragY / size.height.coerceAtLeast(1)) * connectedState.height).toInt()
                    vncClient.sendPointerEvent(scope, sx, sy, buttonMask = 1)
                  },
                  onDrag = { change, dragAmount ->
                    change.consume()
                    dragX = (dragX + dragAmount.x).coerceIn(0f, size.width.toFloat())
                    dragY = (dragY + dragAmount.y).coerceIn(0f, size.height.toFloat())
                    val sx = ((dragX / size.width.coerceAtLeast(1)) * connectedState.width).toInt()
                    val sy = ((dragY / size.height.coerceAtLeast(1)) * connectedState.height).toInt()
                    vncClient.sendPointerEvent(scope, sx, sy, buttonMask = 1)
                  },
                  onDragEnd = {
                    val sx = ((dragX / size.width.coerceAtLeast(1)) * connectedState.width).toInt()
                    val sy = ((dragY / size.height.coerceAtLeast(1)) * connectedState.height).toInt()
                    vncClient.sendPointerEvent(scope, sx, sy, buttonMask = 0)
                  },
                )
              }
        ) {
          Image(
            bitmap = liveBmp,
            contentDescription = "Live VNC Framebuffer (Tap/Drag=Left Click, Long-Press=Right Click)",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
          )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          OutlinedButton(onClick = { vncClient.sendKeyEvent(scope, true, 0xFF1B); vncClient.sendKeyEvent(scope, false, 0xFF1B) }) {
            Text("Esc")
          }
          OutlinedButton(onClick = { vncClient.sendKeyEvent(scope, true, 0xFF09); vncClient.sendKeyEvent(scope, false, 0xFF09) }) {
            Text("Tab")
          }
          OutlinedButton(onClick = {
            vncClient.sendWheelScroll(scope, connectedState.width / 2, connectedState.height / 2, up = true)
          }) {
            Text("Scroll↑")
          }
          OutlinedButton(onClick = {
            vncClient.sendWheelScroll(scope, connectedState.width / 2, connectedState.height / 2, up = false)
          }) {
            Text("Scroll↓")
          }
          OutlinedButton(onClick = {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() ?: ""
            if (clip.isNotEmpty()) vncClient.sendClientCutText(scope, clip)
          }) {
            Text("SyncClip")
          }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          OutlinedTextField(
            value = remoteInput,
            onValueChange = { remoteInput = it },
            singleLine = true,
            label = { Text("Send text + Enter to VNC") },
            modifier = Modifier.weight(1f),
          )
          Button(
            onClick = {
              vncClient.sendText(scope, remoteInput)
              remoteInput = ""
            }
          ) {
            Text("Type")
          }
          OutlinedButton(onClick = { vncClient.sendCtrlAltDel(scope) }) {
            Text("CAD")
          }
        }
      }
    } else {
      Box(
        modifier =
          Modifier.weight(1f)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(desktopBg)
            .padding(12.dp)
      ) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
              DesktopIconButton(
                label = if (isWindows) "PowerShell" else "Terminal",
                icon = Icons.Default.Terminal,
                accent = PhosphorEmerald,
                onClick = { openWindow = "terminal" },
              )
              DesktopIconButton(
                label = "Files",
                icon = Icons.Default.Folder,
                accent = CyberCyan,
                onClick = { openWindow = "files" },
              )
              DesktopIconButton(
                label = "System",
                icon = Icons.Default.Memory,
                accent = if (isKali) KaliCrimson else WindowsAzure,
                onClick = { openWindow = "system" },
              )
            }

            Surface(
              shape = RoundedCornerShape(12.dp),
              color = Color(0xE60B111A),
              border = BorderStroke(1.dp, Color(0xFF334155)),
              modifier = Modifier.fillMaxWidth().weight(1f),
            ) {
              Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text =
                      when (openWindow) {
                        "files" -> "${activeEnvironment.shortName} File Manager"
                        "system" -> "${activeEnvironment.shortName} RFB Hardware Bridge"
                        else -> "${activeEnvironment.shortName} GUI Console"
                      },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                  )
                  Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(Color(0xFFF59E0B)))
                    Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(PhosphorEmerald))
                  }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = Color(0xFF1E293B))
                when (openWindow) {
                  "files" -> {
                    Text("Mounted Volumes:", style = MaterialTheme.typography.labelMedium, color = CyberCyan)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("• ~/projects & ~/shared (SAF Bridge)", style = MaterialTheme.typography.labelSmall, color = Color.White)
                    Text("• /usr/bin (12 Package Managers)", style = MaterialTheme.typography.labelSmall, color = Color.White)
                  }
                  "system" -> {
                    Text("RFB 3.3 / 3.8 TrueColor 32bpp Decoder Ready", style = MaterialTheme.typography.labelMedium, color = PhosphorEmerald)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("ABI: ${telemetry.cpuArch} (${telemetry.cores} cores)", style = MaterialTheme.typography.labelSmall, color = Color.White)
                    Text("Available RAM: ${telemetry.availRamMb} MB", style = MaterialTheme.typography.labelSmall, color = Color.White)
                  }
                  else -> {
                    Text(
                      text = "${activeEnvironment.shortName} Desktop Ready",
                      style = MaterialTheme.typography.labelMedium,
                      color = PhosphorEmerald,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                      onClick = {
                        onQuickTerminalCommand("neofetch")
                        onClose()
                      }
                    ) {
                      Text("Run neofetch in Session")
                    }
                  }
                }
              }
            }
          }

          Spacer(modifier = Modifier.height(8.dp))

          Surface(
            shape = RoundedCornerShape(10.dp),
            color = Color(0xD90F172A),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                  imageVector = if (isWindows) Icons.Default.DesktopWindows else Icons.Default.Computer,
                  contentDescription = null,
                  tint = if (isWindows) WindowsAzure else PhosphorEmerald,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = if (isWindows) "Start • ${activeEnvironment.shortName}" else "Applications • ${activeEnvironment.shortName}",
                  style = MaterialTheme.typography.labelMedium,
                  color = Color.White,
                )
              }
              Text(
                text = "RFB :${vncPort} • ${telemetry.availRamMb}MB",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF94A3B8),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun DesktopIconButton(
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  accent: Color,
  onClick: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(10.dp),
    color = Color(0x990F172A),
    modifier = Modifier.clickable(onClick = onClick),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(22.dp))
      Spacer(modifier = Modifier.height(4.dp))
      Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
  }
}

@Composable
fun InTerminalPagerOverlay(
  title: String,
  lines: List<String>,
  onExit: () -> Unit,
) {
  var searchQuery by remember { mutableStateOf("") }
  val listState = androidx.compose.foundation.lazy.rememberLazyListState()
  val scope = rememberCoroutineScope()
  val indexedLines =
    remember(lines, searchQuery) {
      val q = searchQuery.trim()
      lines.mapIndexedNotNull { idx, text ->
        if (q.isEmpty() || text.contains(q, ignoreCase = true)) (idx + 1) to text else null
      }
    }

  Column(
    modifier =
      Modifier.fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
        .padding(12.dp)
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = "SA4C less  •  $title (${indexedLines.size}/${lines.size} lines)",
        style = MaterialTheme.typography.titleSmall,
        color = CyberCyan,
        modifier = Modifier.weight(1f),
      )
      OutlinedButton(onClick = onExit, modifier = Modifier.testTag("tui_pager_exit")) {
        Text("q Quit")
      }
    }
    Spacer(modifier = Modifier.height(6.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      OutlinedTextField(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        singleLine = true,
        label = { Text("/ Search in pager") },
        modifier = Modifier.weight(1f).testTag("tui_pager_search"),
      )
      OutlinedButton(onClick = { scope.launch { listState.scrollToItem(0) } }) { Text("g Top") }
      OutlinedButton(
        onClick = {
          if (indexedLines.isNotEmpty()) scope.launch { listState.scrollToItem(indexedLines.lastIndex) }
        }
      ) { Text("G End") }
    }
    Spacer(modifier = Modifier.height(8.dp))
    LazyColumn(
      state = listState,
      modifier = Modifier.weight(1f).fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      items(indexedLines, key = { it.first }) { (lineNo, text) ->
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = lineNo.toString().padStart(4),
            style = TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = Color(0xFF64748B)),
          )
          Text(
            text = text,
            style = TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface),
          )
        }
      }
    }
  }
}
