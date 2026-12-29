package com.johndev.verset

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CrashDiagnosticsInstrumentedTest {
    @Test
    fun sharedReportIncludesBreadcrumbAndBoundedProcessExitTrace() {
        // Use the instrumentation APK's private storage so this test never
        // writes synthetic process-exit records into the installed app's data.
        val context = InstrumentationRegistry.getInstrumentation().context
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

        val report = CrashDiagnostics.createShareReport(context).readText()

        assertTrue(report.contains("lastBreadcrumb=navigation-request:reader"))
        assertTrue(report.contains("reason=6 status=9"))
        assertTrue(report.contains("pssKb=123456 rssKb=234567"))
        assertTrue(report.contains("timestampMs=$timestampMs reason=6"))
        assertTrue(report.contains("example.Navigation.openReader"))
        assertTrue(report.contains("java.lang.IllegalStateException"))
        assertTrue(report.contains("NavGraph.kt:123"))
        assertTrue(!report.contains("private passage content"))
    }
}
