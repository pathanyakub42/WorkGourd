package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.PinModalMode
import com.example.ui.WorkGuardViewModel
import com.example.ui.components.PinDialog
import com.example.ui.components.SetupBottomSheet
import com.example.ui.components.StatusPill
import com.example.ui.theme.WorkGuardTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WorkGuardTheme {
                WorkGuardMinimalApp()
            }
        }
    }
}

@Composable
fun WorkGuardMinimalApp(
    viewModel: WorkGuardViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val isOwner = state.deviceOwnerStatus.isDeviceOwner

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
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
                .padding(innerPadding)
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            // Single subtle PIN-protected Admin icon button (top right)
            IconButton(
                onClick = viewModel::requestAdminAccess,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .testTag("admin_menu_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AdminPanelSettings,
                    contentDescription = "Admin controls",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }

            // Ultra-minimal centered status card (zero switches, zero lock/unlock toggles)
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .widthIn(max = 420.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = cs.surface,
                border = BorderStroke(1.dp, cs.outlineVariant),
                tonalElevation = 1.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(if (isOwner) cs.secondaryContainer else cs.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isOwner) Icons.Outlined.Shield else Icons.Outlined.Lock,
                            contentDescription = "WorkGuard",
                            tint = if (isOwner) cs.onSecondaryContainer else cs.onPrimaryContainer,
                            modifier = Modifier.size(32.dp),
                        )
                    }

                    Text(
                        text = "WorkGuard",
                        style = MaterialTheme.typography.headlineMedium,
                        color = cs.onSurface,
                    )

                    StatusPill(
                        text = if (isOwner) "Policy Active" else "Setup Pending",
                        containerColor = if (isOwner) cs.secondaryContainer else cs.tertiaryContainer,
                        contentColor = if (isOwner) cs.onSecondaryContainer else cs.onTertiaryContainer,
                        icon = if (isOwner) Icons.Outlined.CheckCircle else Icons.Outlined.Lock,
                    )

                    Spacer(modifier = Modifier.height(2.dp))

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Please focus on work",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "कृपया काम पर ध्यान दें",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "કૃપા કરીને કામ પર ધ્યાન આપો",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = cs.outlineVariant,
                    )

                    // Transparent built-in policy notice
                    Text(
                        text = if (isOwner) {
                            state.lastSyncSummary
                                ?: "${state.lockedAppsCount} apps locked • Built-in protection enabled"
                        } else {
                            "Built-in policy activates automatically after Device Owner setup."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "Allowed: WhatsApp, Calls & Work Apps\nBlocked: YouTube, Instagram, Flipkart, Files, Incognito & APK installs",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    if (state.showSetupSheet) {
        SetupBottomSheet(
            state = state,
            onDismiss = viewModel::closeSetupSheet,
            onOpenPinModal = viewModel::openPinModal,
            onRefreshAndApply = viewModel::refreshAndApply,
            onReleaseClick = viewModel::requestReleaseOwner,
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
