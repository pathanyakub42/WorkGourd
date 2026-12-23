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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import com.example.cloud.AccountRole
import com.example.cloud.CloudRoles
import com.example.ui.PinModalMode
import com.example.ui.WorkGuardUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupBottomSheet(
    state: WorkGuardUiState,
    signedInEmail: String?,
    accountRole: AccountRole?,
    isAuthLoading: Boolean,
    authErrorMessage: String? = null,
    onDismiss: () -> Unit,
    onGoogleSignIn: () -> Unit,
    onSignOut: () -> Unit,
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
                .verticalScroll(rememberScrollState())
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
                    text = "Admin & Cloud Controls",
                    style = MaterialTheme.typography.headlineSmall,
                    color = cs.onSurface,
                )
            }

            // Cloud Control (Google Sign-In)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = cs.primaryContainer.copy(alpha = 0.45f),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (signedInEmail != null) Icons.Outlined.CloudDone else Icons.Outlined.Cloud,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Cloud Control",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onPrimaryContainer,
                        )
                    }

                    if (signedInEmail == null) {
                        Text(
                            text = "Sign in with ${CloudRoles.ADMIN_EMAIL} to open Owner Console, or ${CloudRoles.MANAGED_DEVICE_EMAIL} to connect this work phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                        Button(
                            onClick = onGoogleSignIn,
                            enabled = !isAuthLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("google_sign_in_button"),
                        ) {
                            if (isAuthLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = cs.onPrimary,
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Text("Sign in with Google")
                            }
                        }
                    } else {
                        val roleText = when (accountRole) {
                            AccountRole.ADMIN -> "Owner Admin (Full Remote Control)"
                            AccountRole.MANAGED_DEVICE -> "Managed Work Device (Connected)"
                            else -> "Unauthorized account — access blocked"
                        }
                        Text(
                            text = "$signedInEmail\n$roleText",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurface,
                        )
                        OutlinedButton(
                            onClick = onSignOut,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("sheet_sign_out_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Logout,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Sign Out")
                        }
                    }

                    if (!authErrorMessage.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.small,
                            color = cs.errorContainer,
                        ) {
                            Text(
                                text = authErrorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onErrorContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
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
                            text = if (state.securitySettings.hasAdminPin) "Local Admin PIN: Set" else "Local Admin PIN: Not Set",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface,
                        )
                        Text(
                            text = "Offline backup unlock for this phone",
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
                        text = "Note: After setting Device Owner, add ${CloudRoles.MANAGED_DEVICE_EMAIL} and sign in above to connect it to your Owner Console.",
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
                    text = "USB Debugging: Unlocked • No camera, mic, or background location.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}
