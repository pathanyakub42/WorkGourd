package com.example.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ManagedAppDao {
    @Query("SELECT * FROM managed_app_rules ORDER BY isWorkApp ASC, isLocked DESC, appName ASC")
    fun observeAll(): Flow<List<ManagedAppRule>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rules: List<ManagedAppRule>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissing(rules: List<ManagedAppRule>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: ManagedAppRule)

    @Query("UPDATE managed_app_rules SET isLocked = :isLocked, updatedAt = :updatedAt WHERE packageName = :packageName")
    suspend fun updateLockedState(packageName: String, isLocked: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM managed_app_rules WHERE packageName = :packageName AND isCustom = 1")
    suspend fun deleteCustomApp(packageName: String)

    @Query("SELECT COUNT(*) FROM managed_app_rules")
    suspend fun count(): Int
}

@Dao
interface FleetDeviceDao {
    @Query("SELECT * FROM fleet_devices ORDER BY deviceCode ASC")
    fun observeAll(): Flow<List<FleetDevice>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(device: FleetDevice)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(devices: List<FleetDevice>)

    @Update
    suspend fun update(device: FleetDevice)

    @Delete
    suspend fun delete(device: FleetDevice)

    @Query("SELECT COUNT(*) FROM fleet_devices")
    suspend fun count(): Int
}

@Dao
interface AuditLogDao {
    @Query("SELECT * FROM audit_logs ORDER BY timestamp DESC LIMIT 100")
    fun observeRecent(): Flow<List<AuditLogEntry>>

    @Insert
    suspend fun insert(entry: AuditLogEntry)

    @Query("DELETE FROM audit_logs")
    suspend fun clearAll()
}
