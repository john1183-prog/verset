package com.johndev.verset

import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CrashDiagnosticsInstrumentedTest {
    @Test
    fun sharedReportIncludesBreadcrumbAndBoundedProcessExitTrace() {
        // Exercise the same app-private files/cache directories and FileProvider
        // storage contract used by the Settings export in production.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        CrashDiagnostics.recordBreadcrumb(context, "navigation-request:reader")
        val syntheticFailure = IllegalStateException("private passage content")
        syntheticFailure.stackTrace = arrayOf(
            StackTraceElement("example.Navigation", "openReader", "NavGraph.kt", 123)
        )
        CrashDiagnostics.captureUncaughtException(context, "main", syntheticFailure)
        val timestampMs = System.currentTimeMillis()
        CrashDiagnostics.recordPreviousProcessExit(
            context = context,
            reason = 6,
            status = 9,
            importance = 100,
            pssKb = 123456L,
            rssKb = 234567L,
            timestampMs = timestampMs,
            trace = "main thread trace: example.Navigation.openReader"
        )
        // Insert an older record after the newer one. The exported history must
        // still be chronological so its "newest last" label remains truthful.
        val olderTimestampMs = timestampMs - 1L
        CrashDiagnostics.recordPreviousProcessExit(
            context = context,
            reason = 1,
            status = 0,
            importance = 100,
            pssKb = 1000L,
            rssKb = 2000L,
            timestampMs = olderTimestampMs
        )

        val reportFile = CrashDiagnostics.createShareReport(context)
        val reportUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            reportFile
        )
        assertTrue(reportUri.scheme == "content")
        assertTrue(reportUri.authority == "${context.packageName}.fileprovider")
        val report = context.contentResolver.openInputStream(reportUri)!!.bufferedReader().use { it.readText() }

        assertTrue(report.contains("lastBreadcrumb=navigation-request:reader"))
        assertTrue(report.contains("reason=6 status=9"))
        assertTrue(report.contains("pssKb=123456 rssKb=234567"))
        assertTrue(report.contains("timestampMs=$timestampMs reason=6"))
        assertTrue(report.contains("timestampMs=$olderTimestampMs reason=1"))
        assertTrue(report.indexOf("timestampMs=$olderTimestampMs") < report.indexOf("timestampMs=$timestampMs"))
        assertTrue(report.contains("example.Navigation.openReader"))
        assertTrue(report.contains("java.lang.IllegalStateException"))
        assertTrue(report.contains("NavGraph.kt:123"))
        assertTrue(!report.contains("private passage content"))

        // A later OS exit without a trace must not leave the older trace looking
        // like evidence for the latest exit.
        CrashDiagnostics.recordPreviousProcessExit(
            context = context,
            reason = 1,
            status = 0,
            importance = 100,
            pssKb = 3000L,
            rssKb = 4000L,
            timestampMs = timestampMs + 1L
        )
        val latestReport = CrashDiagnostics.createShareReport(context).readText()
        assertTrue(latestReport.contains("timestampMs=${timestampMs + 1L} reason=1"))
        assertTrue(
            latestReport.contains(
                "Most recent retained process-exit trace:\nNo ANR or crash trace retained."
            )
        )
    }
}
