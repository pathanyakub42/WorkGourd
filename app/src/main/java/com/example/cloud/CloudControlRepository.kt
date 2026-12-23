package com.example.cloud

import android.content.Context
import android.os.Build
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CloudControlRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id),
        ),
    )

    companion object {
        private const val COLLECTION_DEVICES = "managed_devices"
    }

    private fun requireSignedInUid(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google first.")

    private fun currentDeviceLabel(): String {
        val raw = listOfNotNull(Build.MANUFACTURER, Build.MODEL)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .ifBlank { "Android Work Phone" }
        return raw.take(60)
    }

    private fun currentAndroidVersion(): String =
        "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})".take(40)

    /**
     * Admin stream: observes all managed devices assigned to yakubpathanf@gmail.com.
     * Query filter matches `allow list: if isAdmin() && existing().adminEmail == 'yakubpathanf@gmail.com'`.
     */
    fun observeDevicesForAdmin(): Flow<List<ManagedDeviceDoc>> = flow {
        val uid = requireSignedInUid()
        val path = COLLECTION_DEVICES
        emitAll(
            db.collection(COLLECTION_DEVICES)
                .whereEqualTo("adminEmail", CloudRoles.ADMIN_EMAIL)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ManagedDeviceDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ).sortedBy { it.deviceLabel.lowercase() }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    /**
     * Managed device stream: listens strictly to its own enrolled document.
     */
    fun observeManagedDevice(deviceId: String): Flow<ManagedDeviceDoc?> = flow {
        val uid = requireSignedInUid()
        val path = "$COLLECTION_DEVICES/$deviceId"
        emitAll(
            db.collection(COLLECTION_DEVICES)
                .document(deviceId)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(
                        ManagedDeviceDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                },
        )
    }

    /**
     * Creates or checks in the enrolled device document under `unknown258056@gmail.com`.
     */
    suspend fun enrollOrCheckInDevice(
        deviceId: String,
        ownerActive: Boolean,
        adminActive: Boolean,
        defaultLockedPackages: List<String>,
        installedApps: List<String>,
        batteryPercent: Int,
        summary: String,
    ): Result<Unit> {
        val path = "$COLLECTION_DEVICES/$deviceId"
        return try {
            val uid = requireSignedInUid()
            val email = auth.currentUser?.email?.trim()?.lowercase()
            check(email == CloudRoles.MANAGED_DEVICE_EMAIL) {
                "Only ${CloudRoles.MANAGED_DEVICE_EMAIL} can enroll as a managed device."
            }
            require(deviceId.matches(Regex("^[a-zA-Z0-9_\\-]{4,128}$"))) { "Invalid device ID" }

            val docRef = db.collection(COLLECTION_DEVICES).document(deviceId)
            val existing = docRef.get().await()
            val safeSummary = summary.take(200)
            val safeInstalledApps = installedApps.distinct().take(200)
            val safeBattery = batteryPercent.coerceIn(-1, 100)

            if (!existing.exists()) {
                // Create payload omits @DocumentId `id` key and matches firestore.rules 1:1
                val payload = mapOf(
                    "deviceUid" to uid,
                    "deviceEmail" to CloudRoles.MANAGED_DEVICE_EMAIL,
                    "adminEmail" to CloudRoles.ADMIN_EMAIL,
                    "deviceLabel" to currentDeviceLabel(),
                    "androidVersion" to currentAndroidVersion(),
                    "ownerActive" to ownerActive,
                    "adminActive" to adminActive,
                    "blockFactoryReset" to true,
                    "lockWifi" to true,
                    "blockChromeIncognito" to true,
                    "blockUninstall" to true,
                    "blockAirplaneMode" to true,
                    "lockLocation" to true,
                    "blockUnknownInstalls" to true,
                    "lockUsbDebugging" to false,
                    "lockAppControls" to false,
                    "blockSafeBoot" to true,
                    "blockAddAccounts" to false,
                    "blockHotspot" to false,
                    "blockUsbTransfer" to false,
                    "blockDateTimeChange" to true,
                    "blockScreenCapture" to false,
                    "blockBluetooth" to false,
                    "blockExternalStorage" to false,
                    "lockAppOpenWithPin" to false,
                    "batteryPercent" to safeBattery,
                    "shareLiveLocation" to true,
                    "locationSharingActive" to false,
                    "locationHistory" to emptyList<String>(),
                    "lockedPackages" to defaultLockedPackages
                        .filter { it != "com.android.vending" }
                        .distinct()
                        .take(200),
                    "installedApps" to safeInstalledApps,
                    "newInstalledApps" to emptyList<String>(),
                    "remoteCommand" to RemoteCommand.NONE.wireValue,
                    "commandNonce" to 0L,
                    "lastSyncSummary" to safeSummary,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(payload).await()
            } else {
                // Only update if there is no pending command (otherwise snapshot listener executes it first)
                val pendingCmd = existing.getString("remoteCommand") ?: RemoteCommand.NONE.wireValue
                if (pendingCmd == RemoteCommand.NONE.wireValue) {
                    docRef.update(
                        mapOf(
                            "deviceLabel" to currentDeviceLabel(),
                            "androidVersion" to currentAndroidVersion(),
                            "ownerActive" to ownerActive,
                            "adminActive" to adminActive,
                            "batteryPercent" to safeBattery,
                            "installedApps" to safeInstalledApps,
                            "remoteCommand" to RemoteCommand.NONE.wireValue,
                            "lastSyncSummary" to safeSummary,
                            "lastSeenAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Device reports updated Device Owner status, battery, refreshed installed apps, and resets remoteCommand back to NONE.
     */
    suspend fun acknowledgeCommand(
        deviceId: String,
        ownerActive: Boolean,
        adminActive: Boolean,
        installedApps: List<String>,
        newInstalledApps: List<String>? = null,
        batteryPercent: Int,
        summary: String,
    ): Result<Unit> {
        val path = "$COLLECTION_DEVICES/$deviceId"
        return try {
            requireSignedInUid()
            val docRef = db.collection(COLLECTION_DEVICES).document(deviceId)
            val updates = mutableMapOf<String, Any>(
                "deviceLabel" to currentDeviceLabel(),
                "androidVersion" to currentAndroidVersion(),
                "ownerActive" to ownerActive,
                "adminActive" to adminActive,
                "batteryPercent" to batteryPercent.coerceIn(-1, 100),
                "installedApps" to installedApps.distinct().take(200),
                "remoteCommand" to RemoteCommand.NONE.wireValue,
                "lastSyncSummary" to summary.take(200),
                "lastSeenAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (newInstalledApps != null) {
                updates["newInstalledApps"] = newInstalledApps.distinct().take(40)
            }
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Admin action: updates policy toggles/label/locked apps and dispatches APPLY so the phone syncs immediately.
     */
    suspend fun updateDevicePolicy(
        device: ManagedDeviceDoc,
        blockFactoryReset: Boolean = device.blockFactoryReset,
        lockWifi: Boolean = device.lockWifi,
        blockChromeIncognito: Boolean = device.blockChromeIncognito,
        blockUninstall: Boolean = device.blockUninstall,
        blockAirplaneMode: Boolean = device.blockAirplaneMode,
        lockLocation: Boolean = device.lockLocation,
        blockUnknownInstalls: Boolean = device.blockUnknownInstalls,
        lockUsbDebugging: Boolean = device.lockUsbDebugging,
        lockAppControls: Boolean = device.lockAppControls,
        blockSafeBoot: Boolean = device.blockSafeBoot,
        blockAddAccounts: Boolean = device.blockAddAccounts,
        blockHotspot: Boolean = device.blockHotspot,
        blockUsbTransfer: Boolean = device.blockUsbTransfer,
        blockDateTimeChange: Boolean = device.blockDateTimeChange,
        blockScreenCapture: Boolean = device.blockScreenCapture,
        blockBluetooth: Boolean = device.blockBluetooth,
        blockExternalStorage: Boolean = device.blockExternalStorage,
        lockAppOpenWithPin: Boolean = device.lockAppOpenWithPin,
        shareLiveLocation: Boolean = device.shareLiveLocation,
        lockedPackages: List<String> = device.lockedPackages,
        newInstalledApps: List<String> = device.newInstalledApps,
        deviceLabel: String = device.deviceLabel,
        command: RemoteCommand = RemoteCommand.APPLY,
    ): Result<Unit> {
        val path = "$COLLECTION_DEVICES/${device.id}"
        return try {
            requireSignedInUid()
            require(device.id.isNotBlank()) { "Device ID is required." }
            val safeLabel = deviceLabel.trim().ifBlank { "Work Phone" }.take(60)
            val safePkgs = lockedPackages
                .filter { it != "com.android.vending" }
                .distinct()
                .take(200)
            val safeNewApps = newInstalledApps.distinct().take(40)
            val nextNonce = (device.commandNonce + 1L).coerceAtMost(999_999_999L)
            db.collection(COLLECTION_DEVICES).document(device.id)
                .update(
                    mapOf(
                        "deviceLabel" to safeLabel,
                        "blockFactoryReset" to blockFactoryReset,
                        "lockWifi" to lockWifi,
                        "blockChromeIncognito" to blockChromeIncognito,
                        "blockUninstall" to blockUninstall,
                        "blockAirplaneMode" to blockAirplaneMode,
                        "lockLocation" to lockLocation,
                        "blockUnknownInstalls" to blockUnknownInstalls,
                        "lockUsbDebugging" to lockUsbDebugging,
                        "lockAppControls" to lockAppControls,
                        "blockSafeBoot" to blockSafeBoot,
                        "blockAddAccounts" to blockAddAccounts,
                        "blockHotspot" to blockHotspot,
                        "blockUsbTransfer" to blockUsbTransfer,
                        "blockDateTimeChange" to blockDateTimeChange,
                        "blockScreenCapture" to blockScreenCapture,
                        "blockBluetooth" to blockBluetooth,
                        "blockExternalStorage" to blockExternalStorage,
                        "lockAppOpenWithPin" to lockAppOpenWithPin,
                        "shareLiveLocation" to shareLiveLocation,
                        "lockedPackages" to safePkgs,
                        "newInstalledApps" to safeNewApps,
                        "remoteCommand" to command.wireValue,
                        "commandNonce" to nextNonce,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Device action: uploads latest transparent live location fix (with visible notification active).
     */
    suspend fun updateLiveLocation(
        deviceId: String,
        sharingActive: Boolean,
        latitude: Double? = null,
        longitude: Double? = null,
        accuracyM: Double? = null,
        address: String? = null,
        locationHistory: List<String>? = null,
        batteryPercent: Int? = null,
    ): Result<Unit> {
        val path = "$COLLECTION_DEVICES/$deviceId"
        return try {
            requireSignedInUid()
            val updates = mutableMapOf<String, Any>(
                "locationSharingActive" to sharingActive,
                "lastSeenAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (latitude != null && longitude != null &&
                latitude in -90.0..90.0 && longitude in -180.0..180.0
            ) {
                updates["locationLat"] = latitude
                updates["locationLng"] = longitude
                updates["locationUpdatedAt"] = FieldValue.serverTimestamp()
            }
            if (accuracyM != null && accuracyM >= 0.0) {
                updates["locationAccuracyM"] = accuracyM.coerceAtMost(50_000.0)
            }
            if (!address.isNullOrBlank()) {
                updates["locationAddress"] = address.trim().take(200)
            }
            if (locationHistory != null) {
                updates["locationHistory"] = locationHistory.takeLast(60)
            }
            if (batteryPercent != null && batteryPercent in -1..100) {
                updates["batteryPercent"] = batteryPercent
            }
            db.collection(COLLECTION_DEVICES).document(deviceId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Device action: reports refreshed installed apps and newly detected app alerts without requiring a command.
     */
    suspend fun reportInstalledAppsSnapshot(
        deviceId: String,
        installedApps: List<String>,
        newInstalledApps: List<String>,
    ): Result<Unit> {
        val path = "$COLLECTION_DEVICES/$deviceId"
        return try {
            requireSignedInUid()
            db.collection(COLLECTION_DEVICES).document(deviceId).update(
                mapOf(
                    "installedApps" to installedApps.distinct().take(200),
                    "newInstalledApps" to newInstalledApps.distinct().take(40),
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Admin action: clears the saved location route history trail for a device.
     */
    suspend fun clearLocationHistory(deviceId: String): Result<Unit> {
        val path = "$COLLECTION_DEVICES/$deviceId"
        return try {
            requireSignedInUid()
            db.collection(COLLECTION_DEVICES).document(deviceId).update(
                mapOf(
                    "locationHistory" to emptyList<String>(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Admin action: dismisses new-app alert badges without sending an APPLY command.
     */
    suspend fun updateNewAppAlerts(deviceId: String, remaining: List<String>): Result<Unit> {
        val path = "$COLLECTION_DEVICES/$deviceId"
        return try {
            requireSignedInUid()
            db.collection(COLLECTION_DEVICES).document(deviceId).update(
                mapOf(
                    "newInstalledApps" to remaining.distinct().take(40),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Admin action: dispatches a one-shot command (APPLY, LOCK_SCREEN, RELEASE_OWNER).
     */
    suspend fun dispatchCommand(device: ManagedDeviceDoc, command: RemoteCommand): Result<Unit> {
        val path = "$COLLECTION_DEVICES/${device.id}"
        return try {
            requireSignedInUid()
            require(device.id.isNotBlank()) { "Device ID is required." }
            val nextNonce = (device.commandNonce + 1L).coerceAtMost(999_999_999L)
            db.collection(COLLECTION_DEVICES).document(device.id)
                .update(
                    mapOf(
                        "remoteCommand" to command.wireValue,
                        "commandNonce" to nextNonce,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Admin action: removes an old device entry from the cloud fleet list.
     */
    suspend fun deleteDevice(deviceId: String): Result<Unit> {
        val path = "$COLLECTION_DEVICES/$deviceId"
        return try {
            requireSignedInUid()
            require(deviceId.isNotBlank()) { "Device ID is required." }
            db.collection(COLLECTION_DEVICES).document(deviceId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
