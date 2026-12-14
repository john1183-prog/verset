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
        // The old Room v3 database is intentionally retired, not migrated.
        LegacyDatabaseCleanup.deleteLegacyDatabase(this)
        db = AppDatabase.get(this)

        // Cancel any periodic work scheduled by an older app installation.
        SyncWorker.cancel(this)

        applicationScope.launch {
            try {
                BibleLoader.loadIfNeeded(this@VersetApp, db)
                try {
                    CrossReferenceLoader.refresh(this@VersetApp, db)
                } catch (resourceError: Exception) {
                    Log.w(
                        "VersetApp",
                        "Could not refresh optional cross-reference resource status",
                        resourceError
                    )
                }
            } catch (error: Exception) {
                BibleLoadState.setError(error.message ?: "Unknown resource installation error")
                Log.e("VersetApp", "Bible resource initialization failed", error)
            }
        }
    }
}
