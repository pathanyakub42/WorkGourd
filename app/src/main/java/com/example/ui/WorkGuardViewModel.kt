package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.WorkGuardDatabase
import com.example.policy.DeviceOwnerManager
import com.example.policy.DeviceOwnerStatus
import com.example.policy.PolicyApplyResult
import com.example.security.PinSecurityManager
import com.example.security.PinVerifyResult
import com.example.security.SecuritySettings
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface PinModalMode {
    data object SetupPin : PinModalMode
    data object ChangePin : PinModalMode
    data object OpenAdminSheet : PinModalMode
    data object ConfirmReleaseOwner : PinModalMode
    data object ConfirmRemovePin : PinModalMode
}

data class WorkGuardUiState(
    val securitySettings: SecuritySettings = SecuritySettings(),
    val deviceOwnerStatus: DeviceOwnerStatus = DeviceOwnerStatus(
        isDeviceOwner = false,
        isAdminActive = false,
        provisioningCommand = "",
        componentShortName = "",
    ),
    val lockedAppsCount: Int = 0,
    val lastSyncSummary: String? = null,
    val pinModalMode: PinModalMode? = null,
    val pinError: String? = null,
    val showSetupSheet: Boolean = false,
)

private data class TransientState(
    val deviceOwnerStatus: DeviceOwnerStatus,
    val lastSyncSummary: String? = null,
    val pinModalMode: PinModalMode? = null,
    val pinError: String? = null,
    val showSetupSheet: Boolean = false,
)

class WorkGuardViewModel(application: Application) : AndroidViewModel(application) {

    private val pinManager = PinSecurityManager(application)
    private val deviceOwnerManager = DeviceOwnerManager(application)

    private val builtInCatalog = WorkGuardDatabase.DEFAULT_APP_CATALOG
    private val lockedPackages = builtInCatalog.filter { it.isLocked }.map { it.packageName }
    private val allowedPackages = builtInCatalog.filter { !it.isLocked }.map { it.packageName }

