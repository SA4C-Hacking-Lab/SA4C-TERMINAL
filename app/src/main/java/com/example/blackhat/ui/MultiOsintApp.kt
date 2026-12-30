package com.example.blackhat.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.blackhat.model.AppCopy
import com.example.blackhat.ui.screens.HistoryScreen
import com.example.blackhat.ui.screens.ReconHubScreen
import com.example.blackhat.ui.screens.ToolRunnerScreen
import com.example.blackhat.ui.theme.MultiOsintTheme
import com.example.blackhat.viewmodel.MainViewModel

const val ROUTE_RECON_HUB = "recon_hub"
const val ROUTE_TOOL_RUNNER = "tool_runner"
const val ROUTE_HISTORY = "history"
// The Terminal and Settings tabs were removed: BlackHat OSINT no longer has its own terminal or
// settings screen. Anything that used to open them now hands the command straight to the app's
// one real terminal via [onTerminal], and settings live only in the main SA4C settings page.

private data class TopLevelNavItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

@Composable
fun MultiOsintApp(viewModel: MainViewModel, onTerminal: (String) -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val quickReconTarget by viewModel.quickReconTarget.collectAsStateWithLifecycle()
    val selectedTool by viewModel.selectedTool.collectAsStateWithLifecycle()
    val selectedScanMode by viewModel.selectedScanMode.collectAsStateWithLifecycle()
    val toolTargetInput by viewModel.toolTargetInput.collectAsStateWithLifecycle()
    val executionState by viewModel.executionState.collectAsStateWithLifecycle()

    val copy = AppCopy.forLang(settings.language)
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val topLevelItems = listOf(
        TopLevelNavItem(ROUTE_RECON_HUB, copy.navRecon, Icons.Rounded.Radar, Icons.Outlined.Radar, "nav_recon"),
        TopLevelNavItem(ROUTE_HISTORY, copy.navHistory, Icons.Rounded.History, Icons.Outlined.History, "nav_history"),
    )

    val navigateTopLevel: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    MultiOsintTheme(themeMode = settings.themeMode) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 720.dp
            val showTopNavChrome = currentRoute != ROUTE_TOOL_RUNNER

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.statusBars,
                bottomBar = {
                    if (!useRail && showTopNavChrome) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            windowInsets = WindowInsets.navigationBars,
                        ) {
                            topLevelItems.forEach { item ->
                                val selected = navBackStackEntry?.destination?.hierarchy?.any {
                                    it.route == item.route
                                } == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(item.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.label,
                                        )
                                    },
                                    label = { Text(item.label, maxLines = 1) },
                                    modifier = Modifier.testTag(item.testTag),
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    ),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useRail && showTopNavChrome) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxHeight()
                                .windowInsetsPadding(WindowInsets.navigationBars),
                        ) {
                            topLevelItems.forEach { item ->
                                val selected = navBackStackEntry?.destination?.hierarchy?.any {
                                    it.route == item.route
                                } == true
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(item.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.label,
                                        )
                                    },
                                    label = { Text(item.label) },
                                    modifier = Modifier.testTag(item.testTag),
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    ),
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .let {
                                if (currentRoute == ROUTE_TOOL_RUNNER) {
                                    it.windowInsetsPadding(WindowInsets.navigationBars)
                                } else {
                                    it
                                }
                            },
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_RECON_HUB,
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 840.dp),
                        ) {
                            composable(ROUTE_RECON_HUB) {
                                ReconHubScreen(
                                    language = settings.language,
                                    selectedCategory = selectedCategory,
                                    quickReconTarget = quickReconTarget,
                                    onSelectCategory = viewModel::selectCategory,
                                    onQuickTargetChange = viewModel::updateQuickReconTarget,
                                    onRunFullRecon = { target, mode ->
                                        viewModel.executeFullRecon(target, mode)
                                        navController.navigate(ROUTE_TOOL_RUNNER)
                                    },
                                    onOpenTool = { tool ->
                                        viewModel.openTool(tool)
                                        navController.navigate(ROUTE_TOOL_RUNNER)
                                    },
                                    // There is no OSINT-only terminal any more — this opens the
                                    // app's one real terminal tab instead.
                                    onOpenTerminal = { onTerminal("") },
                                )
                            }

                            composable(ROUTE_TOOL_RUNNER) {
                                ToolRunnerScreen(
                                    tool = selectedTool,
                                    language = settings.language,
                                    scanMode = selectedScanMode,
                                    targetInput = toolTargetInput,
                                    executionState = executionState,
                                    onBack = { navController.popBackStack() },
                                    onSelectScanMode = viewModel::selectScanMode,
                                    onTargetChange = viewModel::updateToolTarget,
                                    onFillSample = viewModel::fillSampleTarget,
                                    onExecute = viewModel::executeSelectedTool,
                                    // Runs in the main SA4C terminal now, not this app's own
                                    // (now removed) terminal engine, so results land in the one
                                    // terminal the person already uses everywhere else.
                                    onRunInTerminal = { commandLine ->
                                        navController.popBackStack()
                                        onTerminal(commandLine)
                                    },
                                    modifier = Modifier.imePadding(),
                                )
                            }

                            composable(ROUTE_HISTORY) {
                                HistoryScreen(
                                    language = settings.language,
                                    historyItems = history,
                                    onDeleteItem = viewModel::deleteHistoryItem,
                                    onClearAll = viewModel::clearHistory,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
