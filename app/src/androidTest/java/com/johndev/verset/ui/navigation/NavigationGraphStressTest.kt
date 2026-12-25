package com.johndev.verset.ui.navigation

import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.johndev.verset.VersetApp
import com.johndev.verset.data.AppDatabase
import com.johndev.verset.data.BibleLoadState
import com.johndev.verset.data.CrossReferenceLoadState
import com.johndev.verset.data.CrossReferenceLoader
import com.johndev.verset.data.CrossReferencePackPhase
import com.johndev.verset.data.Prefs
import com.johndev.verset.data.StudyBackupManager
import com.johndev.verset.repository.BibleRepository
import com.johndev.verset.repository.StudyRepository
import com.johndev.verset.ui.theme.VersetTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationGraphStressTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun allTabsAndSecondaryRoutesSurviveRepeatedSwitching() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as VersetApp
        withTimeout(180_000) {
            BibleLoadState.isLoading.first { isLoading -> !isLoading }
        }
        assertEquals("Bundled Scripture must be available for navigation testing", null, BibleLoadState.errorMessage.value)

        // Wait for process-start verification, then ensure this test has a real
        // installed graph to re-verify. The test fixture is pinned and hash-checked
        // by the same importer used in production.
        withTimeout(180_000) {
            CrossReferenceLoadState.status.first { status -> status.hasResolved }
        }
        val resourceId = "org.verseweb.crossreferences.kjv"
        val expectedReleaseId = "$resourceId@1235f5c2"
        val activeRelease = app.db.resourceDao().activeRelease(resourceId)
        if (activeRelease?.releaseId != expectedReleaseId || !activeRelease.isVerified) {
            val fixture = File(context.cacheDir, "crossreferences-navigation-fixture.tsv")
            try {
                InstrumentationRegistry.getInstrumentation().context.assets
                    .open("kjv_crossreferences.tsv").use { input ->
                        fixture.outputStream().buffered().use { output -> input.copyTo(output) }
                    }
                CrossReferenceLoader.installFromFile(context, app.db, fixture)
            } finally {
                fixture.delete()
            }
        }
        assertEquals(expectedReleaseId, app.db.resourceDao().activeRelease(resourceId)?.releaseId)

        val studyDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val previousPackStatus = CrossReferenceLoadState.status.value
        try {
            // Re-run the actual full persisted-content and provenance verification
            // while Compose navigation is exercised. This closes the old test gap:
            // the previous stress test explicitly suppressed the expensive scan.
            CrossReferenceLoadState.available(
                "Navigation stress test is starting a full graph verification.",
                hasResolved = false
            )
            CrossReferenceLoader.refreshInBackground(context, app.db)
            withTimeout(5_000) {
                CrossReferenceLoadState.status.first { status ->
                    status.phase == CrossReferencePackPhase.VERIFYING
                }
            }
            val verificationStartedAt = SystemClock.elapsedRealtime()
            val repository = BibleRepository(app.db)
            val studyRepository = StudyRepository(studyDatabase)
            val prefs = Prefs(context)

            composeRule.setContent {
                VersetTheme {
                    VersetNavGraph(
                        repository = repository,
                        studyRepository = studyRepository,
                        prefs = prefs,
                        backupManager = StudyBackupManager(studyDatabase),
                        onDarkModeChange = { _, _ -> }
                    )
                }
            }
            composeRule.waitForIdle()

            val navigationCycleTimingsMs = ArrayList<Long>(24)
            repeat(24) { cycle ->
                val cycleStartedAt = SystemClock.elapsedRealtime()
                composeRule.onNodeWithTag("navigation-tab-explore").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag("navigation-tab-explore").assertIsSelected()

                composeRule.onNodeWithTag("navigation-tab-reader").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag("navigation-tab-reader").assertIsSelected()

                composeRule.onNodeWithTag("navigation-tab-library").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag("navigation-tab-library").assertIsSelected()

                composeRule.onNodeWithTag("navigation-tab-my_study").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag("navigation-tab-my_study").assertIsSelected()

                composeRule.onNodeWithContentDescription("Search Scripture").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithContentDescription("Back").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag("navigation-tab-my_study").assertIsSelected()

                composeRule.onNodeWithContentDescription("Settings").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithContentDescription("Back").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag("navigation-tab-my_study").assertIsSelected()
                assertEquals(
                    "The full graph scan must remain active throughout navigation cycle ${cycle + 1}",
                    CrossReferencePackPhase.VERIFYING,
                    CrossReferenceLoadState.status.value.phase
                )
                navigationCycleTimingsMs += SystemClock.elapsedRealtime() - cycleStartedAt
            }
            val navigationElapsedMs = SystemClock.elapsedRealtime() - verificationStartedAt
            val sortedCycleTimingsMs = navigationCycleTimingsMs.sorted()
            val medianCycleMs = (
                sortedCycleTimingsMs[sortedCycleTimingsMs.size / 2 - 1] +
                    sortedCycleTimingsMs[sortedCycleTimingsMs.size / 2]
                ) / 2
            val p95CycleMs = sortedCycleTimingsMs[
                (sortedCycleTimingsMs.size * 95 + 99) / 100 - 1
            ]
            val maxCycleMs = sortedCycleTimingsMs.last()
            Log.i(
                "NavigationGraphStressTest",
                "Cycle timing across 24 cycles: median=${medianCycleMs}ms, p95=${p95CycleMs}ms, max=${maxCycleMs}ms."
            )
            assertEquals(
                "Verification should remain active after the route stress sequence",
                CrossReferencePackPhase.VERIFYING,
                CrossReferenceLoadState.status.value.phase
            )
            Log.i(
                "NavigationGraphStressTest",
                "Completed 24 tab/secondary-route cycles in ${navigationElapsedMs}ms while full graph verification remained active."
            )
            withTimeout(180_000) {
                CrossReferenceLoadState.status.first { status -> status.hasResolved }
            }
            assertEquals(
                "The concurrent full graph verification must complete successfully",
                CrossReferencePackPhase.INSTALLED,
                CrossReferenceLoadState.status.value.phase
            )
        } finally {
            when (previousPackStatus.phase) {
                CrossReferencePackPhase.INSTALLED ->
                    CrossReferenceLoadState.installed(previousPackStatus.totalRows)
                CrossReferencePackPhase.FAILED ->
                    CrossReferenceLoadState.failed(previousPackStatus.message ?: "Previous verification failed.")
                else ->
                    CrossReferenceLoadState.available(
                        previousPackStatus.message,
                        hasResolved = previousPackStatus.hasResolved
                    )
            }
            studyDatabase.close()
        }
    }
}
