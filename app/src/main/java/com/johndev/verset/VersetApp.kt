package com.johndev.verset

import android.app.Application
import android.util.Log
import com.johndev.verset.data.AppDatabase
import com.johndev.verset.data.BibleLoadState
import com.johndev.verset.data.BibleLoader
import com.johndev.verset.data.CrossReferenceLoader
import com.johndev.verset.data.LegacyDatabaseCleanup
import com.johndev.verset.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VersetApp : Application() {
    lateinit var db: AppDatabase
        private set

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Room's builder is lazy: constructing the singleton does not open or scan
        // the database. Keep it available immediately, but defer disk work below.
        db = AppDatabase.get(this)

        applicationScope.launch {
            // Neither legacy-file deletion nor WorkManager's cancellation path
            // belongs on the main thread. They are independent of first-frame UI.
            try {
                LegacyDatabaseCleanup.deleteLegacyDatabase(this@VersetApp)
            } catch (error: Exception) {
                Log.w("VersetApp", "Legacy database cleanup failed", error)
            }

            try {
                // Cancel periodic work scheduled by older app installations.
                SyncWorker.cancel(this@VersetApp)
            } catch (error: Exception) {
                Log.w("VersetApp", "Legacy sync cleanup failed", error)
            }

            try {
                BibleLoader.loadIfNeeded(this@VersetApp, db)
                // Optional graph verification is not a navigation side effect.
                // Let the first screen settle after Scripture initialization,
                // then verify from the process-scoped loader even if no screen
                // ever opens Explore or the Reader cross-reference sheet.
                CrossReferenceLoader.refreshInBackground(
                    this@VersetApp,
                    db,
                    delayMillis = 5_000L
                )
            } catch (error: Exception) {
                BibleLoadState.setError(error.message ?: "Unknown resource installation error")
                Log.e("VersetApp", "Bible resource initialization failed", error)
            }
        }
    }
}
