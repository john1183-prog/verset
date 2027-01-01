package com.johndev.verset.ui.navigation

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.johndev.verset.MainActivity
import com.johndev.verset.data.Prefs
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityRecreationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun selectedNavigationDestinationSurvivesActivityRecreation() {
        // The rule launches MainActivity before the test body. Complete onboarding
        // through its persisted preference, then recreate so the real app content
        // is composed rather than the onboarding screen.
        Prefs(composeRule.activity).onboardingComplete = true
        composeRule.runOnUiThread {
            composeRule.activity.recreate()
        }

        composeRule.waitUntil(30_000) {
            composeRule.onAllNodesWithTag("navigation-tab-my_study")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("navigation-tab-my_study").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("navigation-tab-my_study").assertIsSelected()

        // This is a real Activity recreation, not Compose's in-memory
        // StateRestorationTester emulation.
        composeRule.runOnUiThread {
            composeRule.activity.recreate()
        }
        composeRule.waitUntil(30_000) {
            composeRule.onAllNodesWithTag("navigation-tab-my_study")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("navigation-tab-my_study").assertIsSelected()
    }
}
