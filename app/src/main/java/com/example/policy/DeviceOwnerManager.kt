package com.example.policy

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.UserManager

data class DeviceOwnerStatus(
    val isDeviceOwner: Boolean,
    val isAdminActive: Boolean,
    val provisioningCommand: String,
    val componentShortName: String,
)

data class NetworkRestrictionsConfig(
    val blockAirplaneMode: Boolean,
    val blockLocationChanges: Boolean,
    val blockWifiChanges: Boolean,
    val blockMobileDataChanges: Boolean,
    val blockUninstall: Boolean,
)

sealed interface PolicyApplyResult {
    data class Applied(
        val suspendedCount: Int,
        val unsuspendedCount: Int,
        val restrictionsEnabled: Int,
        val skippedApiRestrictions: Int,
        val failedPackages: List<String>,
    ) : PolicyApplyResult

    data object NotDeviceOwner : PolicyApplyResult
    data class Error(val message: String) : PolicyApplyResult
}

/**
 * Wraps official Android Enterprise DevicePolicyManager APIs.
 * Every privileged operation transparently checks isDeviceOwnerApp() first and clears
 * all restrictions when the admin releases Device Owner mode.
 */
class DeviceOwnerManager(private val context: Context) {

    private val dpm: DevicePolicyManager =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager

    val adminComponent: ComponentName =
        ComponentName(context, BusinessDeviceAdminReceiver::class.java)

    fun getStatus(): DeviceOwnerStatus {
        val pkg = context.packageName
        val cls = BusinessDeviceAdminReceiver::class.java.name
        val shortName = "$pkg/$cls"
        return DeviceOwnerStatus(
            isDeviceOwner = dpm.isDeviceOwnerApp(pkg),
            isAdminActive = dpm.isAdminActive(adminComponent),
            provisioningCommand = "adb shell dpm set-device-owner $shortName",
            componentShortName = shortName,
        )
    }

    fun applyFullPolicy(
        lockedPackages: List<String>,
        allowedPackages: List<String>,
        restrictions: NetworkRestrictionsConfig,
    ): PolicyApplyResult {
        if (!dpm.isDeviceOwnerApp(context.packageName)) {
            return PolicyApplyResult.NotDeviceOwner
        }
        return try {
            val failed = mutableListOf<String>()
            val safeLocked = lockedPackages.filter { it != context.packageName }.toTypedArray()
            val safeAllowed = allowedPackages.filter { it != context.packageName }.toTypedArray()

            if (safeLocked.isNotEmpty()) {
                failed.addAll(dpm.setPackagesSuspended(adminComponent, safeLocked, true))
            }
            if (safeAllowed.isNotEmpty()) {
                failed.addAll(dpm.setPackagesSuspended(adminComponent, safeAllowed, false))
            }

            val lockTaskAllow = (safeAllowed.toList() + context.packageName).distinct().toTypedArray()
            dpm.setLockTaskPackages(adminComponent, lockTaskAllow)

            val (enabledCount, skippedCount) = applyUserRestrictionsInternal(restrictions)
            dpm.setUninstallBlocked(adminComponent, context.packageName, restrictions.blockUninstall)

            PolicyApplyResult.Applied(
                suspendedCount = (safeLocked.size - failed.count { it in safeLocked }).coerceAtLeast(0),
                unsuspendedCount = (safeAllowed.size - failed.count { it in safeAllowed }).coerceAtLeast(0),
                restrictionsEnabled = enabledCount,
                skippedApiRestrictions = skippedCount,
                failedPackages = failed.distinct(),
            )
        } catch (e: SecurityException) {
            PolicyApplyResult.Error(e.message ?: "Device Owner permission denied.")
        } catch (e: Exception) {
            PolicyApplyResult.Error(e.message ?: "Unable to apply policy.")
        }
    }

    private fun applyUserRestrictionsInternal(config: NetworkRestrictionsConfig): Pair<Int, Int> {
        var enabled = 0
        var skipped = 0

        // Wi-Fi settings lock (API 21+)
        setRestriction(UserManager.DISALLOW_CONFIG_WIFI, config.blockWifiChanges)
        if (config.blockWifiChanges) enabled++

        // Mobile network settings lock (API 21+)
        setRestriction(UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS, config.blockMobileDataChanges)
        if (config.blockMobileDataChanges) enabled++

        // Airplane mode lock (API 28+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            setRestriction(UserManager.DISALLOW_AIRPLANE_MODE, config.blockAirplaneMode)
            if (config.blockAirplaneMode) enabled++
        } else if (config.blockAirplaneMode) {
            skipped++
        }

        // Location settings lock (API 28+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            setRestriction(UserManager.DISALLOW_CONFIG_LOCATION, config.blockLocationChanges)
            if (config.blockLocationChanges) enabled++
        } else if (config.blockLocationChanges) {
            skipped++
        }

        return enabled to skipped
    }

    private fun setRestriction(key: String, enable: Boolean) {
        if (enable) {
            dpm.addUserRestriction(adminComponent, key)
        } else {
            dpm.clearUserRestriction(adminComponent, key)
        }
    }

    fun setUninstallProtection(enabled: Boolean): Boolean {
        if (!dpm.isDeviceOwnerApp(context.packageName)) return false
        return try {
            dpm.setUninstallBlocked(adminComponent, context.packageName, enabled)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun releaseAllAndClearDeviceOwner(managedPackages: List<String>): Result<Unit> {
        if (!dpm.isDeviceOwnerApp(context.packageName)) {
            return Result.failure(IllegalStateException("App is not currently a Device Owner."))
        }
        return try {
            val allPkgs = managedPackages.filter { it != context.packageName }.toTypedArray()
            if (allPkgs.isNotEmpty()) {
                dpm.setPackagesSuspended(adminComponent, allPkgs, false)
            }
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_WIFI)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_AIRPLANE_MODE)
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_LOCATION)
            }
            dpm.setUninstallBlocked(adminComponent, context.packageName, false)
            dpm.setLockTaskPackages(adminComponent, emptyArray())
            @Suppress("DEPRECATION")
            dpm.clearDeviceOwnerApp(context.packageName)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
