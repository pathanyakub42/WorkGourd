package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.AdminTab
import com.example.ui.WorkGuardViewModel
import com.example.ui.components.PinDialog
import com.example.ui.components.SetupBottomSheet
import com.example.ui.screens.AppLockScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.WorkModeScreen
import com.example.ui.theme.WorkGuardTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WorkGuardTheme {
                WorkGuardApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkGuardApp(
    viewModel: WorkGuardViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    if (state.securitySettings.isWorkModeActive) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { innerPadding ->
            WorkModeScreen(
                state = state,
                onLaunchApp = viewModel::launchAllowedApp,
                onRequestAdminUnlock = viewModel::requestExitWorkMode,
                modifier = Modifier.padding(innerPadding),
            )
        }
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = if (state.selectedTab == AdminTab.CONTROLS) "WorkGuard" else "App Lock",
                                style = MaterialTheme.typography.titleLarge,
                            )
                        },
                        actions = {
                            IconButton(
                                onClick = viewModel::openSetupSheet,
                                modifier = Modifier.testTag("open_setup_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Settings,
                                    contentDescription = "Admin setup",
                                    tint = MaterialTheme.colorScheme.onBackground,
                                )
                            }
                        },
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                        ),
                    )
                },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            NavigationBarItem(
                                selected = state.selectedTab == AdminTab.CONTROLS,
                                onClick = { viewModel.selectTab(AdminTab.CONTROLS) },
                                icon = {
                                    Icon(
                                        imageVector = if (state.selectedTab == AdminTab.CONTROLS) Icons.Filled.Shield else Icons.Outlined.Shield,
                                        contentDescription = "Locks",
                                    )
                                },
                                label = { Text("Locks") },
                                modifier = Modifier.testTag("nav_controls"),
                            )
                            NavigationBarItem(
                                selected = state.selectedTab == AdminTab.APPS,
                                onClick = { viewModel.selectTab(AdminTab.APPS) },
                                icon = {
                                    Icon(
                                        imageVector = if (state.selectedTab == AdminTab.APPS) Icons.Filled.Apps else Icons.Outlined.Apps,
                                        contentDescription = "Apps",
                                    )
                                },
                                label = { Text("Apps") },
                                modifier = Modifier.testTag("nav_apps"),
                            )
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useRail) {
                        NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                            NavigationRailItem(
                                selected = state.selectedTab == AdminTab.CONTROLS,
                                onClick = { viewModel.selectTab(AdminTab.CONTROLS) },
                                icon = {
                                    Icon(
                                        imageVector = if (state.selectedTab == AdminTab.CONTROLS) Icons.Filled.Shield else Icons.Outlined.Shield,
                                        contentDescription = "Locks",
                                    )
                                },
                                label = { Text("Locks") },
                                modifier = Modifier.testTag("nav_controls"),
                            )
                            NavigationRailItem(
                                selected = state.selectedTab == AdminTab.APPS,
                                onClick = { viewModel.selectTab(AdminTab.APPS) },
                                icon = {
                                    Icon(
                                        imageVector = if (state.selectedTab == AdminTab.APPS) Icons.Filled.Apps else Icons.Outlined.Apps,
                                        contentDescription = "Apps",
                                    )
                                },
                                label = { Text("Apps") },
                                modifier = Modifier.testTag("nav_apps"),
                            )
                        }
                    }

                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        val contentModifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 720.dp)

                        when (state.selectedTab) {
                            AdminTab.CONTROLS -> HomeScreen(
                                state = state,
                                onToggleAirplane = viewModel::toggleAirplaneLock,
                                onToggleLocation = viewModel::toggleLocationLock,
                                onToggleWifi = viewModel::toggleWifiLock,
                                onToggleMobileData = viewModel::toggleMobileDataLock,
                                onToggleUninstall = viewModel::toggleUninstallProtection,
                                onApplyPolicy = viewModel::applyOsPolicy,
                                onEnterWorkMode = viewModel::enterWorkMode,
                                modifier = contentModifier,
                            )
                            AdminTab.APPS -> AppLockScreen(
                                state = state,
                                onSearchChange = viewModel::updateAppSearch,
                                onToggleLock = viewModel::toggleAppLock,
                                onAddCustomApp = viewModel::addCustomApp,
                                onDeleteCustomApp = viewModel::deleteCustomApp,
                                modifier = contentModifier,
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.showSetupSheet) {
        SetupBottomSheet(
            state = state,
            onDismiss = viewModel::closeSetupSheet,
            onOpenPinModal = viewModel::openPinModal,
            onRefreshStatus = viewModel::refreshStatus,
            onCommandCopied = {
                scope.launch { snackbarHostState.showSnackbar("Command copied") }
            },
        )
    }

    state.pinModalMode?.let { mode ->
        PinDialog(
            mode = mode,
            errorMessage = state.pinError,
            onDismiss = viewModel::dismissPinModal,
            onCreatePin = viewModel::submitNewPin,
            onVerifyPin = viewModel::submitVerifyPin,
        )
    }
}
