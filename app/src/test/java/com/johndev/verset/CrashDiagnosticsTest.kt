package com.johndev.verset

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashDiagnosticsTest {
    @Test
    fun reportIncludesExceptionTypeAndNavigationBreadcrumbButOmitsMessage() {
        val failure = IllegalStateException("private passage text")
        failure.stackTrace = arrayOf(
            StackTraceElement("example.Navigation", "openReader", "NavGraph.kt", 123)
        )

        val report = CrashDiagnostics.formatThrowable(
            threadName = "main",
            breadcrumb = "navigation-request:reader",
            failure = failure,
            timestampMs = 1234L
        )

        assertTrue(report.contains("thread=main"))
        assertTrue(report.contains("lastBreadcrumb=navigation-request:reader"))
        assertTrue(report.contains("java.lang.IllegalStateException"))
        assertTrue(report.contains("example.Navigation.openReader(NavGraph.kt:123)"))
        assertFalse(report.contains("private passage text"))
    }

    @Test
    fun reportIncludesCauseTypeWithoutExceptionMessages() {
        val cause = IllegalArgumentException("sensitive detail")
        val failure = IllegalStateException("outer detail", cause)

        val report = CrashDiagnostics.formatThrowable(
            threadName = "worker",
            breadcrumb = "destination:explore",
            failure = failure,
            timestampMs = 5678L
        )

        assertTrue(report.contains("java.lang.IllegalStateException"))
        assertTrue(report.contains("java.lang.IllegalArgumentException"))
        assertFalse(report.contains("sensitive detail"))
        assertFalse(report.contains("outer detail"))
    }
}
