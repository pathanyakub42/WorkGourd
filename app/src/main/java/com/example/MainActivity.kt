package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.cloud.AccountRole
import com.example.cloud.CloudControlRepository
import com.example.cloud.CloudRoles
import com.example.cloud.CloudSyncService
import com.example.cloud.DeviceIdentityStore
import com.example.cloud.LiveLocationHelper
import com.example.cloud.RemoteCommandExecutor
import com.example.cloud.attemptAutoSignIn
import com.example.cloud.onGoogleSignInClicked
import com.example.cloud.signOutFromCloud
import com.example.policy.DeviceOwnerManager
import com.example.policy.InstalledAppsScanner
import com.example.security.PinSecurityManager
import com.example.security.SecuritySettings
import com.example.ui.CloudControlViewModel
import com.example.ui.CloudSyncStatus
import com.example.ui.PinModalMode
import com.example.ui.WorkGuardUiState
import com.example.ui.WorkGuardViewModel
import com.example.ui.components.AppOpenPinGateScreen
import com.example.ui.components.OwnerConsoleScreen
import com.example.ui.components.PinDialog
import com.example.ui.components.SetupBottomSheet
import com.example.ui.components.StatusPill
import com.example.ui.theme.WorkGuardTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WorkGuardTheme {
                WorkGuardAppRoot()
            }
        }
    }
}

