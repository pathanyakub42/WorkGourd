package com.example.policy

import android.Manifest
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
    val blockAirplaneMode: Boolean = true,
    val lockLocation: Boolean = true,
    val blockUnknownInstalls: Boolean = true,
    val lockUsbDebugging: Boolean = false,
    val lockAppControls: Boolean = false,
    val blockSafeBoot: Boolean = true,
    val blockAddAccounts: Boolean = false,
    val blockHotspot: Boolean = false,
    val blockUsbTransfer: Boolean = false,
    val blockDateTimeChange: Boolean = true,
    val blockScreenCapture: Boolean = false,
    val blockBluetooth: Boolean = false,
    val blockExternalStorage: Boolean = false,
    val lockLocationPermission: Boolean = true,
)

/**
 * Wraps official Android Enterprise DevicePolicyManager APIs.
 * All built-in company policies are applied together when provisioned as Device Owner,
 * and every single restriction is cleanly reversed when the admin releases Device Owner mode.
 * NOTE: USB Debugging (DISALLOW_DEBUGGING_FEATURES) defaults to OFF and is controlled via Owner Console toggle.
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

    fun rebootDevice(): Result<Unit> {
        return try {
            if (!dpm.isDeviceOwnerApp(context.packageName)) {
                return Result.failure(IllegalStateException("Device Owner is not active."))
            }
            dpm.reboot(adminComponent)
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
            val protectedPkgs = setOf(context.packageName, InstalledAppsScanner.PLAY_STORE_PACKAGE)
            val safeLocked = lockedPackages.filter { it !in protectedPkgs }.distinct().toTypedArray()
            val safeAllowed = (allowedPackages + InstalledAppsScanner.PLAY_STORE_PACKAGE)
                .filter { it != context.packageName && it !in safeLocked }
                .distinct()
                .toTypedArray()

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

            // Block or allow installing APKs from Chrome / Files / unknown sources (Play Store always works)
            if (config.blockUnknownInstalls) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
                enabled++
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
                    enabled++
                }
            } else {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
                }
            }

            // Block or allow Airplane Mode & Location changes (API 28+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                if (config.blockAirplaneMode) {
                    dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_AIRPLANE_MODE)
                    enabled++
                } else {
                    dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_AIRPLANE_MODE)
                }
                if (config.lockLocation) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        try {
                            dpm.setLocationEnabled(adminComponent, true)
                        } catch (_: Exception) {
                            // Some OEM builds may restrict programmatic location toggle
                        }
                    }
                    dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_LOCATION)
                    enabled++
                } else {
                    dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_LOCATION)
                }
            } else {
                skipped += 2
            }

            // Optional USB Debugging / Developer Options lock (default OFF)
            if (config.lockUsbDebugging) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_DEBUGGING_FEATURES)
                enabled++
            } else {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_DEBUGGING_FEATURES)
            }

            // Prevent Force Stop / Clear Data / App Control tampering in Settings (default OFF)
            if (config.lockAppControls) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_APPS_CONTROL)
                enabled++
            } else {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_APPS_CONTROL)
            }

            // Block Safe Boot bypass
            if (config.blockSafeBoot) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_SAFE_BOOT)
                enabled++
            } else {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_SAFE_BOOT)
            }

            // Block adding/removing accounts or creating guest/secondary users (default OFF)
            if (config.blockAddAccounts) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_MODIFY_ACCOUNTS)
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_ADD_USER)
                enabled += 2
            } else {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_MODIFY_ACCOUNTS)
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_ADD_USER)
            }

            // Block Wi-Fi Hotspot / Tethering (default OFF)
            if (config.blockHotspot) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_TETHERING)
                enabled++
            } else {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_TETHERING)
            }

            // Block USB file transfer (charging still works, default OFF)
            if (config.blockUsbTransfer) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_USB_FILE_TRANSFER)
                enabled++
            } else {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_USB_FILE_TRANSFER)
            }

            // Lock Date & Time settings (API 28+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                if (config.blockDateTimeChange) {
                    dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_DATE_TIME)
                    enabled++
                } else {
                    dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_DATE_TIME)
                }
            } else {
                skipped++
            }

            // Block screenshots & screen recording (default OFF)
            try {
                dpm.setScreenCaptureDisabled(adminComponent, config.blockScreenCapture)
                if (config.blockScreenCapture) enabled++
            } catch (_: Exception) {
                skipped++
            }

            // Block Bluetooth usage & configuration (default OFF)
            if (config.blockBluetooth) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_BLUETOOTH)
                enabled++
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_BLUETOOTH)
                    enabled++
                }
            } else {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_BLUETOOTH)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_BLUETOOTH)
                }
            }

            // Block SD card / USB OTG external storage mounting (default OFF)
            if (config.blockExternalStorage) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA)
                enabled++
            } else {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA)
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

            // Lock WorkGuard Location & Notification permissions ON so users cannot revoke them in Settings
            enabled += setManagedRuntimePermissionsLocked(config.lockLocationPermission)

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
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_DEBUGGING_FEATURES)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_APPS_CONTROL)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_SAFE_BOOT)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_MODIFY_ACCOUNTS)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_ADD_USER)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_TETHERING)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_USB_FILE_TRANSFER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_DATE_TIME)
            }
            try {
                dpm.setScreenCaptureDisabled(adminComponent, false)
            } catch (_: Exception) {
                // Safe cleanup
            }
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_BLUETOOTH)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_BLUETOOTH)
            }
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA)
            dpm.setApplicationRestrictions(adminComponent, CHROME_PACKAGE, Bundle())
            dpm.setUninstallBlocked(adminComponent, context.packageName, false)
            setManagedRuntimePermissionsLocked(lockGranted = false)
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

    /**
     * Locks WorkGuard's own location & notification permissions to GRANTED (uneditable by user in Settings)
     * when Device Owner is active, or resets them to DEFAULT when releasing control.
     */
    fun setManagedRuntimePermissionsLocked(lockGranted: Boolean): Int {
        if (!dpm.isDeviceOwnerApp(context.packageName)) return 0
        val grantState = if (lockGranted) {
            DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
        } else {
            DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT
        }
        val perms = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        var applied = 0
        for (perm in perms) {
            try {
                val ok = dpm.setPermissionGrantState(
                    adminComponent,
                    context.packageName,
                    perm,
                    grantState,
                )
                if (ok && lockGranted) applied++
            } catch (_: Exception) {
                // Skip safely if an OEM/API version disallows locking this specific permission
            }
        }
        return applied
    }

    /**
     * Turns system Location master toggle ON when provisioned as Device Owner (Android 11 / API 30+).
     */
    fun ensureSystemLocationEnabled(): Boolean {
        if (!dpm.isDeviceOwnerApp(context.packageName)) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return try {
            dpm.setLocationEnabled(adminComponent, true)
            true
        } catch (_: Exception) {
            false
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
