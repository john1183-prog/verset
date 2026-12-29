package com.johndev.verset

import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Bounded, local-only crash diagnostics. Reports deliberately omit exception
 * messages and application content; only exception classes, stack frames,
 * process-exit metadata, and fixed navigation breadcrumbs are retained.
 */
object CrashDiagnostics {
    private const val PREFS_NAME = "verset_diagnostics"
    private const val LAST_BREADCRUMB_KEY = "last_breadcrumb"
    private const val MAX_CAUSES = 5
    private const val MAX_STACK_FRAMES = 48
    private const val MAX_EXIT_RECORDS = 8
    private const val MAX_EXIT_TRACE_CHARS = 24 * 1024

    @Volatile
    private var installed = false

    @Volatile
    private var currentBreadcrumb = ""

    private fun applicationContext(context: Context): Context = context.applicationContext ?: context

    fun install(context: Context) {
        synchronized(this) {
            if (installed) return
            val appContext = applicationContext(context)
            currentBreadcrumb = try {
                appContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(LAST_BREADCRUMB_KEY, "application-created") ?: "application-created"
            } catch (_: Exception) {
                "application-created"
            }
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
                try {
                    captureUncaughtException(appContext, thread.name, failure)
                } catch (_: Throwable) {
                    // Diagnostics must never replace or suppress the original crash.
                }
                if (previousHandler != null) {
                    previousHandler.uncaughtException(thread, failure)
                } else {
                    Process.killProcess(Process.myPid())
                    kotlin.system.exitProcess(10)
                }
            }
            installed = true
        }
    }

    fun recordBreadcrumb(context: Context, event: String, persist: Boolean = true) {
        val safeEvent = event
            .filter { it.isLetterOrDigit() || it == '.' || it == '_' || it == ':' || it == '-' }
            .take(80)
            .ifBlank { "unknown" }
        currentBreadcrumb = safeEvent
        if (!persist) return
        try {
            applicationContext(context)
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(LAST_BREADCRUMB_KEY, safeEvent)
                .apply()
        } catch (_: Exception) {
            // The in-memory breadcrumb still helps if this process crashes.
        }
    }

    fun recordPreviousProcessExit(
        context: Context,
        reason: Int,
        status: Int,
        importance: Int,
        pssKb: Long,
        rssKb: Long,
        timestampMs: Long,
        trace: String? = null
    ) {
        try {
            val directory = File(context.filesDir, "diagnostics")
            if (!directory.exists() && !directory.mkdirs()) return
            val file = File(directory, "previous-exits.txt")
            val lastBreadcrumb = applicationContext(context)
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(LAST_BREADCRUMB_KEY, "unavailable") ?: "unavailable"
            val record = "timestampMs=$timestampMs reason=$reason status=$status " +
                "importance=$importance pssKb=$pssKb rssKb=$rssKb lastBreadcrumb=$lastBreadcrumb"
            val existing = if (file.isFile) file.readLines().takeLast(MAX_EXIT_RECORDS) else emptyList()
            if (existing.any { it.contains("timestampMs=$timestampMs") }) return
            val retained = (existing + record)
                .distinct()
                .sortedBy { line ->
                    line.substringAfter("timestampMs=", "").substringBefore(' ').toLongOrNull()
                        ?: Long.MIN_VALUE
                }
                .takeLast(MAX_EXIT_RECORDS)
            file.writeText(retained.joinToString(separator = "\n", postfix = "\n"))
            val traceFile = File(directory, "previous-exit-trace.txt")
            val previousTraceTimestamp = if (traceFile.isFile) {
                traceFile.readLines().firstOrNull()
                    ?.substringAfter("timestampMs=", "")
                    ?.substringBefore(' ')
                    ?.toLongOrNull() ?: Long.MIN_VALUE
            } else {
                Long.MIN_VALUE
            }
            // Exit records are returned newest-first by Android. Older records
            // must not overwrite (or erase) the trace belonging to a newer exit.
            // A newer exit without a trace must clear stale trace data.
            if (timestampMs >= previousTraceTimestamp) {
                if (!trace.isNullOrBlank()) {
                    traceFile.writeText(
                        "timestampMs=$timestampMs reason=$reason\n" +
                            trace.take(MAX_EXIT_TRACE_CHARS),
                        Charsets.UTF_8
                    )
                } else {
                    traceFile.delete()
                }
            }
        } catch (_: Exception) {
            // A failed diagnostic write must not interfere with app startup.
        }
    }

    fun createShareReport(context: Context): File {
        val appContext = applicationContext(context)
        val preferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastBreadcrumb = currentBreadcrumb.ifBlank {
            preferences.getString(LAST_BREADCRUMB_KEY, "unavailable") ?: "unavailable"
        }
        val privateDirectory = File(appContext.filesDir, "diagnostics")
        val crashFile = File(privateDirectory, "last-crash.txt")
        val exitsFile = File(privateDirectory, "previous-exits.txt")
        val exitTraceFile = File(privateDirectory, "previous-exit-trace.txt")
        val shareDirectory = File(appContext.cacheDir, "diagnostics")
        if (!shareDirectory.exists() && !shareDirectory.mkdirs()) {
            throw IllegalStateException("Could not create diagnostic export directory.")
        }
        val report = File(shareDirectory, "verseweb-diagnostics.txt")
        report.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.appendLine("VerseWeb local diagnostic report")
            writer.appendLine("androidSdk=${Build.VERSION.SDK_INT}")
            writer.appendLine("lastBreadcrumb=$lastBreadcrumb")
            writer.appendLine()
            writer.appendLine("Previous process exits (newest last):")
            if (exitsFile.isFile) {
                writer.append(exitsFile.readText())
            } else {
                writer.appendLine("No previous process-exit records captured.")
            }
            writer.appendLine()
            writer.appendLine("Most recent retained process-exit trace:")
            if (exitTraceFile.isFile) {
                writer.append(exitTraceFile.readText())
            } else {
                writer.appendLine("No ANR or crash trace retained.")
            }
            writer.appendLine()
            writer.appendLine("Last uncaught exception:")
            if (crashFile.isFile) {
                writer.append(crashFile.readText())
            } else {
                writer.appendLine("No uncaught exception captured by this app version.")
            }
        }
        return report
    }

    internal fun formatThrowable(
        threadName: String,
        breadcrumb: String,
        failure: Throwable,
        timestampMs: Long
    ): String {
        val output = StringBuilder()
        output.appendLine("timestampMs=$timestampMs")
        output.appendLine("thread=$threadName")
        output.appendLine("lastBreadcrumb=$breadcrumb")

        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        var current: Throwable? = failure
        var causeIndex = 0
        while (current != null && seen.add(current) && causeIndex < MAX_CAUSES) {
            output.appendLine("exception[$causeIndex]=${current.javaClass.name}")
            current.stackTrace.take(MAX_STACK_FRAMES).forEach { frame ->
                output.append(" at ")
                    .append(frame.className)
                    .append('.')
                    .append(frame.methodName)
                frame.fileName?.let { fileName ->
                    output.append('(').append(fileName)
                    if (frame.lineNumber >= 0) output.append(':').append(frame.lineNumber)
                    output.append(')')
                }
                output.appendLine()
            }
            current = current.cause
            causeIndex++
        }
        return output.toString()
    }

    internal fun captureUncaughtException(context: Context, threadName: String, failure: Throwable) {
        writeCrashReport(applicationContext(context), threadName, failure)
    }

    private fun writeCrashReport(context: Context, threadName: String, failure: Throwable) {
        val directory = File(context.filesDir, "diagnostics")
        if (!directory.exists() && !directory.mkdirs()) return
        val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val breadcrumb = currentBreadcrumb.ifBlank {
            preferences.getString(LAST_BREADCRUMB_KEY, "unavailable") ?: "unavailable"
        }
        val temporary = File(directory, "last-crash.tmp")
        val destination = File(directory, "last-crash.txt")
        temporary.writeText(
            formatThrowable(threadName, breadcrumb, failure, System.currentTimeMillis()),
            Charsets.UTF_8
        )
        if (!temporary.renameTo(destination)) {
            destination.delete()
            if (!temporary.renameTo(destination)) temporary.delete()
        }
    }
}
