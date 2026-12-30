package com.example.ui

import com.example.blackhat.viewmodel.MainViewModel as OsintViewModel
import com.example.blackhat.ui.MultiOsintApp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.background
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import com.example.ui.screens.NmapScreen
import com.example.ui.screens.FfufScreen
import com.example.ui.screens.NiktoScreen
import com.example.ui.screens.SqlmapScreen
import com.example.ui.screens.RealPackagesScreen
import com.example.ui.screens.ShellScreen
import com.example.ui.screens.PermissionCenterScreen
import com.example.ui.screens.WorkspaceScreen
import com.example.ui.screens.AmassScreen
import com.example.ui.screens.MetasploitScreen
import com.example.ui.screens.AircrackScreen
import com.example.ui.screens.WiresharkScreen
import com.example.ui.screens.EttercapScreen
import com.example.ui.screens.BurpScreen
import com.example.ui.theme.Sa4cTerminalTheme
import com.example.viewmodel.Sa4cViewModel

const val ROUTE_DESKTOP = "desktop"
const val ROUTE_SHELL = "shell"
const val ROUTE_PACKAGES = "packages"
const val ROUTE_NMAP = "nmap"
const val ROUTE_SQLMAP = "sqlmap"
const val ROUTE_FFUF = "ffuf"
const val ROUTE_NIKTO = "nikto"
const val ROUTE_AMASS = "amass"
const val ROUTE_METASPLOIT = "metasploit"
const val ROUTE_AIRCRACK = "aircrack"
const val ROUTE_WIRESHARK = "wireshark"
const val ROUTE_ETTERCAP = "ettercap"
const val ROUTE_BURPSUITE = "burpsuite"
const val ROUTE_WORKSPACE = "workspace"
const val ROUTE_PERMISSIONS = "permissions"
const val ROUTE_ENVIRONMENTS = "environments"
const val ROUTE_MENU = "menu"
const val ROUTE_BLACKHAT = "blackhat"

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
    if (route == ROUTE_SHELL) navController.popBackStack(ROUTE_SHELL, inclusive = false)
    else navController.navigate(route) { launchSingleTop = true }
  }

  // The app opens on the bare terminal; MENU (or the "menu" command) opens the main page.
  val context = LocalContext.current
  val prefs = remember { context.getSharedPreferences("sa4c_ui", android.content.Context.MODE_PRIVATE) }
  var autoShowMenu by remember { mutableStateOf(prefs.getBoolean("auto_menu", false)) }
  val openMenu: () -> Unit = { navController.navigate(ROUTE_MENU) { launchSingleTop = true } }
  val backToTerminal: () -> Unit = { navController.popBackStack(ROUTE_SHELL, inclusive = false) }
  var autoShown by rememberSaveable { mutableStateOf(false) }
  var handledRequest by rememberSaveable { mutableIntStateOf(shellVm.menuRequest) }
  LaunchedEffect(shellVm.menuRequest) {
    if (shellVm.menuRequest > handledRequest) openMenu()
    handledRequest = shellVm.menuRequest
  }

  Sa4cTerminalTheme(darkTheme = darkTheme) {
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
      Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = if (currentRoute == ROUTE_SHELL) Color.Black else MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
          Sa4cHeader(
            subtitle = if (currentRoute == ROUTE_SHELL) "Powerful Terminal for Hackers" else "All-in-One Cyber Toolkit",
            onMore = if (currentRoute == ROUTE_MENU) null else openMenu,
            modifier = Modifier.statusBarsPadding(),
          )
        },
      ) { innerPadding ->
        // Consume what is already padded so the screens' imePadding() does not add it again.
        Row(modifier = Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)) {
          Box(modifier = Modifier.weight(1f).fillMaxSize()) {
            NavHost(navController = navController, startDestination = ROUTE_SHELL) {
              composable(ROUTE_SHELL) { ShellScreen(vm = shellVm, onMenu = openMenu) }
              composable(ROUTE_MENU) {
                Sa4cMenu(
                  shellVm = shellVm,
                  autoShow = autoShowMenu,
                  onAutoShow = {
                    autoShowMenu = it
                    prefs.edit().putBoolean("auto_menu", it).apply()
                  },
                  onNavigate = { navController.navigate(it) { launchSingleTop = true } },
                  onTerminal = backToTerminal,
                )
              }
              composable(ROUTE_BLACKHAT) {
                // Activity scope keeps the scan results when the page is closed and opened again.
                val owner = LocalContext.current as ComponentActivity
                MultiOsintApp(
                  viewModel = viewModel<OsintViewModel>(owner),
                  onTerminal = { shellVm.runInNewTab(it); navigateToRoute(ROUTE_SHELL) },
                )
              }
              composable(ROUTE_NMAP) {
                NmapScreen(onTerminal = { shellVm.runInNewTab(it); navigateToRoute(ROUTE_SHELL) })
              }
              composable(ROUTE_NIKTO) {
                NiktoScreen(onTerminal = { shellVm.runInNewTab(it); navigateToRoute(ROUTE_SHELL) })
              }
              composable(ROUTE_FFUF) {
                FfufScreen(onTerminal = { shellVm.runInNewTab(it); navigateToRoute(ROUTE_SHELL) })
              }
              composable(ROUTE_SQLMAP) {
                SqlmapScreen(onTerminal = { shellVm.runInNewTab(it); navigateToRoute(ROUTE_SHELL) })
              }
              composable(ROUTE_AMASS) {
                AmassScreen(onTerminal = { shellVm.runInNewTab(it); navigateToRoute(ROUTE_SHELL) })
              }
              composable(ROUTE_METASPLOIT) {
                MetasploitScreen(vm = shellVm, onTerminal = { shellVm.runInNewTab(it); navigateToRoute(ROUTE_SHELL) })
              }
              composable(ROUTE_AIRCRACK) {
                AircrackScreen(vm = shellVm, onTerminal = { shellVm.runInNewTab(it); navigateToRoute(ROUTE_SHELL) })
              }
              composable(ROUTE_WIRESHARK) {
                WiresharkScreen(vm = shellVm, onTerminal = { shellVm.runInNewTab(it); navigateToRoute(ROUTE_SHELL) })
              }
              composable(ROUTE_ETTERCAP) {
                EttercapScreen(vm = shellVm, onTerminal = { shellVm.runInNewTab(it); navigateToRoute(ROUTE_SHELL) })
              }
              composable(ROUTE_BURPSUITE) {
                BurpScreen(
                  vm = shellVm,
                  onOpenDesktop = { navigateToRoute(ROUTE_DESKTOP) },
                  onTerminal = { shellVm.runInNewTab(it); navigateToRoute(ROUTE_SHELL) },
                )
              }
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
          LaunchedEffect(Unit) {
            if (autoShowMenu && !autoShown) openMenu()
            autoShown = true
          }
        }
      }
    }
  }
}
