package com.securevault.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SecurityEventDao {

    @Insert
    suspend fun insert(event: SecurityEvent): Long

    @Query("SELECT * FROM security_events ORDER BY timestampEpochMs DESC")
    fun observeAll(): Flow<List<SecurityEvent>>

    @Query("SELECT * FROM security_events WHERE synced = 0 ORDER BY timestampEpochMs ASC")
    suspend fun getUnsynced(): List<SecurityEvent>

    @Query("SELECT COUNT(*) FROM security_events WHERE synced = 0")
    fun observeUnsyncedCount(): Flow<Int>

    @Update
    suspend fun update(event: SecurityEvent)

    @Query("UPDATE security_events SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)
}
