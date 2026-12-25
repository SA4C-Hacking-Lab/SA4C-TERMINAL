package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.shell.ShellViewModel
import com.example.ui.screens.EnvironmentManagerScreen
import com.example.ui.screens.DesktopScreen
import com.example.ui.screens.RealPackagesScreen
import com.example.ui.screens.ShellScreen
import com.example.ui.screens.PermissionCenterScreen
import com.example.ui.screens.WorkspaceScreen
import com.example.ui.theme.Sa4cTerminalTheme
import com.example.viewmodel.Sa4cViewModel

const val ROUTE_DESKTOP = "desktop"
const val ROUTE_SHELL = "shell"
const val ROUTE_PACKAGES = "packages"
const val ROUTE_WORKSPACE = "workspace"
const val ROUTE_PERMISSIONS = "permissions"
const val ROUTE_ENVIRONMENTS = "environments"

private data class NavDestination(
  val route: String,
  val labelRes: Int,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
)

private val destinations =
  listOf(
    NavDestination(
      ROUTE_SHELL,
      R.string.nav_shell,
      Icons.Filled.Code,
      Icons.Outlined.Code,
    ),
    NavDestination(
      ROUTE_PACKAGES,
      R.string.nav_packages,
      Icons.Filled.Inventory2,
      Icons.Outlined.Inventory2,
    ),
    NavDestination(
      ROUTE_DESKTOP,
      R.string.nav_desktop,
      Icons.Filled.DesktopWindows,
      Icons.Outlined.DesktopWindows,
    ),
    NavDestination(
      ROUTE_WORKSPACE,
      R.string.nav_workspace,
      Icons.Filled.Folder,
      Icons.Outlined.Folder,
    ),
    NavDestination(
      ROUTE_PERMISSIONS,
      R.string.nav_permissions,
      Icons.Filled.Security,
      Icons.Outlined.Security,
    ),
  )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sa4cApp(
  vm: Sa4cViewModel = viewModel(),
  shellVm: ShellViewModel = com.example.shell.ShellHost.get(androidx.compose.ui.platform.LocalContext.current),
) {
  val darkTheme by vm.darkTheme.collectAsStateWithLifecycle()
  val showExtraKeys by vm.showExtraKeys.collectAsStateWithLifecycle()
  val fontSize by vm.fontSize.collectAsStateWithLifecycle()
  val backgroundServiceEnabled by vm.backgroundServiceEnabled.collectAsStateWithLifecycle()
  val safTreeUri by vm.safTreeUri.collectAsStateWithLifecycle()
  val safEntries by vm.safEntries.collectAsStateWithLifecycle()
  val workspaceSubPath by vm.workspaceSubPath.collectAsStateWithLifecycle()
  val workspaceFiles by vm.workspaceFiles.collectAsStateWithLifecycle()
  val editingFilePath by vm.editingFilePath.collectAsStateWithLifecycle()
  val editingFileContent by vm.editingFileContent.collectAsStateWithLifecycle()
  val telemetry by vm.telemetry.collectAsStateWithLifecycle()
  val snackbarMessage by vm.snackbarMessage.collectAsStateWithLifecycle()

  val navController = rememberNavController()
  val backStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = backStackEntry?.destination?.route ?: ROUTE_SHELL
  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(snackbarMessage) {
    val msg = snackbarMessage
    if (msg != null) {
      snackbarHostState.showSnackbar(msg)
      vm.consumeSnackbar()
    }
  }

  val navigateToRoute: (String) -> Unit = { route ->
    navController.navigate(route) {
      popUpTo(navController.graph.findStartDestination().id) { saveState = true }
      launchSingleTop = true
      restoreState = true
    }
  }

  Sa4cTerminalTheme(darkTheme = darkTheme) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
      val useNavigationRail = maxWidth >= 600.dp
      val fullBleed = currentRoute == ROUTE_SHELL

      Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
          // The Shell tab stays full screen.
          if (!fullBleed) {
            CenterAlignedTopAppBar(
              title = {
                Text(
                  text = "SA4C-TERMINAL",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.primary,
                )
              },
              colors =
                TopAppBarDefaults.centerAlignedTopAppBarColors(
                  containerColor = MaterialTheme.colorScheme.surface
                ),
            )
          }
        },
        bottomBar = {
          if (!useNavigationRail) {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
              destinations.forEach { dest ->
                val selected = currentRoute == dest.route
                val label = stringResource(dest.labelRes)
                NavigationBarItem(
                  selected = selected,
                  onClick = { navigateToRoute(dest.route) },
                  icon = {
                    Icon(
                      imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                      contentDescription = label,
                    )
                  },
                  label = { Text(label) },
                  modifier = Modifier.testTag("nav_${dest.route}"),
                )
              }
            }
          }
        },
      ) { innerPadding ->
        // Consume what is already padded so the screens' imePadding() does not add the bottom bar height again.
        Row(modifier = Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)) {
          if (useNavigationRail) {
            NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
              destinations.forEach { dest ->
                val selected = currentRoute == dest.route
                val label = stringResource(dest.labelRes)
                NavigationRailItem(
                  selected = selected,
                  onClick = { navigateToRoute(dest.route) },
                  icon = {
                    Icon(
                      imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                      contentDescription = label,
                    )
                  },
                  label = { Text(label) },
                  modifier = Modifier.testTag("nav_${dest.route}"),
                )
              }
            }
          }

          Box(modifier = Modifier.weight(1f).fillMaxSize()) {
            NavHost(navController = navController, startDestination = ROUTE_SHELL) {
              composable(ROUTE_SHELL) { ShellScreen(vm = shellVm) }
              composable(ROUTE_PERMISSIONS) { PermissionCenterScreen() }
              composable(ROUTE_ENVIRONMENTS) {
                EnvironmentManagerScreen(vm = shellVm, onOpenShell = { navigateToRoute(ROUTE_SHELL) })
              }
              composable(ROUTE_PACKAGES) {
                RealPackagesScreen(vm = shellVm, onOpenShell = { navigateToRoute(ROUTE_SHELL) })
              }
              composable(ROUTE_DESKTOP) {
                DesktopScreen(vm = shellVm, onOpenShell = { navigateToRoute(ROUTE_SHELL) })
              }
              composable(ROUTE_WORKSPACE) {
                WorkspaceScreen(
                  subPath = workspaceSubPath,
                  files = workspaceFiles,
                  editingFilePath = editingFilePath,
                  editingContent = editingFileContent,
                  telemetry = telemetry,
                  darkTheme = darkTheme,
                  showExtraKeys = showExtraKeys,
                  fontSize = fontSize,
                  backgroundServiceEnabled = backgroundServiceEnabled,
                  safTreeUri = safTreeUri,
                  safEntries = safEntries,
                  onNavigateUp = vm::navigateWorkspaceUp,
                  onOpenFile = vm::openFileForEditing,
                  onDeleteEntry = vm::deleteWorkspaceEntry,
                  onUpdateEditingContent = vm::updateEditingContent,
                  onSaveFile = vm::saveEditingFile,
                  onCloseEditor = vm::closeEditor,
                  onCreateFile = vm::createWorkspaceFile,
                  onCreateFolder = vm::createWorkspaceFolder,
                  onRunScriptInTerminal = { cmd ->
                    shellVm.runInNewTab(cmd)
                    navigateToRoute(ROUTE_SHELL)
                  },
                  onToggleDarkTheme = vm::setDarkTheme,
                  onToggleExtraKeys = vm::setShowExtraKeys,
                  onFontSizeChange = vm::setFontSize,
                  onToggleBackgroundService = vm::setBackgroundServiceEnabled,
                  onSafFolderPicked = vm::onSafFolderPicked,
                  onImportSafEntry = vm::importSafEntry,
                  onExportFileToSaf = vm::exportFileToSaf,
                )
              }
            }
          }
        }
      }
    }
  }
}
