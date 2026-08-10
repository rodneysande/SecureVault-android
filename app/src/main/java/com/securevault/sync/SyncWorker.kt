package com.securevault.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.securevault.data.AppDatabase
import com.securevault.data.EventType
import com.securevault.data.SecurityEvent
import kotlinx.coroutines.delay

/**
 * Simulates pushing queued events to a remote backend. In production this
 * would POST a batch to SecureVault's ingestion API; here it just sleeps
 * briefly (network round-trip stand-in) and then marks the batch synced.
 *
 * Runs via WorkManager rather than a raw coroutine so a sync that gets
 * interrupted (app killed, connectivity drop mid-batch) is automatically
 * retried by the OS instead of silently losing events - important for a
 * device that may be offline for extended periods.
 */
class SyncWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!ConnectivityObserver.isOnline(applicationContext)) {
            return Result.retry()
        }

        val dao = AppDatabase.get(applicationContext).securityEventDao()
        val unsynced = dao.getUnsynced()
        if (unsynced.isEmpty()) return Result.success()

        // Simulated network round-trip for the batch upload.
        delay(600)

        dao.markSynced(unsynced.map { it.id })
        dao.insert(
            SecurityEvent(
                type = EventType.SYNC_COMPLETED,
                message = "Synced ${unsynced.size} queued event(s)",
                timestampEpochMs = System.currentTimeMillis(),
                synced = true
            )
        )
        return Result.success()
    }
}