@Composable
fun WorkGuardAppRoot(
    localViewModel: WorkGuardViewModel = viewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }
    val state by localViewModel.uiState.collectAsStateWithLifecycle()

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var isAuthLoading by remember { mutableStateOf(false) }
    var authErrorMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            scope = scope,
            onAuthSuccess = { currentUser = Firebase.auth.currentUser },
            onUnauthenticated = {},
        )
    }

    LaunchedEffect(localViewModel) {
        localViewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val user = currentUser
    val role = if (user != null) {
        CloudRoles.resolveRole(user.email, user.isEmailVerified)
    } else {
        null
    }

    val handleSignIn: () -> Unit = {
        isAuthLoading = true
        authErrorMessage = null
        onGoogleSignInClicked(
            context = context,
            credentialManager = credentialManager,
            scope = scope,
            onAuthSuccess = {
                isAuthLoading = false
                authErrorMessage = null
                val signedIn = Firebase.auth.currentUser
                currentUser = signedIn
                if (signedIn != null) {
                    val r = CloudRoles.resolveRole(signedIn.email, signedIn.isEmailVerified)
                    if (r == AccountRole.UNAUTHORIZED) {
                        val msg = "Account ${signedIn.email ?: ""} is not authorized (use yakubpathanf@gmail.com or unknown258056@gmail.com)."
                        authErrorMessage = msg
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    } else {
                        localViewModel.closeSetupSheet()
                    }
                }
            },
            onAuthError = { msg ->
                isAuthLoading = false
                authErrorMessage = msg
                scope.launch { snackbarHostState.showSnackbar(msg) }
            },
            onAuthCancelled = { detail ->
                isAuthLoading = false
                authErrorMessage = buildString {
                    append("Sign-in cancelled")
                    if (!detail.isNullOrBlank()) {
                        append(": ")
                        append(detail)
                    }
                    append(" — If you didn't cancel, the APK signing key (SHA-1) may not match Firebase.")
                }
            },
        )
    }

    var hasLocationPermission by remember {
        mutableStateOf(LiveLocationHelper.hasLocationPermission(context))
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        hasLocationPermission = LiveLocationHelper.hasLocationPermission(context)
        CloudSyncService.start(context)
    }

    val handleSignOut: () -> Unit = {
        authErrorMessage = null
        CloudSyncService.stop(context)
        signOutFromCloud(credentialManager, scope) {
            currentUser = null
            scope.launch { snackbarHostState.showSnackbar("Signed out from Cloud") }
        }
    }

    if (user != null && role != null && role != AccountRole.UNAUTHORIZED) {
        key(user.uid) {
            val cloudViewModel: CloudControlViewModel = viewModel(
                key = user.uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        CloudControlViewModel(
                            repository = CloudControlRepository(db),
                            deviceOwnerManager = DeviceOwnerManager(app),
                            identityStore = DeviceIdentityStore(app),
                            scanInstalledApps = {
                                InstalledAppsScanner.encodeForCloud(
                                    InstalledAppsScanner.scanInstalledApps(app),
                                )
                            },
                            readBatteryPercent = { RemoteCommandExecutor.readBatteryPercent(app) },
                            currentUserId = user.uid,
                            currentUserEmail = user.email.orEmpty(),
                            role = role,
                        )
                    }
                },
            )

            val refreshSignal by cloudViewModel.policyRefreshSignal.collectAsStateWithLifecycle()
            LaunchedEffect(refreshSignal) {
                if (refreshSignal > 0L) {
                    localViewModel.refreshStatusOnly()
                }
            }

            if (role == AccountRole.ADMIN) {
                OwnerConsoleScreen(
                    cloudViewModel = cloudViewModel,
                    onSignOut = handleSignOut,
                    onOpenLocalAdminSheet = localViewModel::requestAdminAccess,
                )
            } else {
                LaunchedEffect(user.uid) {
                    val missing = buildList {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val notifOk = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!notifOk) add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        if (!LiveLocationHelper.hasLocationPermission(context)) {
                            add(Manifest.permission.ACCESS_FINE_LOCATION)
                            add(Manifest.permission.ACCESS_COARSE_LOCATION)
                        }
                    }
                    hasLocationPermission = LiveLocationHelper.hasLocationPermission(context)
                    if (missing.isEmpty()) {
                        CloudSyncService.start(context)
                    } else {
                        permissionsLauncher.launch(missing.toTypedArray())
                    }
                }
                val syncStatus by cloudViewModel.localDeviceStatus.collectAsStateWithLifecycle()
                val usbDebuggingLocked by cloudViewModel.usbDebuggingLocked.collectAsStateWithLifecycle()
                val locationSharingEnabled by cloudViewModel.locationSharingEnabled.collectAsStateWithLifecycle()
                val remotePinLock by cloudViewModel.lockAppOpenWithPin.collectAsStateWithLifecycle()
                val pinSecurityManager = remember(context) {
                    PinSecurityManager(context.applicationContext)
                }
                val localSecuritySettings by pinSecurityManager.settingsFlow
                    .collectAsStateWithLifecycle(initialValue = SecuritySettings())
                var isAppUnlocked by remember(user.uid) { mutableStateOf(false) }

                LaunchedEffect(syncStatus is CloudSyncStatus.Connected, remotePinLock) {
                    if (syncStatus is CloudSyncStatus.Connected &&
                        localSecuritySettings.lockAppOpenWithPin != remotePinLock
                    ) {
                        pinSecurityManager.setLockAppOpenWithPin(remotePinLock)
                    }
                }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner, cloudViewModel) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_RESUME -> {
                                hasLocationPermission = LiveLocationHelper.hasLocationPermission(context)
                                cloudViewModel.retrySyncIfError()
                            }
                            Lifecycle.Event.ON_STOP -> {
                                isAppUnlocked = false
                            }
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }
                LaunchedEffect(cloudViewModel) {
                    cloudViewModel.events.collect { msg ->
                        snackbarHostState.showSnackbar(msg)
                    }
                }

                val shouldRequirePin =
                    if (syncStatus is CloudSyncStatus.Connected) {
                        remotePinLock
                    } else {
                        remotePinLock || localSecuritySettings.lockAppOpenWithPin
                    }

                if (shouldRequirePin && !isAppUnlocked) {
                    AppOpenPinGateScreen(
                        hasAdminPin = localSecuritySettings.hasAdminPin,
                        pinSecurityManager = pinSecurityManager,
                        onUnlocked = { isAppUnlocked = true },
                    )
                } else {
                    WorkGuardMinimalScreen(
                        state = state,
                        syncStatus = syncStatus,
                        usbDebuggingLocked = usbDebuggingLocked,
                        locationSharingOn = locationSharingEnabled && hasLocationPermission,
                        locationPermissionMissing = locationSharingEnabled && !hasLocationPermission,
                        snackbarHostState = snackbarHostState,
                        onAdminClick = localViewModel::requestAdminAccess,
                        onRetryCloudSync = cloudViewModel::retrySync,
                        onGrantLocationClick = {
                            permissionsLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ),
                            )
                        },
                    )
                }
            }
        }
    } else {
        WorkGuardMinimalScreen(
            state = state,
            syncStatus = null,
            snackbarHostState = snackbarHostState,
            onAdminClick = localViewModel::requestAdminAccess,
        )
    }

    if (state.showSetupSheet) {
        SetupBottomSheet(
            state = state,
            signedInEmail = user?.email,
            accountRole = role,
            isAuthLoading = isAuthLoading,
            authErrorMessage = authErrorMessage,
            onDismiss = localViewModel::closeSetupSheet,
            onGoogleSignIn = handleSignIn,
            onSignOut = handleSignOut,
            onOpenPinModal = localViewModel::openPinModal,
            onRefreshAndApply = localViewModel::refreshAndApply,
            onReleaseClick = localViewModel::requestReleaseOwner,
            onCommandCopied = {
                scope.launch { snackbarHostState.showSnackbar("Command copied") }
            },
        )
    }

    state.pinModalMode?.let { mode ->
        PinDialog(
            mode = mode,
            errorMessage = state.pinError,
            onDismiss = localViewModel::dismissPinModal,
            onCreatePin = localViewModel::submitNewPin,
            onVerifyPin = localViewModel::submitVerifyPin,
        )
    }
}

