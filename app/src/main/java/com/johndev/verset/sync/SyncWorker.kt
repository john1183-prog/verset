package com.johndev.verset.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Legacy scheduled sync is inert during the v2 database transition.
 * Do not schedule this worker until a versioned sync protocol is implemented.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = Result.failure()

    companion object {
        fun schedule(context: Context) = Unit
        fun cancel(context: Context) = Unit
    }
}
