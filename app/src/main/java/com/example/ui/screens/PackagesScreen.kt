package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.Sa4cCatalog
import com.example.model.PackageCategory
import com.example.model.PackageItem
import com.example.model.PackageManagerType
import com.example.ui.theme.PhosphorEmerald

@Composable
fun PackagesScreen(
  packages: List<PackageItem>,
  installedIds: Set<String>,
  selectedManager: PackageManagerType?,
  selectedCategory: PackageCategory,
  searchQuery: String,
  onSelectManager: (PackageManagerType?) -> Unit,
  onSelectCategory: (PackageCategory) -> Unit,
  onSearchQueryChange: (String) -> Unit,
  onToggleInstall: (PackageItem) -> Unit,
  onRunInTerminal: (String) -> Unit,
  onUpdateAll: () -> Unit,
) {
  Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
    Spacer(modifier = Modifier.height(12.dp))

    // Header Card
    Card(
      colors =
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
      shape = RoundedCornerShape(18.dp),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Universal Package Hub",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = "${installedIds.size} installed • ${Sa4cCatalog.packages.size} packages across 12 managers",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        FilledTonalButton(
          onClick = onUpdateAll,
          modifier = Modifier.testTag("update_all_packages_button"),
        ) {
          Icon(
            Icons.Default.Refresh,
            contentDescription = "Update repositories",
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text("Sync All")
        }
      }
    }

    Spacer(modifier = Modifier.height(12.dp))

    // Search Bar
    OutlinedTextField(
      value = searchQuery,
      onValueChange = onSearchQueryChange,
      singleLine = true,
      leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
      placeholder = { Text("Search pkg, pip, npm, cargo, pacman, kali tools...") },
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier.fillMaxWidth().testTag("package_search_input"),
    )

    Spacer(modifier = Modifier.height(10.dp))

    // Package Manager Filter Row (All 12 managers!)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      item {
        FilterChip(
          selected = selectedManager == null,
          onClick = { onSelectManager(null) },
          label = { Text("All Managers (12)") },
          colors =
            FilterChipDefaults.filterChipColors(
              selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
              selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        )
      }
      items(PackageManagerType.entries) { manager ->
        FilterChip(
          selected = selectedManager == manager,
          onClick = { onSelectManager(if (selectedManager == manager) null else manager) },
          label = { Text(manager.displayName) },
          colors =
            FilterChipDefaults.filterChipColors(
              selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
              selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
        )
      }
    }

    Spacer(modifier = Modifier.height(6.dp))

    // Category Filter Row
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      items(PackageCategory.entries) { cat ->
        FilterChip(
          selected = selectedCategory == cat,
          onClick = { onSelectCategory(cat) },
          label = { Text(cat.label) },
        )
      }
    }

    Spacer(modifier = Modifier.height(10.dp))

    // Package List
    if (packages.isEmpty()) {
      Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Icon(
          imageVector = Icons.Default.Inventory2,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
          text = "No matching packages found",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "Try clearing the manager filter or searching another binary.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        items(packages, key = { it.id }) { pkg ->
          val isInstalled = pkg.id in installedIds
          PackageCard(
            pkg = pkg,
            isInstalled = isInstalled,
            onToggleInstall = { onToggleInstall(pkg) },
            onRunInTerminal = { onRunInTerminal("${pkg.manager.installPrefix} ${pkg.name}") },
          )
        }
      }
    }
  }
}

@Composable
private fun PackageCard(
  pkg: PackageItem,
  isInstalled: Boolean,
  onToggleInstall: () -> Unit,
  onRunInTerminal: () -> Unit,
) {
  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border =
      BorderStroke(
        1.dp,
        if (isInstalled) PhosphorEmerald.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
      ),
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = pkg.name,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
          ) {
            Text(
              text = pkg.manager.cliCommand,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
              modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
          }
        }

        Text(
          text = "v${pkg.version} • ${pkg.sizeLabel}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Spacer(modifier = Modifier.height(6.dp))

      Text(
        text = pkg.description,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Spacer(modifier = Modifier.height(10.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "$ ${pkg.manager.installPrefix} ${pkg.name}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.weight(1f),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )

        Spacer(modifier = Modifier.width(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(
            onClick = onRunInTerminal,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
          ) {
            Icon(
              Icons.Default.PlayArrow,
              contentDescription = "Run CLI install",
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text("CLI", style = MaterialTheme.typography.labelMedium)
          }

          Button(
            onClick = onToggleInstall,
            colors =
              ButtonDefaults.buttonColors(
                containerColor =
                  if (isInstalled) MaterialTheme.colorScheme.surfaceVariant
                  else MaterialTheme.colorScheme.primary,
                contentColor =
                  if (isInstalled) MaterialTheme.colorScheme.onSurface
                  else MaterialTheme.colorScheme.onPrimary,
              ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.testTag("pkg_toggle_${pkg.id}"),
          ) {
            Icon(
              imageVector =
                if (isInstalled) Icons.Default.DeleteOutline else Icons.Default.Download,
              contentDescription = if (isInstalled) "Remove package" else "Install package",
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
              text = if (isInstalled) "Installed" else "Install",
              style = MaterialTheme.typography.labelMedium,
            )
          }
        }
      }
      if (isInstalled) {
        Spacer(modifier = Modifier.height(6.dp))
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(
            Icons.Default.CheckCircle,
            contentDescription = null,
            tint = PhosphorEmerald,
            modifier = Modifier.size(14.dp),
          )
          Text(
            text = "Binary ready at \$PREFIX/bin/${pkg.binaryName}",
            style = MaterialTheme.typography.labelSmall,
            color = PhosphorEmerald,
          )
        }
      }
    }
  }
}
