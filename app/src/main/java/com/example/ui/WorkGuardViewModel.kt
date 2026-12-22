package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.FleetDevice
import com.example.data.ManagedAppRule
import com.example.data.WorkGuardDatabase
import com.example.data.WorkGuardRepository
import com.example.policy.DeviceOwnerManager
import com.example.policy.DeviceOwnerStatus
import com.example.policy.NetworkRestrictionsConfig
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

enum class AdminTab {
    CONTROLS,
    APPS,
}

sealed interface PinModalMode {
    data object SetupPin : PinModalMode
    data object ChangePin : PinModalMode
    data object UnlockWorkMode : PinModalMode
    data object ConfirmReleaseOwner : PinModalMode
    data object ConfirmRemovePin : PinModalMode
}

data class WorkGuardUiState(
    val selectedTab: AdminTab = AdminTab.CONTROLS,
    val appRules: List<ManagedAppRule> = emptyList(),
    val installedPackages: Set<String> = emptySet(),
    val fleetDevices: List<FleetDevice> = emptyList(),
    val securitySettings: SecuritySettings = SecuritySettings(),
    val deviceOwnerStatus: DeviceOwnerStatus = DeviceOwnerStatus(
        isDeviceOwner = false,
        isAdminActive = false,
        provisioningCommand = "",
        componentShortName = "",
    ),
    val pinModalMode: PinModalMode? = null,
    val pinError: String? = null,
    val appSearchQuery: String = "",
    val isApplyingPolicy: Boolean = false,
    val showSetupSheet: Boolean = false,
) {
    val lockedCount: Int get() = appRules.count { it.isLocked }
    val allowedCount: Int get() = appRules.count { !it.isLocked }
    val activeLocksCount: Int
        get() = listOf(
            securitySettings.blockAirplaneMode,
            securitySettings.blockLocationChanges,
            securitySettings.blockWifiChanges,
            securitySettings.blockMobileDataChanges,
            securitySettings.uninstallProtectionRequested,
        ).count { it }
}

private data class TransientUiState(
    val selectedTab: AdminTab = AdminTab.CONTROLS,
    val installedPackages: Set<String> = emptySet(),
    val deviceOwnerStatus: DeviceOwnerStatus,
    val pinModalMode: PinModalMode? = null,
    val pinError: String? = null,
    val appSearchQuery: String = "",
    val isApplyingPolicy: Boolean = false,
    val showSetupSheet: Boolean = false,
)

class WorkGuardViewModel(application: Application) : AndroidViewModel(application) {

    private val database = WorkGuardDatabase.getInstance(application)
    private val repository = WorkGuardRepository(application, database)
    private val pinManager = PinSecurityManager(application)
    private val deviceOwnerManager = DeviceOwnerManager(application)

