package com.example.security

import android.content.Context
import android.os.Build
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.PolicyPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private val Context.workGuardDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "workguard_prefs",
)

data class SecuritySettings(
    val hasAdminPin: Boolean = false,
    val isWorkModeActive: Boolean = false,
    val activePreset: String = PolicyPreset.STRICT_WORK,
    val companyName: String = "My Business",
    val uninstallProtectionRequested: Boolean = true,
    val blockAirplaneMode: Boolean = true,
    val blockLocationChanges: Boolean = true,
    val blockWifiChanges: Boolean = true,
    val blockMobileDataChanges: Boolean = true,
    val blockChromeIncognito: Boolean = true,
    val lockAppOpenWithPin: Boolean = false,
    val failedPinAttempts: Int = 0,
    val lockoutUntilEpochMs: Long = 0L,
)

sealed interface PinVerifyResult {
    data object Success : PinVerifyResult
    data class WrongPin(val remainingAttempts: Int) : PinVerifyResult
    data class LockedOut(val remainingSeconds: Int) : PinVerifyResult
    data object NotConfigured : PinVerifyResult
}

class PinSecurityManager(private val context: Context) {

    private val ds = context.workGuardDataStore

    companion object {
        private val KEY_PIN_HASH = stringPreferencesKey("admin_pin_hash")
        private val KEY_PIN_SALT = stringPreferencesKey("admin_pin_salt")
        private val KEY_PIN_ALGO = stringPreferencesKey("admin_pin_algo")
        private val KEY_WORK_MODE = booleanPreferencesKey("work_mode_active")
        private val KEY_ACTIVE_PRESET = stringPreferencesKey("active_preset")
        private val KEY_COMPANY_NAME = stringPreferencesKey("company_name")
        private val KEY_UNINSTALL_GUARD = booleanPreferencesKey("uninstall_guard_requested")
        private val KEY_BLOCK_AIRPLANE = booleanPreferencesKey("block_airplane_mode")
        private val KEY_BLOCK_LOCATION = booleanPreferencesKey("block_location_changes")
        private val KEY_BLOCK_WIFI = booleanPreferencesKey("block_wifi_changes")
        private val KEY_BLOCK_MOBILE_DATA = booleanPreferencesKey("block_mobile_data_changes")
        private val KEY_BLOCK_CHROME_INCOGNITO = booleanPreferencesKey("block_chrome_incognito")
        private val KEY_APP_OPEN_PIN_LOCK = booleanPreferencesKey("app_open_pin_lock")
        private val KEY_FAILED_ATTEMPTS = intPreferencesKey("failed_pin_attempts")
        private val KEY_LOCKOUT_UNTIL = longPreferencesKey("lockout_until_ms")

        private const val ITERATIONS = 120_000
        private const val KEY_LENGTH_BITS = 256
        private const val SALT_BYTES = 16
        private const val MAX_FAILED_ATTEMPTS = 5
        private const val LOCKOUT_DURATION_MS = 30_000L

        private val DEFAULT_ALGO = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            "PBKDF2WithHmacSHA256"
        } else {
            "PBKDF2WithHmacSHA1"
        }
    }

    val settingsFlow: Flow<SecuritySettings> = ds.data.map { prefs ->
        SecuritySettings(
            hasAdminPin = !prefs[KEY_PIN_HASH].isNullOrBlank() && !prefs[KEY_PIN_SALT].isNullOrBlank(),
            isWorkModeActive = prefs[KEY_WORK_MODE] ?: false,
            activePreset = prefs[KEY_ACTIVE_PRESET] ?: PolicyPreset.STRICT_WORK,
            companyName = prefs[KEY_COMPANY_NAME] ?: "My Business",
            uninstallProtectionRequested = prefs[KEY_UNINSTALL_GUARD] ?: true,
            blockAirplaneMode = prefs[KEY_BLOCK_AIRPLANE] ?: true,
            blockLocationChanges = prefs[KEY_BLOCK_LOCATION] ?: true,
            blockWifiChanges = prefs[KEY_BLOCK_WIFI] ?: true,
            blockMobileDataChanges = prefs[KEY_BLOCK_MOBILE_DATA] ?: true,
            blockChromeIncognito = prefs[KEY_BLOCK_CHROME_INCOGNITO] ?: true,
            lockAppOpenWithPin = prefs[KEY_APP_OPEN_PIN_LOCK] ?: false,
            failedPinAttempts = prefs[KEY_FAILED_ATTEMPTS] ?: 0,
            lockoutUntilEpochMs = prefs[KEY_LOCKOUT_UNTIL] ?: 0L,
        )
    }

    suspend fun setAdminPin(pin: String): Boolean {
        if (!isValidPinFormat(pin)) return false
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val algo = DEFAULT_ALGO
        val hash = deriveKey(pin.toCharArray(), salt, algo)
        ds.edit { prefs ->
            prefs[KEY_PIN_HASH] = Base64.encodeToString(hash, Base64.NO_WRAP)
            prefs[KEY_PIN_SALT] = Base64.encodeToString(salt, Base64.NO_WRAP)
            prefs[KEY_PIN_ALGO] = algo
            prefs[KEY_FAILED_ATTEMPTS] = 0
            prefs[KEY_LOCKOUT_UNTIL] = 0L
        }
        return true
    }

    suspend fun verifyPin(pin: String): PinVerifyResult {
        val prefs = ds.data.first()
        val now = System.currentTimeMillis()
        val lockoutUntil = prefs[KEY_LOCKOUT_UNTIL] ?: 0L
        if (lockoutUntil > now) {
            val remainingSec = ((lockoutUntil - now + 999) / 1000).toInt()
            return PinVerifyResult.LockedOut(remainingSec)
        }

        val storedHashB64 = prefs[KEY_PIN_HASH] ?: return PinVerifyResult.NotConfigured
        val storedSaltB64 = prefs[KEY_PIN_SALT] ?: return PinVerifyResult.NotConfigured
        val algo = prefs[KEY_PIN_ALGO] ?: "PBKDF2WithHmacSHA256"

        val salt = Base64.decode(storedSaltB64, Base64.NO_WRAP)
        val expectedHash = Base64.decode(storedHashB64, Base64.NO_WRAP)
        val candidateHash = deriveKey(pin.toCharArray(), salt, algo)

        return if (MessageDigest.isEqual(expectedHash, candidateHash)) {
            ds.edit { p ->
                p[KEY_FAILED_ATTEMPTS] = 0
                p[KEY_LOCKOUT_UNTIL] = 0L
            }
            PinVerifyResult.Success
        } else {
            val attempts = (prefs[KEY_FAILED_ATTEMPTS] ?: 0) + 1
            if (attempts >= MAX_FAILED_ATTEMPTS) {
                ds.edit { p ->
                    p[KEY_FAILED_ATTEMPTS] = 0
                    p[KEY_LOCKOUT_UNTIL] = now + LOCKOUT_DURATION_MS
                }
                PinVerifyResult.LockedOut((LOCKOUT_DURATION_MS / 1000).toInt())
            } else {
                ds.edit { p -> p[KEY_FAILED_ATTEMPTS] = attempts }
                PinVerifyResult.WrongPin(MAX_FAILED_ATTEMPTS - attempts)
            }
        }
    }

    suspend fun removeAdminPin() {
        ds.edit { prefs ->
            prefs.remove(KEY_PIN_HASH)
            prefs.remove(KEY_PIN_SALT)
            prefs.remove(KEY_PIN_ALGO)
            prefs[KEY_FAILED_ATTEMPTS] = 0
            prefs[KEY_LOCKOUT_UNTIL] = 0L
            prefs[KEY_WORK_MODE] = false
        }
    }

    suspend fun setWorkModeActive(active: Boolean) {
        ds.edit { prefs -> prefs[KEY_WORK_MODE] = active }
    }

    suspend fun setActivePreset(preset: String) {
        ds.edit { prefs -> prefs[KEY_ACTIVE_PRESET] = preset }
    }

    suspend fun setCompanyName(name: String) {
        val clean = name.trim().take(40)
        if (clean.isNotEmpty()) {
            ds.edit { prefs -> prefs[KEY_COMPANY_NAME] = clean }
        }
    }

    suspend fun setUninstallProtectionRequested(enabled: Boolean) {
        ds.edit { prefs -> prefs[KEY_UNINSTALL_GUARD] = enabled }
    }

    suspend fun setBlockAirplaneMode(enabled: Boolean) {
        ds.edit { prefs -> prefs[KEY_BLOCK_AIRPLANE] = enabled }
    }

    suspend fun setBlockLocationChanges(enabled: Boolean) {
        ds.edit { prefs -> prefs[KEY_BLOCK_LOCATION] = enabled }
    }

    suspend fun setBlockWifiChanges(enabled: Boolean) {
        ds.edit { prefs -> prefs[KEY_BLOCK_WIFI] = enabled }
    }

    suspend fun setBlockMobileDataChanges(enabled: Boolean) {
        ds.edit { prefs -> prefs[KEY_BLOCK_MOBILE_DATA] = enabled }
    }

    suspend fun setBlockChromeIncognito(enabled: Boolean) {
        ds.edit { prefs -> prefs[KEY_BLOCK_CHROME_INCOGNITO] = enabled }
    }

    suspend fun setLockAppOpenWithPin(enabled: Boolean) {
        ds.edit { prefs -> prefs[KEY_APP_OPEN_PIN_LOCK] = enabled }
    }

    fun isValidPinFormat(pin: String): Boolean = pin.length in 4..6 && pin.all { it.isDigit() }

    private fun deriveKey(pin: CharArray, salt: ByteArray, algorithm: String): ByteArray {
        val spec = PBEKeySpec(pin, salt, ITERATIONS, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(algorithm).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            pin.fill('\u0000')
        }
    }
}
