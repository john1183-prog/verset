package com.johndev.verset

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.os.Build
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
import java.io.ByteArrayOutputStream

class VersetApp : Application() {
    lateinit var db: AppDatabase
        private set

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        StartupDiagnostics.beginProcess()
        CrashDiagnostics.install(this)
        // Preserve the previous process's last route until historical exit metadata
        // has been captured on the IO dispatcher. NavGraph records the new route.
        // Room's builder is lazy: constructing the singleton does not open or scan
        // the database. Keep it available immediately, but defer disk work below.
        db = AppDatabase.get(this)

        applicationScope.launch {
            // Read the OS's retained exit record from the previous process and
            // preserve bounded local metadata for the in-app diagnostic export.
            logPreviousProcessExits()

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
                StartupDiagnostics.markOnce("bible-load-finished")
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

    /**
     * Android 11+ retains process-exit metadata for the owning app. Preserve a
     * bounded exception/ANR trace in local Logcat. Process-exit metadata and
     * content-free navigation breadcrumbs are also retained locally for export;
     * no diagnostic data is transmitted automatically.
     */
    private fun logPreviousProcessExits() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return

        try {
            val activityManager = getSystemService(ACTIVITY_SERVICE) as? ActivityManager ?: return
            val exits = activityManager.getHistoricalProcessExitReasons(packageName, 0, MAX_EXIT_RECORDS)
            exits.asSequence()
                .filter { it.processName == packageName }
                .forEachIndexed { index, exit ->
                    val trace = if (
                        exit.reason == ApplicationExitInfo.REASON_CRASH ||
                        exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
                        exit.reason == ApplicationExitInfo.REASON_ANR
                    ) {
                        readBoundedTrace(exit)
                    } else {
                        null
                    }

                    CrashDiagnostics.recordPreviousProcessExit(
                        context = this@VersetApp,
                        reason = exit.reason,
                        status = exit.status,
                        importance = exit.importance,
                        pssKb = exit.pss,
                        rssKb = exit.rss,
                        timestampMs = exit.timestamp,
                        trace = trace.takeIf { index == 0 }
                    )
                    Log.w(
                        EXIT_TAG,
                        "Previous exit #$index: reason=${exit.reason}, status=${exit.status}, " +
                            "importance=${exit.importance}, pssKb=${exit.pss}, rssKb=${exit.rss}, " +
                            "timestampMs=${exit.timestamp}, process=${exit.processName}, " +
                            "description=${exit.description?.take(MAX_DESCRIPTION_CHARS)}, " +
                            "traceAvailable=${!trace.isNullOrBlank()}"
                    )
                    if (!trace.isNullOrBlank()) {
                        trace.chunked(TRACE_LOG_CHUNK_CHARS).forEachIndexed { chunkIndex, chunk ->
                            Log.e(EXIT_TAG, "Previous exit #$index trace chunk $chunkIndex:\n$chunk")
                        }
                    }
                }
        } catch (error: Exception) {
            // Diagnostics must never prevent Bible initialization or first launch.
            Log.w(EXIT_TAG, "Could not read historical process-exit diagnostics.", error)
        }
    }

    private fun readBoundedTrace(exit: ApplicationExitInfo): String? {
        return try {
            val stream = exit.traceInputStream ?: return null
            stream.use { input ->
                val output = ByteArrayOutputStream(4 * 1024)
                val buffer = ByteArray(4 * 1024)
                var remaining = MAX_TRACE_BYTES
                while (remaining > 0) {
                    val count = input.read(buffer, 0, minOf(buffer.size, remaining))
                    if (count <= 0) break
                    output.write(buffer, 0, count)
                    remaining -= count
                }
                output.toString(Charsets.UTF_8.name())
            }
        } catch (error: Exception) {
            Log.w(EXIT_TAG, "Could not read a retained process-exit trace.", error)
            null
        }
    }

    private companion object {
        const val EXIT_TAG = "VerseWebProcessExit"
        const val MAX_EXIT_RECORDS = 8
        const val MAX_TRACE_BYTES = 24 * 1024
        const val MAX_DESCRIPTION_CHARS = 300
        const val TRACE_LOG_CHUNK_CHARS = 3_000
    }
}
