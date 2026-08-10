package com.securevault.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class EventType {
    PAYLOAD_STORED,
    ACCESS_GRANTED,
    TAMPER_DETECTED,
    DECRYPTION_ERROR,
    SYNC_COMPLETED
}

/**
 * A single security/access log entry. Written locally the instant an event
 * happens (no network dependency) and flipped to synced=true once a sync
 * pass successfully "uploads" it. Kept intentionally narrow - a handful of
 * primitive columns - to stay cheap on low-spec devices with large queues.
 */
@Entity(tableName = "security_events")
data class SecurityEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: EventType,
    val message: String,
    val timestampEpochMs: Long,
    val synced: Boolean = false
)
