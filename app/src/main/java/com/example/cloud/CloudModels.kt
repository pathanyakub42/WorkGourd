package com.example.cloud

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

object CloudRoles {
    const val ADMIN_EMAIL = "yakubpathanf@gmail.com"
    const val MANAGED_DEVICE_EMAIL = "unknown258056@gmail.com"

    fun resolveRole(email: String?, isVerified: Boolean): AccountRole {
        if (!isVerified || email.isNullOrBlank()) return AccountRole.UNAUTHORIZED
        return when (email.trim().lowercase()) {
            ADMIN_EMAIL -> AccountRole.ADMIN
            MANAGED_DEVICE_EMAIL -> AccountRole.MANAGED_DEVICE
            else -> AccountRole.UNAUTHORIZED
        }
    }
}

enum class AccountRole {
    ADMIN,
    MANAGED_DEVICE,
    UNAUTHORIZED,
}

enum class RemoteCommand(val wireValue: String) {
    NONE("NONE"),
    APPLY("APPLY"),
    LOCK_SCREEN("LOCK_SCREEN"),
    RELEASE_OWNER("RELEASE_OWNER");

    companion object {
        fun fromRaw(raw: String?): RemoteCommand =
            entries.firstOrNull { it.wireValue == raw } ?: NONE
    }
}

/**
 * Firestore document model for `/managed_devices/{deviceId}`.
 * Uses @DocumentId (never stored as an "id" field in document maps),
 * @Keep for R8 safety, defaults on all fields, and no `is`-prefixed Booleans.
 */
@Keep
@IgnoreExtraProperties
data class ManagedDeviceDoc(
    @DocumentId val id: String = "",
    val deviceUid: String = "",
    val deviceEmail: String = "",
    val adminEmail: String = "",
    val deviceLabel: String = "",
    val androidVersion: String = "",
    val ownerActive: Boolean = false,
    val adminActive: Boolean = false,
    val blockFactoryReset: Boolean = true,
    val lockWifi: Boolean = true,
    val blockChromeIncognito: Boolean = true,
    val blockUninstall: Boolean = true,
    val lockedPackages: List<String> = emptyList(),
    val remoteCommand: String = RemoteCommand.NONE.wireValue,
    val commandNonce: Long = 0L,
    val lastSyncSummary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    @ServerTimestamp val lastSeenAt: Timestamp? = null,
) {
    val parsedCommand: RemoteCommand
        get() = RemoteCommand.fromRaw(remoteCommand)
}

sealed interface CloudUiState<out T> {
    data object Loading : CloudUiState<Nothing>
    data class Success<T>(val data: T) : CloudUiState<T>
    data class Error(val message: String) : CloudUiState<Nothing>
}
