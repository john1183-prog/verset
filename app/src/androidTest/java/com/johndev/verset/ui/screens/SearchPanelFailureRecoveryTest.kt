package com.johndev.verset.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.johndev.verset.data.BookMeta
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchPanelFailureRecoveryTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun failedChapterLoadClearsBusyStateAndAllowsRetry() {
        var attempts = 0

        composeRule.setContent {
            MaterialTheme {
                SearchPanel(
                    query = "",
                    books = listOf(
                        BookMeta(
                            bookIndex = 0,
                            name = "Genesis",
                            testament = "OT",
                            chapterCount = 2
                        )
                    ),
                    searchResults = emptyList(),
                    referenceMatch = null,
                    onNavigate = { _, _, _ -> },
                    loadVerses = { _, _ ->
                        attempts += 1
                        throw IllegalStateException("Simulated database read failure")
                    }
                )
            }
        }

        composeRule.onNodeWithText("Genesis").performClick()
        composeRule.onNodeWithText("1").performClick()
        composeRule.waitForIdle()
        assertEquals(1, attempts)
        composeRule.onNodeWithText("Couldn't load Genesis 1. Try again.").assertIsDisplayed()

        // The first failure must not leave the chapter grid disabled.
        composeRule.onNodeWithText("1").performClick()
        composeRule.waitForIdle()
        assertEquals(2, attempts)
    }
}
