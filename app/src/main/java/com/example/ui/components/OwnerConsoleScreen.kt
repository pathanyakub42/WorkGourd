package com.example.ui.components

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
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhoneAndroid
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.cloud.CloudRoles
import com.example.cloud.CloudUiState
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

    LaunchedEffect(cloudViewModel) {
        cloudViewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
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
                                    onTogglePackage = { pkg ->
                                        val next = if (pkg in device.lockedPackages) {
                                            device.lockedPackages - pkg
                                        } else {
                                            (device.lockedPackages + pkg).distinct()
                                        }
                                        cloudViewModel.updatePolicy(device, lockedPackages = next)
                                    },
                                    onApplyNow = { cloudViewModel.sendCommand(device, RemoteCommand.APPLY) },
                                    onLockScreen = { cloudViewModel.sendCommand(device, RemoteCommand.LOCK_SCREEN) },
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
    onTogglePackage: (String) -> Unit,
    onApplyNow: () -> Unit,
    onLockScreen: () -> Unit,
    onRequestRelease: () -> Unit,
    onRequestRename: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val pending = device.parsedCommand != RemoteCommand.NONE
    val lastSeenMs = device.lastSeenAt?.toDate()?.time
    val catalogOptions = remember {
        WorkGuardDatabase.DEFAULT_APP_CATALOG.filter { !it.isWorkApp }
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

            HorizontalDivider(color = cs.outlineVariant)

            PolicyToggleRow("Block Factory Reset", "Disable Erase all data in Settings", device.blockFactoryReset, !isBusy, onToggleFactoryReset)
            PolicyToggleRow("Lock Wi-Fi", "Lock ON/OFF toggle (Android 13+) & edits", device.lockWifi, !isBusy, onToggleWifiLock)
            PolicyToggleRow("Chrome Incognito Lock", "Disable Incognito & enforce SafeSearch", device.blockChromeIncognito, !isBusy, onToggleChrome)
            PolicyToggleRow("Uninstall Protection", "Prevent removing WorkGuard", device.blockUninstall, !isBusy, onToggleUninstall)

            HorizontalDivider(color = cs.outlineVariant)

            Text(
                text = "Blocked Apps (tap to toggle)",
                style = MaterialTheme.typography.labelLarge,
                color = cs.onSurface,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                catalogOptions.forEach { app ->
                    val isLocked = app.packageName in device.lockedPackages
                    FilterChip(
                        selected = isLocked,
                        onClick = { onTogglePackage(app.packageName) },
                        enabled = !isBusy,
                        label = { Text(app.appName) },
                        modifier = Modifier.height(48.dp),
                    )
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
