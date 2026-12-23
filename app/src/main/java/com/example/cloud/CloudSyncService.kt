package com.example.cloud

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.WorkGuardDatabase
import com.example.policy.DeviceOwnerManager
import com.example.policy.InstalledAppsScanner
import com.example.security.PinSecurityManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/**
 * Transparent persistent foreground service that keeps cloud policy sync and
 * (when enabled + permitted) live location sharing active on managed work phones.
 * Always displays a clear ongoing notification telling the user what is active.
 */
class CloudSyncService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var listenerJob: Job? = null
    private var lastHandledNonce: Long = -1L

    private var activeDeviceId: String? = null
    private var activeRepo: CloudControlRepository? = null
    private var latestDoc: ManagedDeviceDoc? = null
    private var locationManager: LocationManager? = null
    private var isLocationTracking: Boolean = false
    private var lastUploadedLocMs: Long = 0L
    private var lastUploadedLoc: Location? = null
    private var currentStatusText: String = "Active in background"
    private var packageReceiverRegistered: Boolean = false

    private val packageAddedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_PACKAGE_ADDED) return
            if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
            val repo = activeRepo ?: return
            val deviceId = activeDeviceId ?: return
            val doc = latestDoc ?: return
            serviceScope.launch {
                val refreshed = InstalledAppsScanner.encodeForCloud(
                    InstalledAppsScanner.scanInstalledApps(applicationContext),
                )
                val nextAlerts = RemoteCommandExecutor.detectNewInstalledApps(
                    previousInstalled = doc.installedApps,
                    currentInstalled = refreshed,
                    existingAlerts = doc.newInstalledApps,
                    selfPackageName = applicationContext.packageName,
                ) ?: return@launch
                if (nextAlerts != doc.newInstalledApps || refreshed != doc.installedApps) {
                    repo.reportInstalledAppsSnapshot(
                        deviceId = deviceId,
                        installedApps = refreshed,
                        newInstalledApps = nextAlerts,
                    )
                }
            }
        }
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val deviceId = activeDeviceId ?: return
            val repo = activeRepo ?: return
            val now = System.currentTimeMillis()
            val movedEnough = lastUploadedLoc?.distanceTo(location)?.let { it >= MIN_DISTANCE_M } ?: true
            val timeElapsed = now - lastUploadedLocMs >= MIN_UPLOAD_INTERVAL_MS
            if (!timeElapsed && !movedEnough) return
            uploadLocationFix(repo, deviceId, location)
        }

        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        ensureNotificationChannel()
        registerPackageAddedReceiver()
    }

    private fun registerPackageAddedReceiver() {
        if (packageReceiverRegistered) return
        try {
            val filter = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
                addDataScheme("package")
            }
            ContextCompat.registerReceiver(
                this,
                packageAddedReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
            packageReceiverRegistered = true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to register package added receiver", e)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val user = Firebase.auth.currentUser
        val role = if (user != null) {
            CloudRoles.resolveRole(user.email, user.isEmailVerified)
        } else {
            null
        }
        if (role != AccountRole.MANAGED_DEVICE) {
            stopSelf()
            return START_NOT_STICKY
        }

        // Ensure Device Owner locks WorkGuard's location & notification permissions ON
        // before promoting the foreground service so Android 12+ attaches the LOCATION type cleanly.
        DeviceOwnerManager(applicationContext).setManagedRuntimePermissionsLocked(lockGranted = true)
        val hasLocPerm = LiveLocationHelper.hasLocationPermission(applicationContext)
        if (!promoteForeground(hasLocPerm)) {
            return START_NOT_STICKY
        }

        startBackgroundListener()
        return START_STICKY
    }

    private fun promoteForeground(hasLocPerm: Boolean): Boolean {
        return try {
            val title = if (hasLocPerm) {
                "WorkGuard • Live Location Sharing ON"
            } else {
                "WorkGuard • Cloud Sync Active"
            }
            val notification = buildNotification(title, currentStatusText)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                if (hasLocPerm) {
                    types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                }
                startForeground(NOTIFICATION_ID, notification, types)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to promote CloudSyncService to foreground", e)
            stopSelf()
            false
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.i(TAG, "Foreground service timeout reached; stopping cleanly.")
        stopLocationUpdates()
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (packageReceiverRegistered) {
            try {
                unregisterReceiver(packageAddedReceiver)
            } catch (_: Exception) {
                // Safe cleanup
            }
            packageReceiverRegistered = false
        }
        stopLocationUpdates()
        listenerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startBackgroundListener() {
        if (listenerJob?.isActive == true) return
        listenerJob = serviceScope.launch {
            try {
                val repo = CloudControlRepository(applicationContext)
                val deviceOwnerManager = DeviceOwnerManager(applicationContext)
                val pinSecurityManager = PinSecurityManager(applicationContext)
                val identityStore = DeviceIdentityStore(applicationContext)
                var lastSyncedPinLock: Boolean? = null
                val deviceId = identityStore.getOrCreateDeviceId()
                activeRepo = repo
                activeDeviceId = deviceId

                val defaultLocked = WorkGuardDatabase.DEFAULT_APP_CATALOG
                    .filter { it.isLocked }
                    .map { it.packageName }
                val osStatus = deviceOwnerManager.getStatus()
                val installed = InstalledAppsScanner.encodeForCloud(
                    InstalledAppsScanner.scanInstalledApps(applicationContext),
                )
                val battery = RemoteCommandExecutor.readBatteryPercent(applicationContext)
                repo.enrollOrCheckInDevice(
                    deviceId = deviceId,
                    ownerActive = osStatus.isDeviceOwner,
                    adminActive = osStatus.isAdminActive,
                    defaultLockedPackages = defaultLocked,
                    installedApps = installed,
                    batteryPercent = battery,
                    summary = if (osStatus.isDeviceOwner) {
                        "Device Owner active — background sync running"
                    } else {
                        "Standard Mode — background sync running"
                    },
                )

                repo.observeManagedDevice(deviceId)
                    .catch { error ->
                        if (error is CancellationException) throw error
                        Log.w(TAG, "Background Firestore listener error", error)
                    }
                    .collect { doc ->
                        if (doc == null) return@collect
                        latestDoc = doc

                        // Sync live location listener state with admin's shareLiveLocation toggle
                        if (doc.shareLiveLocation || doc.lockLocation) {
                            deviceOwnerManager.setManagedRuntimePermissionsLocked(lockGranted = true)
                        }
                        if (doc.lockLocation) {
                            deviceOwnerManager.ensureSystemLocationEnabled()
                        }
                        if (lastSyncedPinLock != doc.lockAppOpenWithPin) {
                            lastSyncedPinLock = doc.lockAppOpenWithPin
                            pinSecurityManager.setLockAppOpenWithPin(doc.lockAppOpenWithPin)
                        }
                        syncLocationTracking(repo, deviceId, doc.shareLiveLocation)

                        val cmd = doc.parsedCommand
                        if (cmd == RemoteCommand.NONE) return@collect
                        if (doc.commandNonce > 0L && doc.commandNonce == lastHandledNonce) return@collect
                        if (!RemoteCommandExecutor.tryClaimCommandNonce(doc.commandNonce)) return@collect
                        lastHandledNonce = doc.commandNonce

                        if (cmd == RemoteCommand.REFRESH_LOCATION) {
                            pushImmediateLocation(repo, deviceId, doc.shareLiveLocation)
                        }

                        // Execute lock/unlock APPLY immediately using cached app list (no PackageManager scan delay!)
                        val needsFreshScan = cmd == RemoteCommand.REFRESH_APPS || cmd == RemoteCommand.RELEASE_OWNER
                        val installedForCommand = if (needsFreshScan) {
                            InstalledAppsScanner.encodeForCloud(
                                InstalledAppsScanner.scanInstalledApps(applicationContext),
                            )
                        } else {
                            doc.installedApps
                        }
                        val summary = RemoteCommandExecutor.executeCommand(
                            deviceOwnerManager = deviceOwnerManager,
                            doc = doc,
                            refreshedInstalled = installedForCommand,
                        )
                        val updatedNewApps = if (needsFreshScan) {
                            RemoteCommandExecutor.detectNewInstalledApps(
                                previousInstalled = doc.installedApps,
                                currentInstalled = installedForCommand,
                                existingAlerts = doc.newInstalledApps,
                                selfPackageName = applicationContext.packageName,
                            )
                        } else {
                            null
                        }
                        val updatedStatus = deviceOwnerManager.getStatus()
                        val updatedBattery = RemoteCommandExecutor.readBatteryPercent(applicationContext)
                        repo.acknowledgeCommand(
                            deviceId = deviceId,
                            ownerActive = updatedStatus.isDeviceOwner,
                            adminActive = updatedStatus.isAdminActive,
                            installedApps = installedForCommand,
                            newInstalledApps = updatedNewApps,
                            batteryPercent = updatedBattery,
                            summary = summary,
                        )
                        if (cmd == RemoteCommand.RELEASE_OWNER && !updatedStatus.isDeviceOwner) {
                            stopLocationUpdates()
                            stopSelf()
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Background cloud sync initialization error", e)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun syncLocationTracking(
        repo: CloudControlRepository,
        deviceId: String,
        enabledByAdmin: Boolean,
    ) {
        val permitted = LiveLocationHelper.hasLocationPermission(applicationContext)
        val shouldTrack = enabledByAdmin && permitted

        if (shouldTrack && !isLocationTracking) {
            promoteForeground(true)
            val lm = locationManager ?: return
            var registered = false
            try {
                if (LiveLocationHelper.isProviderEnabledSafe(lm, LocationManager.GPS_PROVIDER)) {
                    lm.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        LOCATION_INTERVAL_MS,
                        MIN_DISTANCE_M,
                        locationListener,
                        Looper.getMainLooper(),
                    )
                    registered = true
                }
                if (LiveLocationHelper.isProviderEnabledSafe(lm, LocationManager.NETWORK_PROVIDER)) {
                    lm.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        LOCATION_INTERVAL_MS,
                        MIN_DISTANCE_M,
                        locationListener,
                        Looper.getMainLooper(),
                    )
                    registered = true
                }
                if (!registered && LiveLocationHelper.isProviderEnabledSafe(lm, LocationManager.PASSIVE_PROVIDER)) {
                    lm.requestLocationUpdates(
                        LocationManager.PASSIVE_PROVIDER,
                        LOCATION_INTERVAL_MS,
                        MIN_DISTANCE_M,
                        locationListener,
                        Looper.getMainLooper(),
                    )
                    registered = true
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "Location permission missing while registering updates", e)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to register location updates", e)
            }
            if (registered) {
                isLocationTracking = true
                currentStatusText = "Tap to open WorkGuard"
                refreshNotification()
                pushImmediateLocation(repo, deviceId, true)
            } else {
                serviceScope.launch {
                    repo.updateLiveLocation(deviceId = deviceId, sharingActive = false)
                }
            }
        } else if (!shouldTrack && isLocationTracking) {
            stopLocationUpdates()
            currentStatusText = if (!enabledByAdmin) {
                "Location sharing paused"
            } else {
                "Waiting for location permission"
            }
            refreshNotification()
            serviceScope.launch {
                repo.updateLiveLocation(deviceId = deviceId, sharingActive = false)
            }
        }
    }

    private fun stopLocationUpdates() {
        if (!isLocationTracking) return
        try {
            locationManager?.removeUpdates(locationListener)
        } catch (_: Exception) {
            // Safe cleanup
        }
        isLocationTracking = false
    }

    private fun pushImmediateLocation(
        repo: CloudControlRepository,
        deviceId: String,
        enabledByAdmin: Boolean,
    ) {
        if (!enabledByAdmin || !LiveLocationHelper.hasLocationPermission(applicationContext)) {
            serviceScope.launch {
                repo.updateLiveLocation(deviceId = deviceId, sharingActive = false)
            }
            return
        }
        val loc = LiveLocationHelper.getBestLastKnownLocation(applicationContext)
        if (loc != null) {
            uploadLocationFix(repo, deviceId, loc)
        } else {
            serviceScope.launch {
                repo.updateLiveLocation(deviceId = deviceId, sharingActive = true)
            }
        }
    }

    private fun uploadLocationFix(
        repo: CloudControlRepository,
        deviceId: String,
        location: Location,
    ) {
        lastUploadedLocMs = System.currentTimeMillis()
        lastUploadedLoc = location
        serviceScope.launch {
            val address = LiveLocationHelper.resolveAddress(
                applicationContext,
                location.latitude,
                location.longitude,
            )
            val battery = RemoteCommandExecutor.readBatteryPercent(applicationContext)
            val updatedHistory = buildUpdatedHistory(
                existing = latestDoc?.locationHistory.orEmpty(),
                lat = location.latitude,
                lng = location.longitude,
                nowMs = System.currentTimeMillis(),
            )
            repo.updateLiveLocation(
                deviceId = deviceId,
                sharingActive = true,
                latitude = location.latitude,
                longitude = location.longitude,
                accuracyM = location.accuracy.toDouble(),
                address = address,
                locationHistory = updatedHistory,
                batteryPercent = battery,
            )
        }
    }

    private fun buildUpdatedHistory(
        existing: List<String>,
        lat: Double,
        lng: Double,
        nowMs: Long,
    ): List<String>? {
        val lastPoint = LocationTrailPoint.decodeAll(existing).lastOrNull()
        val shouldAppend = if (lastPoint == null) {
            true
        } else {
            val results = FloatArray(1)
            Location.distanceBetween(lastPoint.latitude, lastPoint.longitude, lat, lng, results)
            val movedMeters = results[0]
            movedMeters >= TRAIL_MIN_DISTANCE_M || (nowMs - lastPoint.timestampMs) >= TRAIL_MIN_INTERVAL_MS
        }
        if (!shouldAppend) return null
        val encoded = LocationTrailPoint.encode(lat, lng, nowMs)
        return (existing + encoded).takeLast(MAX_TRAIL_POINTS)
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            try {
                nm.deleteNotificationChannel(LEGACY_CHANNEL_ID)
            } catch (_: Exception) {
                // Safe if legacy channel does not exist
            }
            val channel = NotificationChannel(
                CHANNEL_ID,
                "WorkGuard Sync & Location",
                NotificationManager.IMPORTANCE_MIN,
            ).apply {
                description = "Quiet ongoing status when WorkGuard cloud sync and live location sharing are active."
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun refreshNotification() {
        val title = if (isLocationTracking) {
            "WorkGuard • Live Location Sharing ON"
        } else {
            "WorkGuard • Cloud Sync Active"
        }
        try {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            nm.notify(NOTIFICATION_ID, buildNotification(title, currentStatusText))
        } catch (_: Exception) {
            // Ignored if notification permission was denied
        }
    }

    private fun buildNotification(title: String, statusText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_workguard)
            .setContentTitle(title)
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(pi)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    companion object {
        private const val TAG = "CloudSyncService"
        private const val LEGACY_CHANNEL_ID = "workguard_cloud_sync"
        private const val CHANNEL_ID = "workguard_cloud_sync_quiet"
        private const val NOTIFICATION_ID = 4201
        private const val LOCATION_INTERVAL_MS = 12_000L
        private const val MIN_UPLOAD_INTERVAL_MS = 10_000L
        private const val MIN_DISTANCE_M = 8f
        private const val TRAIL_MIN_DISTANCE_M = 40f
        private const val TRAIL_MIN_INTERVAL_MS = 5L * 60L * 1000L
        private const val MAX_TRAIL_POINTS = 60

        fun start(context: Context) {
            val appCtx = context.applicationContext
            val user = Firebase.auth.currentUser ?: return
            if (CloudRoles.resolveRole(user.email, user.isEmailVerified) != AccountRole.MANAGED_DEVICE) {
                return
            }
            try {
                val intent = Intent(appCtx, CloudSyncService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Unable to start CloudSyncService", e)
            }
        }

        fun stop(context: Context) {
            try {
                context.applicationContext.stopService(
                    Intent(context.applicationContext, CloudSyncService::class.java),
                )
            } catch (_: Exception) {
                // Ignore if already stopped
            }
        }
    }
}