    private val transientState = MutableStateFlow(
        TransientUiState(deviceOwnerStatus = deviceOwnerManager.getStatus()),
    )

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val uiState: StateFlow<WorkGuardUiState> = combine(
        repository.appRules,
        repository.fleetDevices,
        pinManager.settingsFlow,
        transientState,
    ) { rules, devices, security, transient ->
        WorkGuardUiState(
            selectedTab = transient.selectedTab,
            appRules = rules,
            installedPackages = transient.installedPackages,
            fleetDevices = devices,
            securitySettings = security,
            deviceOwnerStatus = transient.deviceOwnerStatus,
            pinModalMode = transient.pinModalMode,
            pinError = transient.pinError,
            appSearchQuery = transient.appSearchQuery,
            isApplyingPolicy = transient.isApplyingPolicy,
            showSetupSheet = transient.showSetupSheet,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = WorkGuardUiState(deviceOwnerStatus = deviceOwnerManager.getStatus()),
    )

    init {
        viewModelScope.launch {
            repository.ensureDefaultCatalogSeeded()
            repository.ensureTwoDevicesInitialized()
            refreshStatus()
        }
        viewModelScope.launch {
            repository.appRules.collect { rules ->
                val installed = repository.getInstalledPackageSet(rules)
                transientState.value = transientState.value.copy(installedPackages = installed)
            }
        }
    }

    fun selectTab(tab: AdminTab) {
        transientState.value = transientState.value.copy(selectedTab = tab)
    }

    fun updateAppSearch(query: String) {
        transientState.value = transientState.value.copy(appSearchQuery = query)
    }

    fun openSetupSheet() {
        refreshStatus()
        transientState.value = transientState.value.copy(showSetupSheet = true)
    }

    fun closeSetupSheet() {
        transientState.value = transientState.value.copy(showSetupSheet = false)
    }

    fun refreshStatus() {
        val status = deviceOwnerManager.getStatus()
        val installed = repository.getInstalledPackageSet(uiState.value.appRules)
        transientState.value = transientState.value.copy(
            deviceOwnerStatus = status,
            installedPackages = installed,
        )
    }

    fun toggleAppLock(rule: ManagedAppRule) {
        viewModelScope.launch {
            val newLocked = !rule.isLocked
            repository.setAppLocked(rule.packageName, rule.appName, newLocked)
            if (deviceOwnerManager.getStatus().isDeviceOwner) {
                applyOsPolicyInternal(silentIfNotOwner = true)
            }
        }
    }

    fun addCustomApp(appName: String, packageName: String, category: String, locked: Boolean, isWorkApp: Boolean) {
        val cleanName = appName.trim()
        val cleanPkg = packageName.trim()
        if (cleanName.isEmpty() || !cleanPkg.contains('.') || cleanPkg.contains(' ')) {
            _messages.tryEmit("Valid app name & package name enter karein.")
            return
        }
        viewModelScope.launch {
            repository.addCustomApp(cleanPkg, cleanName, category, locked, isWorkApp)
            refreshStatus()
            _messages.tryEmit("$cleanName added")
        }
    }

    fun deleteCustomApp(rule: ManagedAppRule) {
        viewModelScope.launch {
            repository.deleteCustomApp(rule)
            _messages.tryEmit("${rule.appName} removed")
        }
    }

    fun toggleAirplaneLock(enabled: Boolean) {
        viewModelScope.launch {
            pinManager.setBlockAirplaneMode(enabled)
            if (deviceOwnerManager.getStatus().isDeviceOwner) applyOsPolicyInternal(silentIfNotOwner = true)
        }
    }

    fun toggleLocationLock(enabled: Boolean) {
        viewModelScope.launch {
            pinManager.setBlockLocationChanges(enabled)
            if (deviceOwnerManager.getStatus().isDeviceOwner) applyOsPolicyInternal(silentIfNotOwner = true)
        }
    }

    fun toggleWifiLock(enabled: Boolean) {
        viewModelScope.launch {
            pinManager.setBlockWifiChanges(enabled)
            if (deviceOwnerManager.getStatus().isDeviceOwner) applyOsPolicyInternal(silentIfNotOwner = true)
        }
    }

    fun toggleMobileDataLock(enabled: Boolean) {
        viewModelScope.launch {
            pinManager.setBlockMobileDataChanges(enabled)
            if (deviceOwnerManager.getStatus().isDeviceOwner) applyOsPolicyInternal(silentIfNotOwner = true)
        }
    }

    fun toggleUninstallProtection(enabled: Boolean) {
        viewModelScope.launch {
            pinManager.setUninstallProtectionRequested(enabled)
            if (deviceOwnerManager.getStatus().isDeviceOwner) {
                deviceOwnerManager.setUninstallProtection(enabled)
            }
        }
    }

    fun applyOsPolicy() {
        viewModelScope.launch {
            applyOsPolicyInternal(silentIfNotOwner = false)
        }
    }

    private suspend fun applyOsPolicyInternal(silentIfNotOwner: Boolean) {
        transientState.value = transientState.value.copy(isApplyingPolicy = true)
        val current = uiState.value
        val locked = current.appRules.filter { it.isLocked }.map { it.packageName }
        val allowed = current.appRules.filter { !it.isLocked }.map { it.packageName }
        val restrictions = NetworkRestrictionsConfig(
            blockAirplaneMode = current.securitySettings.blockAirplaneMode,
            blockLocationChanges = current.securitySettings.blockLocationChanges,
            blockWifiChanges = current.securitySettings.blockWifiChanges,
            blockMobileDataChanges = current.securitySettings.blockMobileDataChanges,
            blockUninstall = current.securitySettings.uninstallProtectionRequested,
        )
        val result = deviceOwnerManager.applyFullPolicy(locked, allowed, restrictions)
        val status = deviceOwnerManager.getStatus()
        transientState.value = transientState.value.copy(
            deviceOwnerStatus = status,
            isApplyingPolicy = false,
        )
        when (result) {
            is PolicyApplyResult.Applied -> {
                val extra = if (result.skippedApiRestrictions > 0) " (${result.skippedApiRestrictions} need Android 9+)" else ""
                _messages.tryEmit("Applied: ${result.suspendedCount} apps locked, ${result.restrictionsEnabled} system locks$extra")
            }
            PolicyApplyResult.NotDeviceOwner -> {
                if (!silentIfNotOwner) {
                    _messages.tryEmit("Pehle Device Owner setup karein (Settings icon).")
                }
            }
            is PolicyApplyResult.Error -> _messages.tryEmit(result.message)
        }
    }

    fun saveDevice(device: FleetDevice) {
        viewModelScope.launch {
            repository.saveDevice(device)
            _messages.tryEmit("${device.deviceCode} saved")
        }
    }

    fun enterWorkMode() {
        viewModelScope.launch {
            if (!uiState.value.securitySettings.hasAdminPin) {
                _messages.tryEmit("Pehle Admin PIN set karein.")
                openPinModal(PinModalMode.SetupPin)
                return@launch
            }
            pinManager.setWorkModeActive(true)
        }
    }

    fun requestExitWorkMode() {
        if (!uiState.value.securitySettings.hasAdminPin) {
            viewModelScope.launch { pinManager.setWorkModeActive(false) }
            return
        }
        openPinModal(PinModalMode.UnlockWorkMode)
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
                        PinModalMode.UnlockWorkMode -> pinManager.setWorkModeActive(false)
                        PinModalMode.ConfirmRemovePin -> {
                            pinManager.removeAdminPin()
                            _messages.tryEmit("Admin PIN removed")
                        }
                        PinModalMode.ConfirmReleaseOwner -> {
                            val allPkgs = uiState.value.appRules.map { it.packageName }
                            val res = deviceOwnerManager.releaseAllAndClearDeviceOwner(allPkgs)
                            refreshStatus()
                            if (res.isSuccess) {
                                pinManager.setUninstallProtectionRequested(false)
                                _messages.tryEmit("Device Owner released & all settings restored")
                            } else {
                                _messages.tryEmit(res.exceptionOrNull()?.message ?: "Release failed")
                            }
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

    fun launchAllowedApp(rule: ManagedAppRule) {
        if (rule.isLocked) {
            _messages.tryEmit("${rule.appName} blocked hai.")
            return
        }
        if (!repository.launchApp(rule.packageName)) {
            _messages.tryEmit("${rule.appName} is phone me installed nahi hai.")
        }
    }
}
