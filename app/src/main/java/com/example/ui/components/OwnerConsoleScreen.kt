package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.cloud.CloudRoles
import com.example.cloud.CloudUiState
import com.example.cloud.LocationTrailPoint
import com.example.cloud.ManagedDeviceDoc
import com.example.cloud.RemoteCommand
import com.example.data.WorkGuardDatabase
import com.example.ui.CloudControlViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OwnerConsoleScreen(
    cloudViewModel: CloudControlViewModel,
    onSignOut: () -> Unit,
    onOpenLocalAdminSheet: () -> Unit,
) {
    val devicesState by cloudViewModel.adminDevicesState.collectAsStateWithLifecycle()
    val busyIds by cloudViewModel.busyDeviceIds.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val cs = MaterialTheme.colorScheme

    var releaseTarget by remember { mutableStateOf<ManagedDeviceDoc?>(null) }
    var deleteTarget by remember { mutableStateOf<ManagedDeviceDoc?>(null) }
    var renameTarget by remember { mutableStateOf<ManagedDeviceDoc?>(null) }
    var usbLockConfirmTarget by remember { mutableStateOf<ManagedDeviceDoc?>(null) }
    var appControlsConfirmTarget by remember { mutableStateOf<ManagedDeviceDoc?>(null) }
    var rebootConfirmTarget by remember { mutableStateOf<ManagedDeviceDoc?>(null) }
    var appsScreenDeviceId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(cloudViewModel) {
        cloudViewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val currentDevices = (devicesState as? CloudUiState.Success)?.data.orEmpty()
    val activeAppsDevice = appsScreenDeviceId?.let { id -> currentDevices.firstOrNull { it.id == id } }
    if (activeAppsDevice != null) {
        InstalledAppsScreen(
            device = activeAppsDevice,
            isBusy = activeAppsDevice.id in busyIds,
            onBack = { appsScreenDeviceId = null },
            onRefreshApps = {
                cloudViewModel.sendCommand(activeAppsDevice, RemoteCommand.REFRESH_APPS)
            },
            onSaveLockedPackages = { nextPackages ->
                cloudViewModel.updatePolicy(activeAppsDevice, lockedPackages = nextPackages)
            },
        )
        return
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = cs.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .padding(horizontal = 20.dp),
            ) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Owner Console",
                        style = MaterialTheme.typography.headlineMedium,
                        color = cs.onBackground,
                    )
                    Text(
                        text = cloudViewModel.currentUserEmail,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenLocalAdminSheet,
                        modifier = Modifier.testTag("owner_local_settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = "Local device setup",
                            tint = cs.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onSignOut,
                        modifier = Modifier.testTag("owner_sign_out_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Logout,
                            contentDescription = "Sign out",
                            tint = cs.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = cs.primaryContainer.copy(alpha = 0.45f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudDone,
                        contentDescription = null,
                        tint = cs.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Managed account: ${CloudRoles.MANAGED_DEVICE_EMAIL} • USB Debugging: Unlocked",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onPrimaryContainer,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            when (val state = devicesState) {
                CloudUiState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
                is CloudUiState.Error -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        EmptyStateCard(
                            icon = Icons.Outlined.Shield,
                            title = "Cloud sync error",
                            description = state.message,
                        )
                    }
                }
                is CloudUiState.Success -> {
                    val devices = state.data
                    if (devices.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            EmptyStateCard(
                                icon = Icons.Outlined.PhoneAndroid,
                                title = "No enrolled phones yet",
                                description = "On the work phone, open WorkGuard → Admin icon → Sign in with Google using ${CloudRoles.MANAGED_DEVICE_EMAIL}. It will appear here automatically.",
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(devices, key = { it.id }) { device ->
                                ManagedDeviceCard(
                                    device = device,
                                    isBusy = device.id in busyIds,
                                    onToggleFactoryReset = { enabled ->
                                        cloudViewModel.updatePolicy(device, blockFactoryReset = enabled)
                                    },
                                    onToggleWifiLock = { enabled ->
                                        cloudViewModel.updatePolicy(device, lockWifi = enabled)
                                    },
                                    onToggleChrome = { enabled ->
                                        cloudViewModel.updatePolicy(device, blockChromeIncognito = enabled)
                                    },
                                    onToggleUninstall = { enabled ->
                                        cloudViewModel.updatePolicy(device, blockUninstall = enabled)
                                    },
                                    onToggleAirplaneMode = { enabled ->
                                        cloudViewModel.updatePolicy(device, blockAirplaneMode = enabled)
                                    },
                                    onToggleLocation = { enabled ->
                                        cloudViewModel.updatePolicy(device, lockLocation = enabled)
                                    },
                                    onToggleUnknownInstalls = { enabled ->
                                        cloudViewModel.updatePolicy(device, blockUnknownInstalls = enabled)
                                    },
                                    onToggleUsbDebugging = { enabled ->
                                        if (enabled) {
                                            usbLockConfirmTarget = device
                                        } else {
                                            cloudViewModel.updatePolicy(device, lockUsbDebugging = false)
                                        }
                                    },
                                    onToggleAppControls = { enabled ->
                                        if (enabled) {
                                            appControlsConfirmTarget = device
                                        } else {
                                            cloudViewModel.updatePolicy(device, lockAppControls = false)
                                        }
                                    },
                                    onToggleSafeBoot = { enabled ->
                                        cloudViewModel.updatePolicy(device, blockSafeBoot = enabled)
                                    },
                                    onToggleAddAccounts = { enabled ->
                                        cloudViewModel.updatePolicy(device, blockAddAccounts = enabled)
                                    },
                                    onToggleHotspot = { enabled ->
                                        cloudViewModel.updatePolicy(device, blockHotspot = enabled)
                                    },
                                    onToggleUsbTransfer = { enabled ->
                                        cloudViewModel.updatePolicy(device, blockUsbTransfer = enabled)
                                    },
                                    onToggleDateTime = { enabled ->
                                        cloudViewModel.updatePolicy(device, blockDateTimeChange = enabled)
                                    },
                                    onToggleScreenCapture = { enabled ->
                                        cloudViewModel.updatePolicy(device, blockScreenCapture = enabled)
                                    },
                                    onToggleBluetooth = { enabled ->
                                        cloudViewModel.updatePolicy(device, blockBluetooth = enabled)
                                    },
                                    onToggleExternalStorage = { enabled ->
                                        cloudViewModel.updatePolicy(device, blockExternalStorage = enabled)
                                    },
                                    onToggleAppOpenPinLock = { enabled ->
                                        cloudViewModel.updatePolicy(device, lockAppOpenWithPin = enabled)
                                    },
                                    onToggleLiveLocation = { enabled ->
                                        cloudViewModel.updatePolicy(device, shareLiveLocation = enabled)
                                    },
                                    onRefreshLocation = {
                                        cloudViewModel.sendCommand(device, RemoteCommand.REFRESH_LOCATION)
                                    },
                                    onClearLocationHistory = {
                                        cloudViewModel.clearLocationHistory(device)
                                    },
                                    onLockNewApp = { entry ->
                                        val pkg = entry.substringBefore('|')
                                        val nextLocked = (device.lockedPackages + pkg).distinct()
                                        val nextAlerts = device.newInstalledApps.filterNot { it.substringBefore('|') == pkg }
                                        cloudViewModel.updatePolicy(
                                            device = device,
                                            lockedPackages = nextLocked,
                                            newInstalledApps = nextAlerts,
                                        )
                                    },
                                    onDismissNewApp = { entry ->
                                        val pkg = entry.substringBefore('|')
                                        val nextAlerts = device.newInstalledApps.filterNot { it.substringBefore('|') == pkg }
                                        cloudViewModel.dismissNewAppAlerts(device, nextAlerts)
                                    },
                                    onDismissAllNewApps = {
                                        cloudViewModel.dismissNewAppAlerts(device, emptyList())
                                    },
                                    onOpenInstalledApps = { appsScreenDeviceId = device.id },
                                    onApplyNow = { cloudViewModel.sendCommand(device, RemoteCommand.APPLY) },
                                    onLockScreen = { cloudViewModel.sendCommand(device, RemoteCommand.LOCK_SCREEN) },
                                    onRequestReboot = { rebootConfirmTarget = device },
                                    onRequestRelease = { releaseTarget = device },
                                    onRequestRename = { renameTarget = device },
                                    onRequestDelete = { deleteTarget = device },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    }

    releaseTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { releaseTarget = null },
            title = { Text("Release Device Owner?") },
            text = {
                Text("This will remotely unsuspend all apps and clear Device Owner locks on ${target.deviceLabel}.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        releaseTarget = null
                        cloudViewModel.sendCommand(target, RemoteCommand.RELEASE_OWNER)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error),
                    modifier = Modifier.testTag("confirm_remote_release_button"),
                ) {
                    Text("Release All")
                }
            },
            dismissButton = {
                TextButton(onClick = { releaseTarget = null }) { Text("Cancel") }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Remove device record?") },
            text = {
                Text("Remove ${target.deviceLabel} from your Owner Console list. This does not unlock the phone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        deleteTarget = null
                        cloudViewModel.deleteDevice(target)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error),
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }

    renameTarget?.let { target ->
        var labelInput by remember(target.id) { mutableStateOf(target.deviceLabel) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename device") },
            text = {
                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { if (it.length <= 60) labelInput = it },
                    label = { Text("Device label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        renameTarget = null
                        cloudViewModel.updatePolicy(target, deviceLabel = labelInput)
                    },
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            },
        )
    }

    usbLockConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { usbLockConfirmTarget = null },
            title = { Text("Lock USB Debugging?") },
            text = {
                Text("Turning this ON blocks ADB and USB debugging on ${target.deviceLabel}. Keep internet ON so you can turn it back OFF anytime from Owner Console.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        usbLockConfirmTarget = null
                        cloudViewModel.updatePolicy(target, lockUsbDebugging = true)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error),
                    modifier = Modifier.testTag("confirm_usb_lock_button"),
                ) {
                    Text("Lock USB")
                }
            },
            dismissButton = {
                TextButton(onClick = { usbLockConfirmTarget = null }) { Text("Cancel") }
            },
        )
    }

    appControlsConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { appControlsConfirmTarget = null },
            title = { Text("Block Force Stop & Clear Data?") },
            text = {
                Text("Prevents stopping or clearing app data in Settings on ${target.deviceLabel}, keeping WorkGuard running in the background. You can turn this OFF anytime from Owner Console.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        appControlsConfirmTarget = null
                        cloudViewModel.updatePolicy(target, lockAppControls = true)
                    },
                    modifier = Modifier.testTag("confirm_app_controls_lock_button"),
                ) {
                    Text("Enable Lock")
                }
            },
            dismissButton = {
                TextButton(onClick = { appControlsConfirmTarget = null }) { Text("Cancel") }
            },
        )
    }

    rebootConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { rebootConfirmTarget = null },
            title = { Text("Reboot device?") },
            text = {
                Text("Remotely restart ${target.deviceLabel}? Background sync will resume automatically after boot.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        rebootConfirmTarget = null
                        cloudViewModel.sendCommand(target, RemoteCommand.REBOOT)
                    },
                    modifier = Modifier.testTag("confirm_remote_reboot_button"),
                ) {
                    Text("Reboot")
                }
            },
            dismissButton = {
                TextButton(onClick = { rebootConfirmTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManagedDeviceCard(
    device: ManagedDeviceDoc,
    isBusy: Boolean,
    onToggleFactoryReset: (Boolean) -> Unit,
    onToggleWifiLock: (Boolean) -> Unit,
    onToggleChrome: (Boolean) -> Unit,
    onToggleUninstall: (Boolean) -> Unit,
    onToggleAirplaneMode: (Boolean) -> Unit,
    onToggleLocation: (Boolean) -> Unit,
    onToggleUnknownInstalls: (Boolean) -> Unit,
    onToggleUsbDebugging: (Boolean) -> Unit,
    onToggleAppControls: (Boolean) -> Unit,
    onToggleSafeBoot: (Boolean) -> Unit,
    onToggleAddAccounts: (Boolean) -> Unit,
    onToggleHotspot: (Boolean) -> Unit,
    onToggleUsbTransfer: (Boolean) -> Unit,
    onToggleDateTime: (Boolean) -> Unit,
    onToggleScreenCapture: (Boolean) -> Unit,
    onToggleBluetooth: (Boolean) -> Unit,
    onToggleExternalStorage: (Boolean) -> Unit,
    onToggleAppOpenPinLock: (Boolean) -> Unit,
    onToggleLiveLocation: (Boolean) -> Unit,
    onRefreshLocation: () -> Unit,
    onClearLocationHistory: () -> Unit,
    onLockNewApp: (String) -> Unit,
    onDismissNewApp: (String) -> Unit,
    onDismissAllNewApps: () -> Unit,
    onOpenInstalledApps: () -> Unit,
    onApplyNow: () -> Unit,
    onLockScreen: () -> Unit,
    onRequestReboot: () -> Unit,
    onRequestRelease: () -> Unit,
    onRequestRename: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val pending = device.parsedCommand != RemoteCommand.NONE
    val lastSeenMs = device.lastSeenAt?.toDate()?.time
    val catalogLabels = remember {
        WorkGuardDatabase.DEFAULT_APP_CATALOG.associate { it.packageName to it.appName }
    }
    val lockedPreview = remember(device.lockedPackages) {
        if (device.lockedPackages.isEmpty()) {
            "No apps locked"
        } else {
            val names = device.lockedPackages.take(3).map { catalogLabels[it] ?: it.substringAfterLast('.') }
            val extra = (device.lockedPackages.size - 3).coerceAtLeast(0)
            if (extra > 0) "${names.joinToString(", ")} + $extra more"
            else names.joinToString(", ")
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outlineVariant),
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(if (device.ownerActive) cs.secondaryContainer else cs.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PhoneAndroid,
                        contentDescription = null,
                        tint = if (device.ownerActive) cs.onSecondaryContainer else cs.onSurfaceVariant,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.deviceLabel.ifBlank { "Work Phone" },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                    )
                    Text(
                        text = buildString {
                            append(device.androidVersion.ifBlank { "Android" })
                            if (device.batteryPercent in 0..100) {
                                append(" • ${device.batteryPercent}%")
                            }
                            if (lastSeenMs != null) {
                                append(" • ")
                                append(formatRelativeTime(lastSeenMs))
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRequestRename) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Rename device", tint = cs.onSurfaceVariant)
                }
                IconButton(onClick = onRequestDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove record", tint = cs.onSurfaceVariant)
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    text = if (device.ownerActive) "Device Owner Active" else "Standard Mode",
                    containerColor = if (device.ownerActive) cs.secondaryContainer else cs.tertiaryContainer,
                    contentColor = if (device.ownerActive) cs.onSecondaryContainer else cs.onTertiaryContainer,
                    icon = if (device.ownerActive) Icons.Outlined.Shield else Icons.Outlined.Lock,
                )
                if (pending || isBusy) {
                    StatusPill(
                        text = "Syncing ${device.parsedCommand.wireValue}",
                        containerColor = cs.primaryContainer,
                        contentColor = cs.onPrimaryContainer,
                        icon = Icons.Outlined.Sync,
                    )
                }
            }

            if (device.lastSyncSummary.isNotBlank()) {
                Text(
                    text = device.lastSyncSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }

            if (device.newInstalledApps.isNotEmpty()) {
                NewAppAlertsBanner(
                    newApps = device.newInstalledApps,
                    enabled = !isBusy,
                    onLockApp = onLockNewApp,
                    onDismissApp = onDismissNewApp,
                    onDismissAll = onDismissAllNewApps,
                )
            }

            LiveLocationBox(
                device = device,
                isBusy = isBusy,
                onToggleSharing = onToggleLiveLocation,
                onRefreshLocation = onRefreshLocation,
                onClearHistory = onClearLocationHistory,
            )

            HorizontalDivider(color = cs.outlineVariant)

            PolicyToggleRow("Block Factory Reset", "Disable Erase all data in Settings", device.blockFactoryReset, !isBusy, onToggleFactoryReset)
            PolicyToggleRow("Lock Wi-Fi", "Lock ON/OFF toggle (Android 13+) & edits", device.lockWifi, !isBusy, onToggleWifiLock)
            PolicyToggleRow("Lock Airplane Mode", "Prevent turning Airplane Mode ON", device.blockAirplaneMode, !isBusy, onToggleAirplaneMode)
            PolicyToggleRow("Lock Location", "Prevent changing GPS / Location toggle", device.lockLocation, !isBusy, onToggleLocation)
            PolicyToggleRow("Block Chrome / APK Installs", "Block unknown sources (Play Store stays allowed)", device.blockUnknownInstalls, !isBusy, onToggleUnknownInstalls)
            PolicyToggleRow("Chrome Incognito Lock", "Disable Incognito & enforce SafeSearch", device.blockChromeIncognito, !isBusy, onToggleChrome)
            PolicyToggleRow("Uninstall Protection", "Prevent removing WorkGuard", device.blockUninstall, !isBusy, onToggleUninstall)
            PolicyToggleRow("Lock USB Debugging", "Default OFF • Disable ADB & Developer debugging", device.lockUsbDebugging, !isBusy, onToggleUsbDebugging)
            PolicyToggleRow("Block Force Stop & Clear Data", "Stop users from killing WorkGuard in Settings", device.lockAppControls, !isBusy, onToggleAppControls)
            PolicyToggleRow("Block Safe Boot", "Prevent Safe Mode bypass on restart", device.blockSafeBoot, !isBusy, onToggleSafeBoot)
            PolicyToggleRow("Block Add Account / Guest", "Prevent adding new Gmail or guest user", device.blockAddAccounts, !isBusy, onToggleAddAccounts)
            PolicyToggleRow("Block Hotspot / Tethering", "Prevent sharing mobile internet", device.blockHotspot, !isBusy, onToggleHotspot)
            PolicyToggleRow("Block USB File Transfer", "Charging stays ON; blocks PC data copy", device.blockUsbTransfer, !isBusy, onToggleUsbTransfer)
            PolicyToggleRow("Lock Date & Time", "Prevent changing system clock", device.blockDateTimeChange, !isBusy, onToggleDateTime)
            PolicyToggleRow("Block Screenshots & Recording", "Stop screen captures across apps", device.blockScreenCapture, !isBusy, onToggleScreenCapture)
            PolicyToggleRow("Block Bluetooth", "Disable Bluetooth pairing and file sharing", device.blockBluetooth, !isBusy, onToggleBluetooth)
            PolicyToggleRow("Block SD Card / OTG Pendrive", "Disable mounting external storage media", device.blockExternalStorage, !isBusy, onToggleExternalStorage)
            PolicyToggleRow("Lock WorkGuard with PIN", "Require Admin PIN to open WorkGuard (sync stays ON)", device.lockAppOpenWithPin, !isBusy, onToggleAppOpenPinLock)

            HorizontalDivider(color = cs.outlineVariant)

            // Separate Installed Apps Menu trigger (keeps main Owner Console short and clean)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = cs.surfaceVariant.copy(alpha = 0.45f),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "App Locks • ${device.lockedPackages.size} locked • ${device.installedApps.size} installed",
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                    )
                    Text(
                        text = lockedPreview,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onOpenInstalledApps,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("open_installed_apps_button"),
                    ) {
                        Icon(Icons.Outlined.Apps, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Installed Apps & Categories")
                    }
                }
            }

            HorizontalDivider(color = cs.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onApplyNow,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Apply")
                }
                OutlinedButton(
                    onClick = onLockScreen,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Lock Screen")
                }
            }
            OutlinedButton(
                onClick = onRequestReboot,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("remote_reboot_button"),
            ) {
                Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Reboot Phone")
            }
            OutlinedButton(
                onClick = onRequestRelease,
                enabled = !isBusy,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.error),
                border = BorderStroke(1.dp, cs.error.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Remote Release Device Owner & Unlock All")
            }
        }
    }
}

@Composable
private fun LiveLocationBox(
    device: ManagedDeviceDoc,
    isBusy: Boolean,
    onToggleSharing: (Boolean) -> Unit,
    onRefreshLocation: () -> Unit,
    onClearHistory: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val lat = device.locationLat
    val lng = device.locationLng
    val updatedMs = device.locationUpdatedAt?.toDate()?.time
    val hasFix = lat != null && lng != null

    val badgeText = when {
        !device.shareLiveLocation -> "Paused"
        device.locationSharingActive && hasFix -> "LIVE"
        device.locationSharingActive -> "Waiting GPS"
        else -> "Permission Needed"
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("live_location_box"),
        shape = MaterialTheme.shapes.medium,
        color = cs.primaryContainer.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.28f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.LocationOn,
                    contentDescription = "Live location",
                    tint = if (device.shareLiveLocation && device.locationSharingActive) cs.primary else cs.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Live Location • $badgeText",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                    )
                    if (updatedMs != null) {
                        Text(
                            text = "Updated ${formatRelativeTime(updatedMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = onRefreshLocation,
                    enabled = !isBusy && device.shareLiveLocation,
                    modifier = Modifier.testTag("refresh_location_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh live location",
                        tint = cs.primary,
                    )
                }
                Switch(
                    checked = device.shareLiveLocation,
                    enabled = !isBusy,
                    onCheckedChange = onToggleSharing,
                )
            }

            if (hasFix) {
                var showFullscreenMap by remember(device.id) { mutableStateOf(false) }
                var showRouteTrail by remember(device.id) { mutableStateOf(true) }
                val routePoints = remember(device.locationHistory) {
                    LocationTrailPoint.decodeAll(device.locationHistory)
                }
                val coordsText = String.format(java.util.Locale.US, "%.6f, %.6f", lat, lng)
                val isLiveNow = device.shareLiveLocation && device.locationSharingActive
                val deviceDisplayName = device.deviceLabel.ifBlank { "Work Phone" }
                val openGoogleMaps = {
                    val label = Uri.encode(deviceDisplayName)
                    val geoUri = Uri.parse("geo:$lat,$lng?q=$lat,$lng($label)")
                    val mapsIntent = Intent(Intent.ACTION_VIEW, geoUri)
                    val webFallback = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://maps.google.com/?q=$lat,$lng"),
                    )
                    try {
                        context.startActivity(mapsIntent)
                    } catch (_: Exception) {
                        try {
                            context.startActivity(webFallback)
                        } catch (_: Exception) {
                            // No maps/browser installed
                        }
                    }
                }

                InteractiveOsmMap(
                    latitude = lat,
                    longitude = lng,
                    accuracyMeters = device.locationAccuracyM,
                    isLive = isLiveNow,
                    deviceLabel = deviceDisplayName,
                    routeHistory = routePoints,
                    showRouteTrail = showRouteTrail,
                    onExpandClick = { showFullscreenMap = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                        .testTag("embedded_live_map"),
                )

                if (routePoints.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        FilterChip(
                            selected = showRouteTrail,
                            onClick = { showRouteTrail = !showRouteTrail },
                            label = { Text("Route trail • ${routePoints.size}") },
                            modifier = Modifier.testTag("toggle_route_trail_chip"),
                        )
                        TextButton(
                            onClick = onClearHistory,
                            enabled = !isBusy,
                            modifier = Modifier.testTag("clear_route_trail_button"),
                        ) {
                            Text("Clear Trail")
                        }
                    }
                }

                if (showFullscreenMap) {
                    FullscreenLiveMapDialog(
                        deviceLabel = deviceDisplayName,
                        latitude = lat,
                        longitude = lng,
                        accuracyMeters = device.locationAccuracyM,
                        address = device.locationAddress,
                        updatedText = updatedMs?.let { "Updated ${formatRelativeTime(it)}" },
                        isLive = isLiveNow,
                        routeHistory = routePoints,
                        showRouteTrail = showRouteTrail,
                        onOpenGoogleMaps = openGoogleMaps,
                        onDismiss = { showFullscreenMap = false },
                    )
                }

                if (device.locationAddress.isNotBlank()) {
                    Text(
                        text = device.locationAddress,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurface,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = buildString {
                            append(coordsText)
                            val acc = device.locationAccuracyM
                            if (acc != null && acc > 0.0) {
                                append(" (±${acc.toInt()}m)")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { clipboard.setText(AnnotatedString(coordsText)) },
                        modifier = Modifier.testTag("copy_location_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "Copy coordinates",
                            modifier = Modifier.size(18.dp),
                            tint = cs.onSurfaceVariant,
                        )
                    }
                }
                OutlinedButton(
                    onClick = openGoogleMaps,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_location_maps_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open in Google Maps")
                }
            } else {
                Text(
                    text = if (device.shareLiveLocation) {
                        "Waiting for live GPS fix… Make sure Location & permission are ON on the work phone (visible notification stays ON)."
                    } else {
                        "Live location sharing is paused."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NewAppAlertsBanner(
    newApps: List<String>,
    enabled: Boolean,
    onLockApp: (String) -> Unit,
    onDismissApp: (String) -> Unit,
    onDismissAll: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("new_app_alerts_banner"),
        shape = MaterialTheme.shapes.medium,
        color = cs.tertiaryContainer.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, cs.tertiary.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "New App Installed • ${newApps.size}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onTertiaryContainer,
                )
                if (newApps.size > 1) {
                    TextButton(
                        onClick = onDismissAll,
                        enabled = enabled,
                    ) {
                        Text("Dismiss All")
                    }
                }
            }
            newApps.take(5).forEach { entry ->
                val pkg = entry.substringBefore('|')
                val label = entry.substringAfter('|', pkg).ifBlank { pkg }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = cs.onTertiaryContainer,
                        )
                        Text(
                            text = pkg,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onTertiaryContainer.copy(alpha = 0.78f),
                        )
                    }
                    TextButton(
                        onClick = { onDismissApp(entry) },
                        enabled = enabled,
                    ) {
                        Text("OK")
                    }
                    Button(
                        onClick = { onLockApp(entry) },
                        enabled = enabled,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text("Lock")
                    }
                }
            }
        }
    }
}

@Composable
private fun PolicyToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}
