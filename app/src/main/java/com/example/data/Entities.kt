package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

object AppCategory {
    const val VIDEO = "Video"
    const val SOCIAL = "Social"
    const val MUSIC = "Music"
    const val TV = "TV"
    const val PAYMENT = "Payment"
    const val STORE = "Store"
    const val FILES = "Files"
    const val BROWSER = "Browser"
    const val GAMES = "Games"
    const val MEDIA = "Media"
    const val WORK = "Work"
    const val CUSTOM = "Custom"
}

object DeviceStatus {
    const val MANAGED = "MANAGED"
    const val PENDING_SETUP = "PENDING_SETUP"
    const val NEEDS_REVIEW = "NEEDS_REVIEW"
}

object PolicyPreset {
    const val STRICT_WORK = "Strict Work"
    const val FIELD_SALES = "Field Sales"
    const val WAREHOUSE = "Warehouse"
    const val CUSTOM = "Custom"
}

@Entity(tableName = "managed_app_rules")
data class ManagedAppRule(
    @PrimaryKey val packageName: String,
    val appName: String,
    val category: String,
    val isLocked: Boolean,
    val isWorkApp: Boolean = false,
    val isCustom: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "fleet_devices")
data class FleetDevice(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val deviceCode: String,
    val deviceModel: String,
    val assignedEmployee: String,
    val department: String,
    val policyProfile: String = PolicyPreset.STRICT_WORK,
    val status: String = DeviceStatus.PENDING_SETUP,
    val notes: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "audit_logs")
data class AuditLogEntry(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val action: String,
    val details: String,
    val category: String,
    val timestamp: Long = System.currentTimeMillis(),
)
