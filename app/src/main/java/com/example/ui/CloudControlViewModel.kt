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
import com.example.data.WorkGuardDatabase
import com.example.policy.DeviceOwnerManager
import com.example.policy.PolicyApplyResult
import com.example.policy.PolicyConfig
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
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

    private var activeDeviceId: String? = null
    private var inFlightCommandNonce: Long = -1L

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
                    emit(CloudUiState.Error(rootError.message ?: "Unable to load devices."))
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

    private fun startManagedDeviceSync() {
        viewModelScope.launch {
            _localDeviceStatus.value = CloudSyncStatus.Connecting
            try {
                val deviceId = identityStore.getOrCreateDeviceId()
                activeDeviceId = deviceId
                val osStatus = deviceOwnerManager.getStatus()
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
                    summary = initialSummary,
                )
                if (enrollRes.isFailure) {
                    _localDeviceStatus.value = CloudSyncStatus.Error(
                        enrollRes.exceptionOrNull()?.message ?: "Cloud enrollment failed.",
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
                            rootError.message ?: "Cloud sync interrupted.",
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
                _localDeviceStatus.value = CloudSyncStatus.Error(e.message ?: "Sync failed.")
            }
        }
    }

    private suspend fun handleRemoteDocument(deviceId: String, doc: ManagedDeviceDoc) {
        val cmd = doc.parsedCommand
        if (cmd == RemoteCommand.NONE) return
        if (doc.commandNonce > 0L && doc.commandNonce == inFlightCommandNonce) return
        inFlightCommandNonce = doc.commandNonce

        val summary = when (cmd) {
            RemoteCommand.APPLY -> {
                val locked = doc.lockedPackages.distinct()
                val allowed = allCatalogPackages.filter { it !in locked }
                val config = PolicyConfig(
                    blockFactoryReset = doc.blockFactoryReset,
                    lockWifi = doc.lockWifi,
                    blockChromeIncognito = doc.blockChromeIncognito,
                    blockUninstall = doc.blockUninstall,
                )
                when (val res = deviceOwnerManager.applyBuiltInPolicy(locked, allowed, config)) {
                    is PolicyApplyResult.Applied ->
                        "${res.suspendedCount} apps locked • ${res.restrictionsEnabled} rules active"
                    PolicyApplyResult.NotDeviceOwner ->
                        "Standard Mode — Device Owner not set on this phone"
                    is PolicyApplyResult.Error ->
                        "Apply error: ${res.message}"
                }
            }
            RemoteCommand.LOCK_SCREEN -> {
                val lockRes = deviceOwnerManager.lockScreenNow()
                if (lockRes.isSuccess) "Screen locked by admin"
                else "Lock failed: ${lockRes.exceptionOrNull()?.message ?: "Admin inactive"}"
            }
            RemoteCommand.RELEASE_OWNER -> {
                val status = deviceOwnerManager.getStatus()
                val releaseRes = if (status.isDeviceOwner) {
                    deviceOwnerManager.releaseAllAndClearDeviceOwner(allCatalogPackages)
                } else {
                    deviceOwnerManager.removeActiveAdmin()
                }
                if (releaseRes.isSuccess) "Released — all locks removed by admin"
                else "Release failed: ${releaseRes.exceptionOrNull()?.message ?: "Error"}"
            }
            RemoteCommand.NONE -> ""
        }

        val updatedStatus = deviceOwnerManager.getStatus()
        repository.acknowledgeCommand(
            deviceId = deviceId,
            ownerActive = updatedStatus.isDeviceOwner,
            adminActive = updatedStatus.isAdminActive,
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
        lockedPackages: List<String> = device.lockedPackages,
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
                lockedPackages = lockedPackages,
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

    fun sendCommand(device: ManagedDeviceDoc, command: RemoteCommand) {
        if (role != AccountRole.ADMIN) return
        viewModelScope.launch {
            markBusy(device.id, true)
            val res = repository.dispatchCommand(device, command)
            markBusy(device.id, false)
            if (res.isSuccess) {
                val label = when (command) {
                    RemoteCommand.APPLY -> "Apply policy command sent"
                    RemoteCommand.LOCK_SCREEN -> "Screen lock command sent"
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
