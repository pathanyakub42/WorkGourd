package com.example.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.flow.Flow

class WorkGuardRepository(
    private val context: Context,
    private val database: WorkGuardDatabase,
) {
    private val appDao = database.managedAppDao()
    private val fleetDao = database.fleetDeviceDao()
    private val auditDao = database.auditLogDao()

    val appRules: Flow<List<ManagedAppRule>> = appDao.observeAll()
    val fleetDevices: Flow<List<FleetDevice>> = fleetDao.observeAll()
    val auditLogs: Flow<List<AuditLogEntry>> = auditDao.observeRecent()

    suspend fun ensureDefaultCatalogSeeded() {
        val wasEmpty = appDao.count() == 0
        appDao.insertMissing(WorkGuardDatabase.DEFAULT_APP_CATALOG)
        if (wasEmpty) {
            logAudit("Policy Catalog Ready", "Loaded ${WorkGuardDatabase.DEFAULT_APP_CATALOG.size} standard Android app policy definitions.", "Policy")
        }
    }

    suspend fun setAppLocked(packageName: String, appName: String, locked: Boolean) {
        appDao.updateLockedState(packageName, locked)
        val verb = if (locked) "Locked" else "Unlocked"
        logAudit("$verb $appName", "Package $packageName updated in local policy.", "App Lock")
    }

    suspend fun addCustomApp(packageName: String, appName: String, category: String, locked: Boolean, isWorkApp: Boolean) {
        val cleanPkg = packageName.trim()
        val cleanName = appName.trim()
        appDao.upsert(
            ManagedAppRule(
                packageName = cleanPkg,
                appName = cleanName,
                category = category,
                isLocked = locked,
                isWorkApp = isWorkApp,
                isCustom = true,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        logAudit("Added $cleanName", "Custom rule ($cleanPkg) • ${if (locked) "Locked" else "Allowed"}.", "App Lock")
    }

    suspend fun deleteCustomApp(rule: ManagedAppRule) {
        appDao.deleteCustomApp(rule.packageName)
        logAudit("Removed ${rule.appName}", "Deleted custom package rule ${rule.packageName}.", "App Lock")
    }

    suspend fun applyPreset(preset: String, currentRules: List<ManagedAppRule>) {
        val now = System.currentTimeMillis()
        val updated = currentRules.map { rule ->
            val shouldLock = when (preset) {
                PolicyPreset.STRICT_WORK -> !rule.isWorkApp
                PolicyPreset.FIELD_SALES -> when (rule.category) {
                    AppCategory.VIDEO, AppCategory.GAMES, AppCategory.FILES, AppCategory.MEDIA -> true
                    AppCategory.SOCIAL -> rule.packageName != "com.whatsapp"
                    else -> false
                }
                PolicyPreset.WAREHOUSE -> when (rule.category) {
                    AppCategory.VIDEO, AppCategory.SOCIAL, AppCategory.GAMES, AppCategory.MEDIA, AppCategory.BROWSER, AppCategory.FILES -> true
                    else -> false
                }
                else -> rule.isLocked
            }
            rule.copy(isLocked = shouldLock, updatedAt = now)
        }
        appDao.insertAll(updated)
        val lockedCount = updated.count { it.isLocked }
        logAudit("Applied $preset Preset", "$lockedCount apps marked as locked.", "Policy")
    }

    suspend fun saveDevice(device: FleetDevice) {
        if (device.id == 0) {
            fleetDao.insert(device.copy(updatedAt = System.currentTimeMillis()))
            logAudit("Added ${device.deviceCode}", "Assigned to ${device.assignedEmployee.ifBlank { "Unassigned" }} (${device.department.ifBlank { "General" }}).", "Fleet")
        } else {
            fleetDao.update(device.copy(updatedAt = System.currentTimeMillis()))
            logAudit("Updated ${device.deviceCode}", "Status: ${device.status} • Profile: ${device.policyProfile}.", "Fleet")
        }
    }

    suspend fun deleteDevice(device: FleetDevice) {
        fleetDao.delete(device)
        logAudit("Removed ${device.deviceCode}", "Removed device slot from fleet roster.", "Fleet")
    }

    suspend fun ensureTwoDevicesInitialized() {
        if (fleetDao.count() == 0) {
            val slots = listOf(
                FleetDevice(
                    deviceCode = "Phone 1",
                    deviceModel = "Company Phone",
                    assignedEmployee = "",
                    department = "",
                    policyProfile = PolicyPreset.STRICT_WORK,
                    status = DeviceStatus.PENDING_SETUP,
                    notes = "",
                ),
                FleetDevice(
                    deviceCode = "Phone 2",
                    deviceModel = "Company Phone",
                    assignedEmployee = "",
                    department = "",
                    policyProfile = PolicyPreset.STRICT_WORK,
                    status = DeviceStatus.PENDING_SETUP,
                    notes = "",
                ),
            )
            fleetDao.insertAll(slots)
        }
    }

    suspend fun logAudit(action: String, details: String, category: String) {
        auditDao.insert(
            AuditLogEntry(
                action = action,
                details = details,
                category = category,
                timestamp = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun clearAuditLogs() {
        auditDao.clearAll()
    }

    fun isPackageInstalled(packageName: String): Boolean {
        val pm = context.packageManager
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun launchApp(packageName: String): Boolean {
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage(packageName) ?: return false
        return try {
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun getInstalledPackageSet(rules: List<ManagedAppRule>): Set<String> =
        rules.filter { isPackageInstalled(it.packageName) }.map { it.packageName }.toSet()
}
