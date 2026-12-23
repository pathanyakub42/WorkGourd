package com.example.cloud

import android.content.Context
import android.os.BatteryManager
import com.example.data.WorkGuardDatabase
import com.example.policy.DeviceOwnerManager
import com.example.policy.InstalledAppsScanner
import com.example.policy.PolicyApplyResult
import com.example.policy.PolicyConfig

/**
 * Shared command execution and battery telemetry helper used by both
 * CloudControlViewModel (when UI is open) and CloudSyncService (when app runs in background).
 */
object RemoteCommandExecutor {

    private val allCatalogPackages: List<String> by lazy {
        WorkGuardDatabase.DEFAULT_APP_CATALOG.map { it.packageName }
    }

    private val nonceLock = Any()
    @Volatile
    private var lastClaimedNonce: Long = -1L

    /**
     * Atomically claims a command nonce so CloudControlViewModel and CloudSyncService
     * never execute the same remote command twice at the same time.
     */
    fun tryClaimCommandNonce(nonce: Long): Boolean {
        if (nonce <= 0L) return true
        return synchronized(nonceLock) {
            if (nonce == lastClaimedNonce) {
                false
            } else {
                lastClaimedNonce = nonce
                true
            }
        }
    }

    fun readBatteryPercent(context: Context): Int {
        return try {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.coerceIn(0, 100) ?: -1
        } catch (_: Exception) {
            -1
        }
    }

    fun executeCommand(
        deviceOwnerManager: DeviceOwnerManager,
        doc: ManagedDeviceDoc,
        refreshedInstalled: List<String>,
    ): String {
        val cmd = doc.parsedCommand
        val installedPkgs = refreshedInstalled.map { it.substringBefore('|') }.filter { it.isNotBlank() }

        return when (cmd) {
            RemoteCommand.APPLY -> {
                val locked = doc.lockedPackages
                    .filter { it != InstalledAppsScanner.PLAY_STORE_PACKAGE }
                    .distinct()
                val allKnown = (allCatalogPackages + installedPkgs).distinct()
                val allowed = allKnown.filter { it !in locked }
                val config = PolicyConfig(
                    blockFactoryReset = doc.blockFactoryReset,
                    lockWifi = doc.lockWifi,
                    blockChromeIncognito = doc.blockChromeIncognito,
                    blockUninstall = doc.blockUninstall,
                    blockAirplaneMode = doc.blockAirplaneMode,
                    lockLocation = doc.lockLocation,
                    blockUnknownInstalls = doc.blockUnknownInstalls,
                    lockUsbDebugging = doc.lockUsbDebugging,
                    lockAppControls = doc.lockAppControls,
                    blockSafeBoot = doc.blockSafeBoot,
                    blockAddAccounts = doc.blockAddAccounts,
                    blockHotspot = doc.blockHotspot,
                    blockUsbTransfer = doc.blockUsbTransfer,
                    blockDateTimeChange = doc.blockDateTimeChange,
                    blockScreenCapture = doc.blockScreenCapture,
                    blockBluetooth = doc.blockBluetooth,
                    blockExternalStorage = doc.blockExternalStorage,
                    lockLocationPermission = doc.shareLiveLocation || doc.lockLocation,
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
            RemoteCommand.REFRESH_APPS -> {
                "Installed apps refreshed (${refreshedInstalled.size} apps)"
            }
            RemoteCommand.REFRESH_LOCATION -> {
                "Live location refresh requested"
            }
            RemoteCommand.LOCK_SCREEN -> {
                val lockRes = deviceOwnerManager.lockScreenNow()
                if (lockRes.isSuccess) "Screen locked by admin"
                else "Lock failed: ${lockRes.exceptionOrNull()?.message ?: "Admin inactive"}"
            }
            RemoteCommand.REBOOT -> {
                val rebootRes = deviceOwnerManager.rebootDevice()
                if (rebootRes.isSuccess) "Rebooting device by admin command"
                else "Reboot failed: ${rebootRes.exceptionOrNull()?.message ?: "Device Owner inactive"}"
            }
            RemoteCommand.RELEASE_OWNER -> {
                val status = deviceOwnerManager.getStatus()
                val allKnown = (allCatalogPackages + installedPkgs + doc.lockedPackages)
                    .filter { it.isNotBlank() }
                    .distinct()
                val releaseRes = if (status.isDeviceOwner) {
                    deviceOwnerManager.releaseAllAndClearDeviceOwner(allKnown)
                } else {
                    deviceOwnerManager.removeActiveAdmin()
                }
                if (releaseRes.isSuccess) "Released — all locks removed by admin"
                else "Release failed: ${releaseRes.exceptionOrNull()?.message ?: "Error"}"
            }
            RemoteCommand.NONE -> ""
        }
    }

    /**
     * Compares previously reported apps with the latest scan and merges any newly installed apps
     * into the admin alert queue (capped at 40 entries). Returns null if no baseline exists yet.
     */
    fun detectNewInstalledApps(
        previousInstalled: List<String>,
        currentInstalled: List<String>,
        existingAlerts: List<String>,
        selfPackageName: String,
    ): List<String>? {
        if (previousInstalled.isEmpty()) return null
        val previousPkgs = previousInstalled.map { it.substringBefore('|') }.toSet()
        val protectedPkgs = setOf(selfPackageName, InstalledAppsScanner.PLAY_STORE_PACKAGE)
        val newlyAdded = currentInstalled.filter { entry ->
            val pkg = entry.substringBefore('|')
            pkg.isNotBlank() && pkg !in previousPkgs && pkg !in protectedPkgs
        }
        if (newlyAdded.isEmpty()) return existingAlerts
        val mergedByPkg = LinkedHashMap<String, String>()
        (newlyAdded + existingAlerts).forEach { entry ->
            val pkg = entry.substringBefore('|')
            if (pkg.isNotBlank() && pkg !in protectedPkgs) {
                mergedByPkg.putIfAbsent(pkg, entry)
            }
        }
        return mergedByPkg.values.take(40)
    }
}
