package com.johndev.verset.ui.navigation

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
import com.johndev.verset.data.CrossReferencePackPhase
import com.johndev.verset.data.Prefs
import com.johndev.verset.data.StudyBackupManager
import com.johndev.verset.repository.BibleRepository
import com.johndev.verset.repository.StudyRepository
import com.johndev.verset.ui.theme.VersetTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

        val studyDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val previousPackStatus = CrossReferenceLoadState.status.value
        try {
            // Do not let an optional full-graph integrity scan dominate this route
            // stress test. Restore the process-local status after the test.
            CrossReferenceLoadState.available(previousPackStatus.message, hasResolved = true)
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

            repeat(8) {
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
            }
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
