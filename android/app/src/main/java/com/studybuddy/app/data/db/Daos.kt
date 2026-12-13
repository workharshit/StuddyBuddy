package com.studybuddy.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AllowedContactDao {
    @Query("SELECT * FROM allowed_contacts ORDER BY isVip DESC, displayName ASC")
    fun observeAll(): Flow<List<AllowedContactEntity>>

    @Query("SELECT * FROM allowed_contacts")
    suspend fun getAll(): List<AllowedContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: AllowedContactEntity)

    @Query("DELETE FROM allowed_contacts WHERE normalizedKey = :key")
    suspend fun deleteByKey(key: String)
}

@Dao
interface AllowedAppDao {
    @Query("SELECT * FROM allowed_apps ORDER BY appName ASC")
    fun observeAll(): Flow<List<AllowedAppEntity>>

    @Query("SELECT * FROM allowed_apps")
    suspend fun getAll(): List<AllowedAppEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(app: AllowedAppEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(apps: List<AllowedAppEntity>)

    @Query("DELETE FROM allowed_apps WHERE packageName = :pkg")
    suspend fun delete(pkg: String)
}

@Dao
interface BlockedAppDao {
    @Query("SELECT * FROM blocked_apps ORDER BY appName ASC")
    fun observeAll(): Flow<List<BlockedAppEntity>>

    @Query("SELECT * FROM blocked_apps")
    suspend fun getAll(): List<BlockedAppEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(app: BlockedAppEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(apps: List<BlockedAppEntity>)

    @Query("DELETE FROM blocked_apps WHERE packageName = :pkg")
    suspend fun delete(pkg: String)
}

@Dao
interface ForwardedLogDao {
    @Query("SELECT * FROM forwarded_logs ORDER BY timestamp DESC LIMIT 200")
    fun observeRecent(): Flow<List<ForwardedLogEntity>>

    @Insert
    suspend fun insert(entry: ForwardedLogEntity)

    @Query("DELETE FROM forwarded_logs")
    suspend fun clearAll()
}

@Dao
interface CallAttemptDao {
    @Insert
    suspend fun insert(attempt: CallAttemptEntity)

    @Query("SELECT * FROM call_attempts WHERE normalizedNumber = :num AND timestamp >= :sinceMs ORDER BY timestamp DESC")
    suspend fun findRecentForNumber(num: String, sinceMs: Long): List<CallAttemptEntity>

    @Query("DELETE FROM call_attempts WHERE timestamp < :beforeMs")
    suspend fun pruneOlderThan(beforeMs: Long)
}