    private val transientState = MutableStateFlow(
        TransientState(deviceOwnerStatus = deviceOwnerManager.getStatus()),
    )

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val uiState: StateFlow<WorkGuardUiState> = combine(
        pinManager.settingsFlow,
        transientState,
    ) { security, transient ->
        WorkGuardUiState(
            securitySettings = security,
            deviceOwnerStatus = transient.deviceOwnerStatus,
            lockedAppsCount = lockedPackages.size,
            lastSyncSummary = transient.lastSyncSummary,
            pinModalMode = transient.pinModalMode,
            pinError = transient.pinError,
            showSetupSheet = transient.showSetupSheet,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = WorkGuardUiState(
            deviceOwnerStatus = deviceOwnerManager.getStatus(),
            lockedAppsCount = lockedPackages.size,
        ),
    )

    init {
        autoApplyIfOwner()
    }

    fun refreshAndApply() {
        val status = deviceOwnerManager.getStatus()
        transientState.value = transientState.value.copy(deviceOwnerStatus = status)
        if (status.isDeviceOwner) {
            applyBuiltInPolicyInternal()
        } else {
            _messages.tryEmit("Standard Mode — run Device Owner command once.")
        }
    }

    fun refreshStatusOnly() {
        val status = deviceOwnerManager.getStatus()
        transientState.value = transientState.value.copy(
            deviceOwnerStatus = status,
            lastSyncSummary = if (!status.isDeviceOwner) null else transientState.value.lastSyncSummary,
        )
    }

    private fun autoApplyIfOwner() {
        val status = deviceOwnerManager.getStatus()
        transientState.value = transientState.value.copy(deviceOwnerStatus = status)
        if (status.isDeviceOwner) {
            applyBuiltInPolicyInternal()
        }
    }

    private fun applyBuiltInPolicyInternal() {
        val result = deviceOwnerManager.applyBuiltInPolicy(lockedPackages, allowedPackages)
        val status = deviceOwnerManager.getStatus()
        when (result) {
            is PolicyApplyResult.Applied -> {
                val msg = "${result.suspendedCount} apps locked • ${result.restrictionsEnabled} system rules active"
                transientState.value = transientState.value.copy(
                    deviceOwnerStatus = status,
                    lastSyncSummary = msg,
                )
            }
            PolicyApplyResult.NotDeviceOwner -> {
                transientState.value = transientState.value.copy(
                    deviceOwnerStatus = status,
                    lastSyncSummary = null,
                )
            }
            is PolicyApplyResult.Error -> {
                transientState.value = transientState.value.copy(deviceOwnerStatus = status)
                _messages.tryEmit(result.message)
            }
        }
    }

    fun requestAdminAccess() {
        if (uiState.value.securitySettings.hasAdminPin) {
            transientState.value = transientState.value.copy(
                pinModalMode = PinModalMode.OpenAdminSheet,
                pinError = null,
            )
        } else {
            refreshAndApply()
            transientState.value = transientState.value.copy(showSetupSheet = true)
        }
    }

    fun closeSetupSheet() {
        transientState.value = transientState.value.copy(showSetupSheet = false)
    }

    fun requestReleaseOwner() {
        if (uiState.value.securitySettings.hasAdminPin) {
            openPinModal(PinModalMode.ConfirmReleaseOwner)
        } else {
            executeReleaseOwnerOrAdmin()
        }
    }

    private fun executeReleaseOwnerOrAdmin() {
        val currentStatus = deviceOwnerManager.getStatus()
        val res = if (currentStatus.isDeviceOwner) {
            deviceOwnerManager.releaseAllAndClearDeviceOwner(builtInCatalog.map { it.packageName })
        } else {
            deviceOwnerManager.removeActiveAdmin()
        }
        val updated = deviceOwnerManager.getStatus()
        transientState.value = transientState.value.copy(
            deviceOwnerStatus = updated,
            lastSyncSummary = null,
            showSetupSheet = false,
        )
        if (res.isSuccess) {
            _messages.tryEmit("All locks removed — app is now normal")
        } else {
            _messages.tryEmit(res.exceptionOrNull()?.message ?: "Release failed")
        }
    }

    fun openPinModal(mode: PinModalMode) {
        transientState.value = transientState.value.copy(pinModalMode = mode, pinError = null)
    }

    fun dismissPinModal() {
        transientState.value = transientState.value.copy(pinModalMode = null, pinError = null)
    }

    fun submitNewPin(pin: String, confirmPin: String) {
        if (!pinManager.isValidPinFormat(pin)) {
            transientState.value = transientState.value.copy(pinError = "PIN must be 4 to 6 digits.")
            return
        }
        if (pin != confirmPin) {
            transientState.value = transientState.value.copy(pinError = "PINs do not match.")
            return
        }
        viewModelScope.launch {
            if (pinManager.setAdminPin(pin)) {
                transientState.value = transientState.value.copy(pinModalMode = null, pinError = null)
                _messages.tryEmit("Admin PIN saved")
            } else {
                transientState.value = transientState.value.copy(pinError = "Unable to save PIN.")
            }
        }
    }

    fun submitVerifyPin(pin: String) {
        val mode = transientState.value.pinModalMode ?: return
        viewModelScope.launch {
            when (val result = pinManager.verifyPin(pin)) {
                PinVerifyResult.Success -> {
                    transientState.value = transientState.value.copy(pinModalMode = null, pinError = null)
                    when (mode) {
                        PinModalMode.OpenAdminSheet -> {
                            refreshAndApply()
                            transientState.value = transientState.value.copy(showSetupSheet = true)
                        }
                        PinModalMode.ConfirmRemovePin -> {
                            pinManager.removeAdminPin()
                            _messages.tryEmit("Admin PIN removed")
                        }
                        PinModalMode.ConfirmReleaseOwner -> {
                            executeReleaseOwnerOrAdmin()
                        }
                        else -> Unit
                    }
                }
                is PinVerifyResult.WrongPin -> {
                    transientState.value = transientState.value.copy(
                        pinError = "Wrong PIN (${result.remainingAttempts} left).",
                    )
                }
                is PinVerifyResult.LockedOut -> {
                    transientState.value = transientState.value.copy(
                        pinError = "Locked. Try in ${result.remainingSeconds}s.",
                    )
                }
                PinVerifyResult.NotConfigured -> {
                    transientState.value = transientState.value.copy(pinModalMode = null, pinError = null)
                }
            }
        }
    }
}
