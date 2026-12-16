package com.johndev.verset.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CrossReferenceNavigationActionsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun sourceAndLinkedActionsOpenTheirOwnPassageReferences() {
        val opened = mutableListOf<Triple<Int, Int, Int?>>()

        composeRule.setContent {
            MaterialTheme {
                CrossReferenceNavigationActions(
                    sourceBookIndex = 42,
                    sourceChapter = 3,
                    sourceVerse = 16,
                    targetBookIndex = 0,
                    targetChapter = 1,
                    targetVerse = 1,
                    onOpenPassage = { book, chapter, verse ->
                        opened += Triple(book, chapter, verse)
                    }
                )
            }
        }

        composeRule.onNodeWithText("Open source passage").assertExists().performClick()
        composeRule.onNodeWithText("Open linked passage").assertExists().performClick()

        composeRule.runOnIdle {
            assertEquals(
                listOf(Triple(42, 3, 16), Triple(0, 1, 1)),
                opened
            )
        }
    }
}
