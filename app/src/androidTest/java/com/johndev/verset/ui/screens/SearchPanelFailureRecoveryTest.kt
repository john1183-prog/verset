package com.johndev.verset.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.johndev.verset.data.BookMeta
import com.johndev.verset.data.Verse
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class SearchPanelFailureRecoveryTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun shortBookSuggestionsWrapInsteadOfClippingOnNarrowScreens() {
        val books = listOf(
            BookMeta(0, "Joshua", "OT", 24),
            BookMeta(1, "Job", "OT", 42),
            BookMeta(2, "Joel", "OT", 3),
            BookMeta(3, "Jonah", "OT", 4),
            BookMeta(4, "John", "NT", 21)
        )

        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.width(320.dp).height(600.dp)) {
                    SearchPanel(
                        query = "jo",
                        books = books,
                        searchResults = emptyList(),
                        referenceMatch = null,
                        onNavigate = { _, _, _ -> }
                    )
                }
            }
        }

        listOf("Joshua", "Job", "Joel", "Jonah", "John").forEach { name ->
            composeRule.onNodeWithText(name).assertIsDisplayed()
        }
    }

    @Test
    fun uppercaseBookSearchIsIndependentOfDefaultLocale() {
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            composeRule.setContent {
                MaterialTheme {
                    SearchPanel(
                        query = "PHI",
                        books = listOf(BookMeta(50, "Philippians", "NT", 4)),
                        searchResults = emptyList(),
                        referenceMatch = null,
                        onNavigate = { _, _, _ -> }
                    )
                }
            }
            composeRule.onNodeWithText("Philippians").assertIsDisplayed()
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun bookChapterPickerNavigatesWithoutLoadingChapterRowsFirst() {
        var openedPassage: Triple<Int, Int, Int?>? = null

        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.width(320.dp).height(600.dp)) {
                    SearchPanel(
                        query = "",
                        books = listOf(BookMeta(0, "Genesis", "OT", 2)),
                        searchResults = emptyList(),
                        referenceMatch = null,
                        onNavigate = { book, chapter, verse ->
                            openedPassage = Triple(book, chapter, verse)
                        }
                    )
                }
            }
        }

        composeRule.onNodeWithText("Genesis").performClick()
        composeRule.onNodeWithText("Select a chapter").assertIsDisplayed()
        composeRule.onNodeWithText("1").performClick()
        assertEquals(Triple(0, 1, null), openedPassage)
    }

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
    fun invalidTypedVerseReferenceIsRejectedAgainstInstalledChapter() {
        var navigated = false
        val books = listOf(BookMeta(42, "John", "NT", 21))
        val match = requireNotNull(parseReference("John 3:99", books))

        composeRule.setContent {
            MaterialTheme {
                SearchPanel(
                    query = "John 3:99",
                    books = books,
                    searchResults = emptyList(),
                    referenceMatch = match,
                    onNavigate = { _, _, _ -> navigated = true },
                    loadVerses = { book, chapter ->
                        listOf(
                            Verse(
                                id = 1L,
                                bookIndex = book,
                                book = "John",
                                chapter = chapter,
                                verse = 16,
                                text = "For God so loved the world"
                            )
                        )
                    }
                )
            }
        }

        composeRule.onNodeWithText("Go to John 3:99").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "John 3 has no verse 99 in the installed edition."
        ).assertIsDisplayed()
        assertEquals(false, navigated)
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
