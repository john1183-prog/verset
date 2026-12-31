package com.johndev.verset

import android.os.SystemClock
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

/**
 * Content-free startup timing markers. Measurements use monotonic elapsed time
 * and are emitted only to local Logcat; no user data or network reporting.
 */
object StartupDiagnostics {
    private const val TAG = "VerseWebStartup"
    @Volatile private var processStartMs: Long = 0L
    @Volatile private var activityStartMs: Long = 0L
    private val once = ConcurrentHashMap.newKeySet<String>()

    fun beginProcess() {
        processStartMs = SystemClock.elapsedRealtime()
        once.clear()
        mark("process-start")
    }

    fun mark(stage: String) {
        val start = processStartMs
        if (start == 0L) return
        Log.i(TAG, "stage=$stage elapsedMs=${SystemClock.elapsedRealtime() - start}")
    }

    fun beginActivity() {
        activityStartMs = SystemClock.elapsedRealtime()
        markOnce("activity-onCreate")
    }

    fun markActivityOnce(stage: String) {
        if (!once.add("activity:$stage")) return
        val now = SystemClock.elapsedRealtime()
        val activityStart = activityStartMs
        val processStart = processStartMs
        if (activityStart == 0L || processStart == 0L) return
        Log.i(
            TAG,
            "stage=$stage activityElapsedMs=${now - activityStart} " +
                "processElapsedMs=${now - processStart}"
        )
    }

    fun markOnce(stage: String) {
        if (once.add(stage)) mark(stage)
    }

    fun startSpan(): Long = SystemClock.elapsedRealtime()

    fun endSpan(stage: String, startedAtMs: Long) {
        Log.i(TAG, "phase=$stage durationMs=${SystemClock.elapsedRealtime() - startedAtMs}")
    }
}
