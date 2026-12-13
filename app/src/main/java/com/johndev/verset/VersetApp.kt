package com.johndev.verset

import android.app.Application
import android.util.Log
import com.johndev.verset.data.AppDatabase
import com.johndev.verset.data.BibleLoader
import com.johndev.verset.data.Prefs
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
        db = AppDatabase.get(this)

        applicationScope.launch {
            try {
                BibleLoader.loadIfNeeded(this@VersetApp, db, Prefs(this@VersetApp))
            } catch (error: Exception) {
                Log.e("VersetApp", "Bible resource initialization failed", error)
            }
        }

        // Legacy Firestore sync is intentionally not scheduled for the v2 schema.
    }
}
