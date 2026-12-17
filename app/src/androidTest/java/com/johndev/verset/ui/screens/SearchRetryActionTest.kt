package com.johndev.verset.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SearchRetryActionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun searchFailureExposesRetryAction() {
        var retryCount = 0

        composeRule.setContent {
            MaterialTheme {
                SearchFailureMessage(
                    message = "The search index is temporarily unavailable.",
                    onRetry = { retryCount++ }
                )
            }
        }

        composeRule.onNodeWithText("The search index is temporarily unavailable.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Retry search")
            .assertIsDisplayed()
            .performClick()

        assertEquals(1, retryCount)
    }
}