@Composable
private fun WorkGuardMinimalScreen(
    state: WorkGuardUiState,
    syncStatus: CloudSyncStatus?,
    usbDebuggingLocked: Boolean = false,
    locationSharingOn: Boolean = false,
    locationPermissionMissing: Boolean = false,
    snackbarHostState: SnackbarHostState,
    onAdminClick: () -> Unit,
    onRetryCloudSync: () -> Unit = {},
    onGrantLocationClick: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val isOwner = state.deviceOwnerStatus.isDeviceOwner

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
            IconButton(
                onClick = onAdminClick,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .testTag("admin_menu_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AdminPanelSettings,
                    contentDescription = "Admin and cloud controls",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }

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

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusPill(
                            text = if (isOwner) "Policy Active" else "Setup Pending",
                            containerColor = if (isOwner) cs.secondaryContainer else cs.tertiaryContainer,
                            contentColor = if (isOwner) cs.onSecondaryContainer else cs.onTertiaryContainer,
                            icon = if (isOwner) Icons.Outlined.CheckCircle else Icons.Outlined.Lock,
                        )
                        when (syncStatus) {
                            is CloudSyncStatus.Connected -> {
                                StatusPill(
                                    text = "Cloud Active",
                                    containerColor = cs.primaryContainer,
                                    contentColor = cs.onPrimaryContainer,
                                    icon = Icons.Outlined.CloudDone,
                                )
                            }
                            is CloudSyncStatus.Connecting -> {
                                StatusPill(
                                    text = "Syncing",
                                    containerColor = cs.surfaceVariant,
                                    contentColor = cs.onSurfaceVariant,
                                    icon = Icons.Outlined.Sync,
                                )
                            }
                            is CloudSyncStatus.Error -> {
                                StatusPill(
                                    text = "Cloud Error",
                                    containerColor = cs.errorContainer,
                                    contentColor = cs.onErrorContainer,
                                    icon = Icons.Outlined.CloudOff,
                                )
                            }
                            else -> Unit
                        }
                    }

                    if (locationSharingOn) {
                        StatusPill(
                            text = "Location Sharing ON",
                            containerColor = cs.secondaryContainer,
                            contentColor = cs.onSecondaryContainer,
                            icon = Icons.Outlined.LocationOn,
                        )
                    } else if (locationPermissionMissing) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = cs.tertiaryContainer.copy(alpha = 0.7f),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.LocationOff,
                                    contentDescription = null,
                                    tint = cs.onTertiaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Location permission needed to share live location.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onTertiaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = onGrantLocationClick,
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Text("Allow")
                                }
                            }
                        }
                    }

                    if (syncStatus is CloudSyncStatus.Error) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = cs.errorContainer.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, cs.error.copy(alpha = 0.3f)),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = syncStatus.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onErrorContainer,
                                    textAlign = TextAlign.Center,
                                )
                                TextButton(
                                    onClick = onRetryCloudSync,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("cloud_retry_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("Retry Cloud Sync")
                                }
                            }
                        }
                    }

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
                        text = buildString {
                            append("Allowed: Play Store, Calls & Work Apps\n")
                            append("Blocked apps & stores managed by Owner Console\n")
                            append("USB Debugging: ")
                            append(if (usbDebuggingLocked) "Locked" else "Unlocked")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
