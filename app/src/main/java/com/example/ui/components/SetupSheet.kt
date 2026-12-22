package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.PinModalMode
import com.example.ui.WorkGuardUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupBottomSheet(
    state: WorkGuardUiState,
    onDismiss: () -> Unit,
    onOpenPinModal: (PinModalMode) -> Unit,
    onRefreshAndApply: () -> Unit,
    onReleaseClick: () -> Unit,
    onCommandCopied: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val cs = MaterialTheme.colorScheme
    val isOwner = state.deviceOwnerStatus.isDeviceOwner
    val isAdmin = state.deviceOwnerStatus.isAdminActive

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AdminPanelSettings,
                    contentDescription = null,
                    tint = cs.secondary,
                )
                Text(
                    text = "Admin Controls",
                    style = MaterialTheme.typography.headlineSmall,
                    color = cs.onSurface,
                )
            }

            // Admin PIN row
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = cs.surfaceVariant.copy(alpha = 0.5f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.securitySettings.hasAdminPin) "Admin PIN: Set" else "Admin PIN: Not Set",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface,
                        )
                        Text(
                            text = "Protects this admin menu",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Button(
                        onClick = {
                            onOpenPinModal(
                                if (state.securitySettings.hasAdminPin) PinModalMode.ChangePin
                                else PinModalMode.SetupPin,
                            )
                        },
                        modifier = Modifier.height(48.dp).testTag("sheet_pin_button"),
                    ) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (state.securitySettings.hasAdminPin) "Change" else "Set PIN")
                    }
                }
            }

            // Device Owner status + command / 1-click release
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = when {
                            isOwner -> "Device Owner: Active"
                            isAdmin -> "Device Admin: Active"
                            else -> "One-Time Setup"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                    )
                    OutlinedButton(
                        onClick = onRefreshAndApply,
                        modifier = Modifier.height(48.dp).testTag("sheet_refresh_status_button"),
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Check")
                    }
                }
                if (isOwner || isAdmin) {
                    OutlinedButton(
                        onClick = onReleaseClick,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.error),
                        border = BorderStroke(1.dp, cs.error.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("sheet_release_owner_button"),
                    ) {
                        Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isOwner) "Release Device Owner & Unlock All" else "Remove Device Admin")
                    }
                } else {
                    Text(
                        text = "Install WorkGuard on a fresh phone (no Google account), then run once:",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                    MonospaceCommandCard(
                        command = state.deviceOwnerStatus.provisioningCommand,
                        onCopied = onCommandCopied,
                    )
                    Text(
                        text = "Note: Once Device Owner is active, the 1-click \"Release & Unlock All\" button appears right here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.VerifiedUser,
                    contentDescription = null,
                    tint = cs.secondary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "No camera, mic, or background location tracking.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}
