package com.example.cloud

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import java.util.UUID

private val Context.cloudDeviceDataStore by preferencesDataStore(name = "workguard_cloud_identity")

/**
 * Generates and persists a random, privacy-safe Firestore document ID per app installation
 * (no IMEI, serial number, or hardware identifier required).
 */
class DeviceIdentityStore(private val context: Context) {

    private val deviceIdKey = stringPreferencesKey("cloud_device_id")

    suspend fun getOrCreateDeviceId(): String {
        val prefs = context.applicationContext.cloudDeviceDataStore.data.first()
        val existing = prefs[deviceIdKey]
        if (!existing.isNullOrBlank() && existing.matches(Regex("^[a-zA-Z0-9_\\-]{4,128}$"))) {
            return existing
        }
        val generated = "dev_" + UUID.randomUUID().toString().replace("-", "").take(20)
        context.applicationContext.cloudDeviceDataStore.edit { mutable ->
            mutable[deviceIdKey] = generated
        }
        return generated
    }
}
