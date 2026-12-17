package com.johndev.verset.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.johndev.verset.data.BookMeta
import com.johndev.verset.data.Verse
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
        var openedPassage: Triple<Int, Int, Int?>? = null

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
                    onNavigate = { book, chapter, verse ->
                        openedPassage = Triple(book, chapter, verse)
                    },
                    loadVerses = { book, chapter ->
                        attempts += 1
                        if (attempts == 1) {
                            throw IllegalStateException("Simulated database read failure")
                        }
                        listOf(
                            Verse(
                                id = 1L,
                                bookIndex = book,
                                book = "Genesis",
                                chapter = chapter,
                                verse = 1,
                                text = "In the beginning"
                            )
                        )
                    }
                )
            }
        }

        composeRule.onNodeWithText("Genesis").performClick()
        composeRule.onNodeWithText("1").performClick()
        composeRule.waitForIdle()
        assertEquals(1, attempts)
        composeRule.onNodeWithText("Couldn't load Genesis 1. Try again.").assertIsDisplayed()

        // A subsequent successful read must clear the error and restore verse navigation.
        composeRule.onNodeWithText("1").performClick()
        composeRule.waitForIdle()
        assertEquals(2, attempts)
        composeRule.onNodeWithText("Select a verse").assertIsDisplayed()
        composeRule.onNodeWithText("1").performClick()
        assertEquals(Triple(0, 1, 1), openedPassage)
    }
    @Test
    fun failedScriptureSearchExposesRetryAction() {
        var retryCount = 0

        composeRule.setContent {
            MaterialTheme {
                SearchPanel(
                    query = "beginning",
                    books = emptyList(),
                    searchResults = emptyList(),
                    referenceMatch = null,
                    onNavigate = { _, _, _ -> },
                    onRetrySearch = { retryCount++ },
                    searchError = "The local search index is unavailable."
                )
            }
        }

        composeRule.onNodeWithText("The local search index is unavailable.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Retry search")
            .assertIsDisplayed()
            .performClick()

        assertEquals(1, retryCount)
    }

}
