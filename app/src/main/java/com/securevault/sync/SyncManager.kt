package com.securevault.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

object SyncManager {
    private const val UNIQUE_WORK_NAME = "securevault_sync"

    /**
     * Enqueues a sync pass constrained to require connectivity. If the
     * device is offline, WorkManager holds the job and fires it the
     * moment connectivity returns - no polling loop needed. Calling this
     * repeatedly (e.g. every app open) is safe/cheap due to KEEP policy.
     */
    fun requestSync(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context)
            .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }
}
