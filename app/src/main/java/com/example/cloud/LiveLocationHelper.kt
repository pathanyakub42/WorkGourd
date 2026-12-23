package com.example.cloud

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

data class LocationSnapshot(
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Double,
    val address: String,
)

/**
 * Helper for transparent, permission-gated live location reporting using standard Android APIs.
 * Always checks runtime location permission before accessing GPS or network location providers.
 */
object LiveLocationHelper {

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun getBestLastKnownLocation(context: Context): Location? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = buildList {
            if (isProviderEnabledSafe(lm, LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
            if (isProviderEnabledSafe(lm, LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
            if (isProviderEnabledSafe(lm, LocationManager.PASSIVE_PROVIDER)) add(LocationManager.PASSIVE_PROVIDER)
        }
        var best: Location? = null
        for (provider in providers) {
            val loc = try {
                lm.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: Exception) {
                null
            } ?: continue
            if (best == null || loc.time > best.time + 60_000L ||
                (kotlin.math.abs(loc.time - best.time) <= 60_000L && loc.accuracy < best.accuracy)
            ) {
                best = loc
            }
        }
        return best
    }

    fun isProviderEnabledSafe(lm: LocationManager, provider: String): Boolean {
        return try {
            lm.isProviderEnabled(provider)
        } catch (_: Exception) {
            false
        }
    }

    suspend fun resolveAddress(context: Context, lat: Double, lng: Double): String {
        if (!Geocoder.isPresent()) return ""
        return withContext(Dispatchers.IO) {
            try {
                val geocoder = Geocoder(context, Locale.getDefault())
                val addr: Address? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    suspendCancellableCoroutine { cont ->
                        try {
                            geocoder.getFromLocation(lat, lng, 1) { list ->
                                if (cont.isActive) cont.resume(list.firstOrNull())
                            }
                        } catch (_: Exception) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(lat, lng, 1)?.firstOrNull()
                }
                formatAddress(addr)
            } catch (_: Exception) {
                ""
            }
        }
    }

    private fun formatAddress(addr: Address?): String {
        if (addr == null) return ""
        val full = addr.getAddressLine(0)?.trim().orEmpty()
        if (full.isNotEmpty()) return full.take(200)
        return listOfNotNull(
            addr.featureName,
            addr.subLocality,
            addr.locality,
            addr.adminArea,
            addr.postalCode,
        ).map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(", ")
            .take(200)
    }
}
