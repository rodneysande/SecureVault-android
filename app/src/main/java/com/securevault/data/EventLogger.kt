package com.securevault.data

import android.content.Context

/**
 * Thin write-side wrapper so callers don't need to touch Room directly.
 * Every call is a local insert only - there is no network call on this
 * path, which is the point: events must never block on connectivity.
 */
class EventLogger(context: Context) {
    private val dao = AppDatabase.get(context).securityEventDao()

    suspend fun log(type: EventType, message: String) {
        dao.insert(
            SecurityEvent(
                type = type,
                message = message,
                timestampEpochMs = System.currentTimeMillis()
            )
        )
    }
}
