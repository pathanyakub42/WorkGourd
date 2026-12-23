package com.example.policy

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.UserManager

data class DeviceOwnerStatus(
    val isDeviceOwner: Boolean,
    val isAdminActive: Boolean,
    val provisioningCommand: String,
    val componentShortName: String,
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

data class PolicyConfig(
    val blockFactoryReset: Boolean = true,
    val lockWifi: Boolean = true,
    val blockChromeIncognito: Boolean = true,
    val blockUninstall: Boolean = true,
)

/**
 * Wraps official Android Enterprise DevicePolicyManager APIs.
 * All built-in company policies are applied together when provisioned as Device Owner,
 * and every single restriction is cleanly reversed when the admin releases Device Owner mode.
 * NOTE: USB Debugging (DISALLOW_DEBUGGING_FEATURES) is intentionally NOT locked per user request.
 */
class DeviceOwnerManager(private val context: Context) {

    private val dpm: DevicePolicyManager =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager

    val adminComponent: ComponentName =
        ComponentName(context, BusinessDeviceAdminReceiver::class.java)

    companion object {
        private const val CHROME_PACKAGE = "com.android.chrome"

        const val FOCUS_MESSAGE_SHORT =
            "Please focus on work • कृपया काम पर ध्यान दें • કૃપા કરીને કામ પર ધ્યાન આપો"

        const val FOCUS_MESSAGE_LONG =
            "Please focus on work. This app or option is locked by company policy.\n" +
                "कृपया काम पर ध्यान दें। यह ऐप या ऑप्शन कंपनी नीति से लॉक है।\n" +
                "કૃપા કરીને કામ પર ધ્યાન આપો. આ એપ અથવા ઓપ્શન કંપની નીતિથી લૉક છે."
    }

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

    fun lockScreenNow(): Result<Unit> {
        return try {
            if (!dpm.isAdminActive(adminComponent) && !dpm.isDeviceOwnerApp(context.packageName)) {
                return Result.failure(IllegalStateException("Device Admin is not active."))
            }
            dpm.lockNow()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun applyBuiltInPolicy(
        lockedPackages: List<String>,
        allowedPackages: List<String>,
        config: PolicyConfig = PolicyConfig(),
    ): PolicyApplyResult {
        if (!dpm.isDeviceOwnerApp(context.packageName)) {
            return PolicyApplyResult.NotDeviceOwner
        }
        return try {
            val failed = mutableListOf<String>()
            val safeLocked = lockedPackages.filter { it != context.packageName }.distinct().toTypedArray()
            val safeAllowed = allowedPackages.filter { it != context.packageName && it !in safeLocked }.distinct().toTypedArray()

            if (safeLocked.isNotEmpty()) {
                failed.addAll(dpm.setPackagesSuspended(adminComponent, safeLocked, true))
            }
            if (safeAllowed.isNotEmpty()) {
                failed.addAll(dpm.setPackagesSuspended(adminComponent, safeAllowed, false))
            }

            val lockTaskAllow = (safeAllowed.toList() + context.packageName).distinct().toTypedArray()
            dpm.setLockTaskPackages(adminComponent, lockTaskAllow)

            var enabled = 0
            var skipped = 0

            // Wi-Fi config edits & ON/OFF toggle (Android 13 / API 33+)
            if (config.lockWifi) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_WIFI)
                enabled++
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_CHANGE_WIFI_STATE)
                    enabled++
                } else {
                    skipped++
                }
            } else {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_WIFI)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CHANGE_WIFI_STATE)
                }
            }

            // Always block mobile network changes in company policy
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS)
            enabled++

            // Block or allow "Erase all data" (Factory Reset) in Settings
            if (config.blockFactoryReset) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_FACTORY_RESET)
                enabled++
            } else {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_FACTORY_RESET)
            }

            // Block installing APKs from Chrome / Files / unknown sources
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
            enabled++
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
                enabled++
            }

            // Block Airplane Mode & Location changes (API 28+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_AIRPLANE_MODE)
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_LOCATION)
                enabled += 2
            } else {
                skipped += 2
            }

            // Chrome Incognito + SafeSearch + adult site filter
            if (config.blockChromeIncognito) {
                val chromeBundle = Bundle().apply {
                    putInt("IncognitoModeAvailability", 1)
                    putBoolean("ForceGoogleSafeSearch", true)
                    putInt("SafeSitesFilterBehavior", 1)
                }
                dpm.setApplicationRestrictions(adminComponent, CHROME_PACKAGE, chromeBundle)
                enabled++
            } else {
                dpm.setApplicationRestrictions(adminComponent, CHROME_PACKAGE, Bundle())
            }

            // Prevent or allow uninstalling WorkGuard
            dpm.setUninstallBlocked(adminComponent, context.packageName, config.blockUninstall)

            // Trilingual IT admin message for restricted settings/options
            dpm.setShortSupportMessage(adminComponent, FOCUS_MESSAGE_SHORT)
            dpm.setLongSupportMessage(adminComponent, FOCUS_MESSAGE_LONG)

            PolicyApplyResult.Applied(
                suspendedCount = (safeLocked.size - failed.count { it in safeLocked }).coerceAtLeast(0),
                unsuspendedCount = (safeAllowed.size - failed.count { it in safeAllowed }).coerceAtLeast(0),
                restrictionsEnabled = enabled,
                skippedApiRestrictions = skipped,
                failedPackages = failed.distinct(),
            )
        } catch (e: SecurityException) {
            PolicyApplyResult.Error(e.message ?: "Device Owner permission denied.")
        } catch (e: Exception) {
            PolicyApplyResult.Error(e.message ?: "Unable to apply policy.")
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CHANGE_WIFI_STATE)
            }
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_FACTORY_RESET)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_AIRPLANE_MODE)
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_LOCATION)
            }
            dpm.setApplicationRestrictions(adminComponent, CHROME_PACKAGE, Bundle())
            dpm.setUninstallBlocked(adminComponent, context.packageName, false)
            dpm.setLockTaskPackages(adminComponent, emptyArray())
            dpm.setShortSupportMessage(adminComponent, null)
            dpm.setLongSupportMessage(adminComponent, null)
            @Suppress("DEPRECATION")
            dpm.clearDeviceOwnerApp(context.packageName)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun removeActiveAdmin(): Result<Unit> {
        return try {
            if (dpm.isAdminActive(adminComponent)) {
                dpm.removeActiveAdmin(adminComponent)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
