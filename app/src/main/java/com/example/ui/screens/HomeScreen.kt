package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AirplanemodeInactive
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.WifiLock
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.WorkGuardUiState
import com.example.ui.components.StatusPill
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald500
import com.example.ui.theme.SlateNavy800
import com.example.ui.theme.SlateNavy900

@Composable
fun HomeScreen(
    state: WorkGuardUiState,
    onToggleAirplane: (Boolean) -> Unit,
    onToggleLocation: (Boolean) -> Unit,
    onToggleWifi: (Boolean) -> Unit,
    onToggleMobileData: (Boolean) -> Unit,
    onToggleUninstall: (Boolean) -> Unit,
    onApplyPolicy: () -> Unit,
    onEnterWorkMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val s = state.securitySettings
    val isOwner = state.deviceOwnerStatus.isDeviceOwner

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Compact Status Header Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .background(Brush.linearGradient(colors = listOf(SlateNavy900, SlateNavy800)))
                    .padding(20.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    StatusPill(
                        text = if (isOwner) "Device Owner Active" else "Standard Mode",
                        containerColor = if (isOwner) Emerald500.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.16f),
                        contentColor = if (isOwner) Emerald400 else Color.White,
                        icon = if (isOwner) Icons.Outlined.CheckCircle else Icons.Outlined.Shield,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "${state.activeLocksCount} System Locks • ${state.lockedCount} Apps Locked",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isOwner) {
                            "Ready to apply locks on this phone"
                        } else {
                            "Open Settings icon above for one-time Device Owner setup"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.82f),
                    )
                }
            }
        }

        // 5 Clean Instant Lock Switches
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = cs.surface,
                border = BorderStroke(1.dp, cs.outlineVariant),
            ) {
                Column {
                    LockToggleRow(
                        icon = Icons.Outlined.AirplanemodeInactive,
                        title = "Airplane Mode Lock",
                        subtitle = "Block turning on Airplane Mode",
                        checked = s.blockAirplaneMode,
                        onCheckedChange = onToggleAirplane,
                        testTag = "toggle_airplane_lock",
                    )
                    RowDivider()
                    LockToggleRow(
                        icon = Icons.Outlined.LocationOn,
                        title = "Location Lock",
                        subtitle = "Keep GPS / Location ON",
                        checked = s.blockLocationChanges,
                        onCheckedChange = onToggleLocation,
                        testTag = "toggle_location_lock",
                    )
                    RowDivider()
                    LockToggleRow(
                        icon = Icons.Outlined.WifiLock,
                        title = "Wi-Fi Lock",
                        subtitle = "Block Wi-Fi setting changes",
                        checked = s.blockWifiChanges,
                        onCheckedChange = onToggleWifi,
                        testTag = "toggle_wifi_lock",
                    )
                    RowDivider()
                    LockToggleRow(
                        icon = Icons.Outlined.SignalCellularAlt,
                        title = "Mobile Data Lock",
                        subtitle = "Block mobile network changes",
                        checked = s.blockMobileDataChanges,
                        onCheckedChange = onToggleMobileData,
                        testTag = "toggle_mobile_data_lock",
                    )
                    RowDivider()
                    LockToggleRow(
                        icon = Icons.Outlined.Lock,
                        title = "Uninstall Lock",
                        subtitle = "Prevent app removal (Device Owner)",
                        checked = s.uninstallProtectionRequested,
                        onCheckedChange = onToggleUninstall,
                        testTag = "toggle_uninstall_lock",
                    )
                }
            }
        }

        // 2 Big Primary Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = onApplyPolicy,
                    enabled = !state.isApplyingPolicy,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .testTag("apply_all_policy_button"),
                ) {
                    Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (state.isApplyingPolicy) "Applying…" else "Apply Locks", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onEnterWorkMode,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .testTag("enter_work_mode_button"),
                ) {
                    Icon(Icons.Outlined.WorkOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Work Mode", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun LockToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (checked) cs.secondaryContainer else cs.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) cs.onSecondaryContainer else cs.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = cs.onSecondary,
                checkedTrackColor = cs.secondary,
            ),
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun RowDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 70.dp, end = 16.dp)
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}
