package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cloud.AccountRole
import com.example.cloud.CloudControlRepository
import com.example.cloud.CloudUiState
import com.example.cloud.DeviceIdentityStore
import com.example.cloud.ManagedDeviceDoc
import com.example.cloud.RemoteCommand
import com.example.cloud.RemoteCommandExecutor
import com.example.data.WorkGuardDatabase
import com.example.policy.DeviceOwnerManager
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Plain ViewModel scoped per authenticated user UID via `viewModel(key = uid, factory = ...)`.
 * Handles both:
 *  - ADMIN (`yakubpathanf@gmail.com`): real-time fleet list & remote policy/command dispatch.
 *  - MANAGED_DEVICE (`unknown258056@gmail.com`): enrollment & real-time remote command execution.
 */
class CloudControlViewModel(
    private val repository: CloudControlRepository,
    private val deviceOwnerManager: DeviceOwnerManager,
    private val identityStore: DeviceIdentityStore,
    private val scanInstalledApps: () -> List<String> = { emptyList() },
    private val readBatteryPercent: () -> Int = { -1 },
    val currentUserId: String,
    val currentUserEmail: String,
    val role: AccountRole,
) : ViewModel() {

    private val catalog = WorkGuardDatabase.DEFAULT_APP_CATALOG
    private val allCatalogPackages = catalog.map { it.packageName }
    private val defaultLockedPackages = catalog.filter { it.isLocked }.map { it.packageName }

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _localDeviceStatus = MutableStateFlow<CloudSyncStatus>(CloudSyncStatus.Idle)
    val localDeviceStatus: StateFlow<CloudSyncStatus> = _localDeviceStatus.asStateFlow()

    private val _policyRefreshSignal = MutableStateFlow(0L)
    val policyRefreshSignal: StateFlow<Long> = _policyRefreshSignal.asStateFlow()

    private val _busyDeviceIds = MutableStateFlow<Set<String>>(emptySet())
    val busyDeviceIds: StateFlow<Set<String>> = _busyDeviceIds.asStateFlow()

    private val _usbDebuggingLocked = MutableStateFlow(false)
    val usbDebuggingLocked: StateFlow<Boolean> = _usbDebuggingLocked.asStateFlow()

    private val _locationSharingEnabled = MutableStateFlow(true)
    val locationSharingEnabled: StateFlow<Boolean> = _locationSharingEnabled.asStateFlow()

    private val _lockAppOpenWithPin = MutableStateFlow(false)
    val lockAppOpenWithPin: StateFlow<Boolean> = _lockAppOpenWithPin.asStateFlow()

    private var activeDeviceId: String? = null
    private var inFlightCommandNonce: Long = -1L
    private var syncJob: Job? = null

    val adminDevicesState: StateFlow<CloudUiState<List<ManagedDeviceDoc>>> =
        if (role == AccountRole.ADMIN) {
            repository.observeDevicesForAdmin()
                .map<List<ManagedDeviceDoc>, CloudUiState<List<ManagedDeviceDoc>>> {
                    CloudUiState.Success(it)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Error observing managed devices", rootError)
                    emit(CloudUiState.Error(formatCloudError(rootError, "Unable to load devices.")))
                }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                    initialValue = CloudUiState.Loading,
                )
        } else {
            MutableStateFlow<CloudUiState<List<ManagedDeviceDoc>>>(
                CloudUiState.Success(emptyList()),
            ).asStateFlow()
        }

    init {
        if (role == AccountRole.MANAGED_DEVICE) {
            startManagedDeviceSync()
        }
    }

    fun retrySync() {
        if (role != AccountRole.MANAGED_DEVICE) return
        startManagedDeviceSync()
    }

    fun retrySyncIfError() {
        if (role != AccountRole.MANAGED_DEVICE) return
        if (_localDeviceStatus.value is CloudSyncStatus.Error) {
            startManagedDeviceSync()
        }
    }

    private fun startManagedDeviceSync() {
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            _localDeviceStatus.value = CloudSyncStatus.Connecting
            try {
                val deviceId = identityStore.getOrCreateDeviceId()
                activeDeviceId = deviceId
                val osStatus = deviceOwnerManager.getStatus()
                val installed = scanInstalledApps()
                val battery = readBatteryPercent()
                val initialSummary = if (osStatus.isDeviceOwner) {
                    "Device Owner active — ready for cloud commands"
                } else {
                    "Standard Mode — awaiting Device Owner setup"
                }
                val enrollRes = repository.enrollOrCheckInDevice(
                    deviceId = deviceId,
                    ownerActive = osStatus.isDeviceOwner,
                    adminActive = osStatus.isAdminActive,
                    defaultLockedPackages = defaultLockedPackages,
                    installedApps = installed,
                    batteryPercent = battery,
                    summary = initialSummary,
                )
                if (enrollRes.isFailure) {
                    _localDeviceStatus.value = CloudSyncStatus.Error(
                        formatCloudError(enrollRes.exceptionOrNull(), "Cloud enrollment failed."),
                    )
                    return@launch
                }
                _localDeviceStatus.value = CloudSyncStatus.Connected(deviceId)

                repository.observeManagedDevice(deviceId)
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Managed device listener error", rootError)
                        _localDeviceStatus.value = CloudSyncStatus.Error(
                            formatCloudError(rootError, "Cloud sync interrupted."),
                        )
                    }
                    .collect { doc ->
                        if (doc != null) {
                            handleRemoteDocument(deviceId, doc)
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to initialize managed device sync", e)
                _localDeviceStatus.value = CloudSyncStatus.Error(
                    formatCloudError(e, "Sync failed."),
                )
            }
        }
    }

    private fun formatCloudError(error: Throwable?, fallback: String): String {
        if (error == null) return fallback
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        val msg = (firestoreError?.message ?: error.message)?.trim().orEmpty()
        return when {
            firestoreError != null && msg.isNotEmpty() -> "${firestoreError.code.name}: $msg"
            firestoreError != null -> firestoreError.code.name
            msg.isNotEmpty() -> msg
            else -> fallback
        }.take(240)
    }

    private suspend fun handleRemoteDocument(deviceId: String, doc: ManagedDeviceDoc) {
        _usbDebuggingLocked.value = doc.lockUsbDebugging
        _locationSharingEnabled.value = doc.shareLiveLocation
        _lockAppOpenWithPin.value = doc.lockAppOpenWithPin
        val cmd = doc.parsedCommand
        if (cmd == RemoteCommand.NONE) return
        if (doc.commandNonce > 0L && doc.commandNonce == inFlightCommandNonce) return
        if (!RemoteCommandExecutor.tryClaimCommandNonce(doc.commandNonce)) return
        inFlightCommandNonce = doc.commandNonce

        val needsFreshScan = cmd == RemoteCommand.REFRESH_APPS || cmd == RemoteCommand.RELEASE_OWNER
        val installedForCommand = if (needsFreshScan) scanInstalledApps() else doc.installedApps
        val summary = RemoteCommandExecutor.executeCommand(
            deviceOwnerManager = deviceOwnerManager,
            doc = doc,
            refreshedInstalled = installedForCommand,
        )
        val updatedNewApps = if (needsFreshScan) {
            RemoteCommandExecutor.detectNewInstalledApps(
                previousInstalled = doc.installedApps,
                currentInstalled = installedForCommand,
                existingAlerts = doc.newInstalledApps,
                selfPackageName = "com.aistudio.workguard.bqzmpk",
            )
        } else {
            null
        }
        val updatedStatus = deviceOwnerManager.getStatus()
        if (cmd == RemoteCommand.RELEASE_OWNER && !updatedStatus.isDeviceOwner) {
            _usbDebuggingLocked.value = false
        }
        val battery = readBatteryPercent()
        repository.acknowledgeCommand(
            deviceId = deviceId,
            ownerActive = updatedStatus.isDeviceOwner,
            adminActive = updatedStatus.isAdminActive,
            installedApps = installedForCommand,
            newInstalledApps = updatedNewApps,
            batteryPercent = battery,
            summary = summary,
        )
        _policyRefreshSignal.value = System.currentTimeMillis()
        _events.tryEmit(summary)
    }

    fun updatePolicy(
        device: ManagedDeviceDoc,
        blockFactoryReset: Boolean = device.blockFactoryReset,
        lockWifi: Boolean = device.lockWifi,
        blockChromeIncognito: Boolean = device.blockChromeIncognito,
        blockUninstall: Boolean = device.blockUninstall,
        blockAirplaneMode: Boolean = device.blockAirplaneMode,
        lockLocation: Boolean = device.lockLocation,
        blockUnknownInstalls: Boolean = device.blockUnknownInstalls,
        lockUsbDebugging: Boolean = device.lockUsbDebugging,
        lockAppControls: Boolean = device.lockAppControls,
        blockSafeBoot: Boolean = device.blockSafeBoot,
        blockAddAccounts: Boolean = device.blockAddAccounts,
        blockHotspot: Boolean = device.blockHotspot,
        blockUsbTransfer: Boolean = device.blockUsbTransfer,
        blockDateTimeChange: Boolean = device.blockDateTimeChange,
        blockScreenCapture: Boolean = device.blockScreenCapture,
        blockBluetooth: Boolean = device.blockBluetooth,
        blockExternalStorage: Boolean = device.blockExternalStorage,
        lockAppOpenWithPin: Boolean = device.lockAppOpenWithPin,
        shareLiveLocation: Boolean = device.shareLiveLocation,
        lockedPackages: List<String> = device.lockedPackages,
        newInstalledApps: List<String> = device.newInstalledApps,
        deviceLabel: String = device.deviceLabel,
    ) {
        if (role != AccountRole.ADMIN) return
        viewModelScope.launch {
            markBusy(device.id, true)
            val res = repository.updateDevicePolicy(
                device = device,
                blockFactoryReset = blockFactoryReset,
                lockWifi = lockWifi,
                blockChromeIncognito = blockChromeIncognito,
                blockUninstall = blockUninstall,
                blockAirplaneMode = blockAirplaneMode,
                lockLocation = lockLocation,
                blockUnknownInstalls = blockUnknownInstalls,
                lockUsbDebugging = lockUsbDebugging,
                lockAppControls = lockAppControls,
                blockSafeBoot = blockSafeBoot,
                blockAddAccounts = blockAddAccounts,
                blockHotspot = blockHotspot,
                blockUsbTransfer = blockUsbTransfer,
                blockDateTimeChange = blockDateTimeChange,
                blockScreenCapture = blockScreenCapture,
                blockBluetooth = blockBluetooth,
                blockExternalStorage = blockExternalStorage,
                lockAppOpenWithPin = lockAppOpenWithPin,
                shareLiveLocation = shareLiveLocation,
                lockedPackages = lockedPackages,
                newInstalledApps = newInstalledApps,
                deviceLabel = deviceLabel,
                command = RemoteCommand.APPLY,
            )
            markBusy(device.id, false)
            if (res.isSuccess) {
                _events.tryEmit("Policy sent to ${deviceLabel.ifBlank { "device" }}")
            } else {
                _events.tryEmit(res.exceptionOrNull()?.message ?: "Failed to update policy.")
            }
        }
    }

    fun clearLocationHistory(device: ManagedDeviceDoc) {
        if (role != AccountRole.ADMIN) return
        viewModelScope.launch {
            markBusy(device.id, true)
            val res = repository.clearLocationHistory(device.id)
            markBusy(device.id, false)
            if (res.isSuccess) {
                _events.tryEmit("Location route history cleared")
            } else {
                _events.tryEmit(res.exceptionOrNull()?.message ?: "Failed to clear history.")
            }
        }
    }

    fun dismissNewAppAlerts(device: ManagedDeviceDoc, remaining: List<String>) {
        if (role != AccountRole.ADMIN) return
        viewModelScope.launch {
            markBusy(device.id, true)
            val res = repository.updateNewAppAlerts(device.id, remaining)
            markBusy(device.id, false)
            if (res.isFailure) {
                _events.tryEmit(res.exceptionOrNull()?.message ?: "Failed to update alerts.")
            }
        }
    }

    fun sendCommand(device: ManagedDeviceDoc, command: RemoteCommand) {
        if (role != AccountRole.ADMIN) return
        viewModelScope.launch {
            markBusy(device.id, true)
            val res = repository.dispatchCommand(device, command)
            markBusy(device.id, false)
            if (res.isSuccess) {
                val label = when (command) {
                    RemoteCommand.APPLY -> "Apply policy command sent"
                    RemoteCommand.REFRESH_APPS -> "Refreshing installed apps from phone…"
                    RemoteCommand.REFRESH_LOCATION -> "Requesting live location update…"
                    RemoteCommand.LOCK_SCREEN -> "Screen lock command sent"
                    RemoteCommand.REBOOT -> "Reboot command sent"
                    RemoteCommand.RELEASE_OWNER -> "Release Device Owner command sent"
                    RemoteCommand.NONE -> "Updated"
                }
                _events.tryEmit(label)
            } else {
                _events.tryEmit(res.exceptionOrNull()?.message ?: "Failed to send command.")
            }
        }
    }

    fun deleteDevice(device: ManagedDeviceDoc) {
        if (role != AccountRole.ADMIN) return
        viewModelScope.launch {
            markBusy(device.id, true)
            val res = repository.deleteDevice(device.id)
            markBusy(device.id, false)
            if (res.isSuccess) {
                _events.tryEmit("${device.deviceLabel} removed from cloud list")
            } else {
                _events.tryEmit(res.exceptionOrNull()?.message ?: "Failed to remove device.")
            }
        }
    }

    private fun markBusy(deviceId: String, busy: Boolean) {
        _busyDeviceIds.value = if (busy) _busyDeviceIds.value + deviceId
        else _busyDeviceIds.value - deviceId
    }

    private companion object {
        const val TAG = "CloudControlVM"
        const val STOP_TIMEOUT_MS = 5000L
    }
}

sealed interface CloudSyncStatus {
    data object Idle : CloudSyncStatus
    data object Connecting : CloudSyncStatus
    data class Connected(val deviceId: String) : CloudSyncStatus
    data class Error(val message: String) : CloudSyncStatus
}
