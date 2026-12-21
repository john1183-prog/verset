package com.johndev.verset.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnboardingScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun onboardingSupportsNextBackSkipAndCompletion() {
        var finished = false
        composeRule.setContent {
            MaterialTheme {
                OnboardingScreen(onFinish = { finished = true })
            }
        }

        composeRule.onNodeWithText("Page 1 of 3").assertIsDisplayed()
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Page 2 of 3").assertExists()
        composeRule.onNodeWithText("Back").performClick()
        composeRule.onNodeWithText("Page 1 of 3").assertExists()
        composeRule.onNodeWithText("Skip").performClick()
        assertTrue("Skip should finish onboarding", finished)

        finished = false
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Page 3 of 3").assertExists()
        composeRule.onNodeWithText("Get started").performClick()
        assertTrue("Get started should finish onboarding", finished)
    }

    @Test
    fun onboardingExplainsCurrentStudyAndSharingActions() {
        composeRule.setContent {
            MaterialTheme {
                OnboardingScreen(onFinish = {})
            }
        }

        composeRule.onNodeWithText(
            "Choose a book and chapter from the reader controls. Use Scripture search to find a passage by its words or reference, such as John 3:16. Previous and Next move naturally across chapter and book boundaries."
        ).assertExists()
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText(
            "Long-press a verse and choose Tag / classify… to file it under one or more tags. Add notes and bookmarks independently, and group passages into collections. Find your saved work in My Study."
        ).assertExists()
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText(
            "Long-press a verse and choose Share as text or Share as image. When automatic filing is enabled in Settings, shared verses are also filed under a Shared tag. Export saved verse lists as image cards or PDFs from My Study."
        ).assertExists()
    }
}
