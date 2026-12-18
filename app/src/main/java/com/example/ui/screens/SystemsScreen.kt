package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.Sa4cCatalog
import com.example.model.SystemFamily
import com.example.model.SystemProfile
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.KaliCrimson
import com.example.ui.theme.PhosphorEmerald
import com.example.ui.theme.WindowsAzure

@Composable
fun SystemsScreen(
  installedSystemIds: Set<String>,
  runningSystemIds: Set<String>,
  onToggleInstall: (SystemProfile) -> Unit,
  onLaunchSystem: (SystemProfile) -> Unit,
  onStopSystem: (SystemProfile) -> Unit,
) {
  var selectedFamily by remember { mutableStateOf<SystemFamily?>(null) }

  val filteredSystems =
    remember(selectedFamily) {
      if (selectedFamily == null) Sa4cCatalog.systems
      else Sa4cCatalog.systems.filter { it.family == selectedFamily }
    }

  Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
    Spacer(modifier = Modifier.height(12.dp))

    Card(
      shape = RoundedCornerShape(18.dp),
      colors =
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
    ) {
      Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Text(
          text = "Multi-OS & VM Orchestrator",
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = "Run Kali Linux, Parrot, Arch, Ubuntu via PRoot or boot Windows 11/10/7 & Wine64/Box64 VMs directly in SA4C-TERMINAL.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilterChip(
            selected = selectedFamily == null,
            onClick = { selectedFamily = null },
            label = { Text("All Systems (${Sa4cCatalog.systems.size})") },
          )
          FilterChip(
            selected = selectedFamily == SystemFamily.LINUX_DISTRO,
            onClick = { selectedFamily = SystemFamily.LINUX_DISTRO },
            label = { Text("Linux PRoot") },
          )
          FilterChip(
            selected = selectedFamily == SystemFamily.WINDOWS_SYSTEM,
            onClick = { selectedFamily = SystemFamily.WINDOWS_SYSTEM },
            label = { Text("Windows VMs") },
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(12.dp))

    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      items(filteredSystems, key = { it.id }) { sys ->
        val isInstalled = sys.id in installedSystemIds
        val isRunning = sys.id in runningSystemIds
        SystemCard(
          system = sys,
          isInstalled = isInstalled,
          isRunning = isRunning,
          onToggleInstall = { onToggleInstall(sys) },
          onLaunch = { onLaunchSystem(sys) },
          onStop = { onStopSystem(sys) },
        )
      }
    }
  }
}

@Composable
private fun SystemCard(
  system: SystemProfile,
  isInstalled: Boolean,
  isRunning: Boolean,
  onToggleInstall: () -> Unit,
  onLaunch: () -> Unit,
  onStop: () -> Unit,
) {
  val accentColor =
    when {
      system.id.contains("kali") || system.id.contains("blackarch") -> KaliCrimson
      system.family == SystemFamily.WINDOWS_SYSTEM -> WindowsAzure
      else -> CyberCyan
    }

  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border =
      BorderStroke(
        1.dp,
        if (isRunning) PhosphorEmerald else accentColor.copy(alpha = 0.45f),
      ),
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = accentColor.copy(alpha = 0.16f),
            modifier = Modifier.size(40.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector =
                  when {
                    system.family == SystemFamily.WINDOWS_SYSTEM -> Icons.Default.DesktopWindows
                    system.id.contains("kali") || system.id.contains("parrot") -> Icons.Default.Security
                    else -> Icons.Default.Computer
                  },
                contentDescription = null,
                tint = accentColor,
              )
            }
          }
          Column {
            Text(
              text = system.name,
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = system.kernelOrBuild,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        if (isRunning) {
          Surface(
            shape = RoundedCornerShape(20.dp),
            color = PhosphorEmerald.copy(alpha = 0.16f),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
              Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(PhosphorEmerald))
              Text(
                text = "RUNNING",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = PhosphorEmerald,
              )
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      Text(
        text = system.description,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Spacer(modifier = Modifier.height(10.dp))

      // Specs pills
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        SpecChip(label = "${system.ramMb}MB RAM", icon = Icons.Default.Memory)
        SpecChip(label = "${system.cpuCores} Cores • ${system.diskSizeGb}GB")
        SpecChip(label = system.packageManagerHint)
      }

      Spacer(modifier = Modifier.height(8.dp))

      Text(
        text = "$ ${system.launchCommand}",
        style = MaterialTheme.typography.labelSmall,
        color = accentColor,
      )

      Spacer(modifier = Modifier.height(12.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
          onClick = onToggleInstall,
          modifier = Modifier.weight(1f).testTag("system_install_${system.id}"),
        ) {
          Icon(
            imageVector =
              if (isInstalled) Icons.Default.DeleteOutline else Icons.Default.Download,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(if (isInstalled) "Remove" else "Install")
        }

        if (isRunning) {
          OutlinedButton(
            onClick = onStop,
            modifier = Modifier.testTag("system_stop_${system.id}"),
          ) {
            Icon(Icons.Default.Stop, contentDescription = "Stop system", modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Stop")
          }
        }

        Button(
          onClick = onLaunch,
          colors =
            ButtonDefaults.buttonColors(
              containerColor = accentColor,
              contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
          modifier = Modifier.weight(1.2f).testTag("system_launch_${system.id}"),
        ) {
          Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            if (system.family == SystemFamily.WINDOWS_SYSTEM) "Boot VM" else "Open Shell"
          )
        }
      }
    }
  }
}

@Composable
private fun SpecChip(
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
  Surface(
    shape = RoundedCornerShape(6.dp),
    color = MaterialTheme.colorScheme.surfaceVariant,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      if (icon != null) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(12.dp),
        )
      }
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
      )
    }
  }
}
