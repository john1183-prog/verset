package com.johndev.verset.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.johndev.verset.data.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StudyRepositoryTest {
    @Test
    fun notesBookmarksHighlightsCollectionsAndRelationshipsRoundTrip() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(database)
            val john316 = StudyTargetInput(
                targetKey = "kjv-native:John:3:16",
                targetType = "passage",
                referenceSnapshot = "John 3:16",
                textSnapshot = "For God so loved the world",
                editionId = "verset.edition.kjv-bundled",
                referenceSchemeId = "verset.reference.kjv-bundled-native",
                bookKey = "JHN",
                bookIndexSnapshot = 42,
                bookNameSnapshot = "John",
                chapterLabel = "3",
                startVerseLabel = "16"
            )
            val romans58 = StudyTargetInput(
                targetKey = "kjv-native:Romans:8:5",
                targetType = "passage",
                referenceSnapshot = "Romans 8:5",
                textSnapshot = "For they that are after the flesh..."
            )

            val noteId = repository.createNote(john316, title = "God's love", body = "Study the context.")
            assertEquals(1, repository.notesFlow().first().size)
            assertEquals(noteId, repository.notesFlow().first().single().noteId)

            repository.updateNote(noteId, "God's love in context", "Read the whole chapter.")
            assertEquals("Read the whole chapter.", repository.notesFlow().first().single().body)

            val bookmarkId = repository.addBookmark(john316, "Return here")
            assertEquals(bookmarkId, repository.addBookmark(john316, "Duplicate should not be created"))
            assertEquals(1, repository.bookmarksFlow().first().size)

            val highlightId = repository.addHighlight(
                john316,
                selectedText = "so loved the world",
                startOffset = 8,
                endOffset = 26,
                colorHex = "#fff176"
            )
            assertEquals(1, repository.highlightsFlow().first().size)
            assertEquals("#FFF176", repository.highlightsFlow().first().single().colorHex)

            val collectionId = repository.createCollection("Promises", "Passages to revisit")
            assertEquals(collectionId, repository.createCollection(" promises "))
            repository.addToCollection(collectionId, john316)
            repository.addToCollection(collectionId, romans58)
            repository.addToCollection(collectionId, john316)
            assertEquals(2, repository.collectionItemsFlow(collectionId).first().size)
            assertEquals(2, repository.collectionsFlow().first().single().itemCount)

            val relationshipId = repository.relate(john316, romans58, "thematic link", "Compare the context.")
            assertEquals(relationshipId, repository.relate(john316, romans58, "thematic link"))
            assertEquals(1, repository.personalRelationshipsFlow().first().size)

            repository.removeFromCollection(collectionId, romans58.targetKey)
            assertEquals(listOf("John 3:16"), repository.collectionItemsFlow(collectionId).first().map { it.referenceSnapshot })

            repository.removeBookmark(john316.targetKey)
            repository.removeHighlight(highlightId)
            repository.removeRelationship(relationshipId)
            assertTrue(repository.bookmarksFlow().first().isEmpty())
            assertTrue(repository.highlightsFlow().first().isEmpty())
            assertTrue(repository.personalRelationshipsFlow().first().isEmpty())

            // Deleting a note must not delete the target or other personal records.
            repository.deleteNote(noteId)
            assertTrue(repository.notesFlow().first().isEmpty())
            assertEquals(1, repository.collectionItemsFlow(collectionId).first().size)
            assertNotEquals(-1L, database.studyTargetDao().byKey(john316.targetKey)?.id ?: -1L)
        } finally {
            database.close()
        }
    }

    @Test
    fun invalidHighlightsAndEmptyNotesAreRejected() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(database)
            val target = StudyTargetInput("test:1", "passage", "Test 1:1", "Sample text")

            val emptyNoteRejected = runCatching {
                repository.createNote(target, body = " ")
            }.isFailure
            assertTrue(emptyNoteRejected)

            val invalidRangeRejected = runCatching {
                repository.addHighlight(target, "Sample", 8, 3)
            }.isFailure
            assertTrue(invalidRangeRejected)

            val mismatchedOffsetsRejected = runCatching {
                repository.addHighlight(target, "Sample", 0, null)
            }.isFailure
            assertTrue(mismatchedOffsetsRejected)

            val invalidColorRejected = runCatching {
                repository.addHighlight(target, "Sample", colorHex = "yellow")
            }.isFailure
            assertTrue(invalidColorRejected)

            val outOfBoundsRejected = runCatching {
                repository.addHighlight(target, "Sample", 0, 99)
            }.isFailure
            assertTrue(outOfBoundsRejected)

            val mismatchedSelectionRejected = runCatching {
                repository.addHighlight(target, "Other", 0, 6)
            }.isFailure
            assertTrue(mismatchedSelectionRejected)

            assertFalse(repository.notesFlow().first().isNotEmpty())
            assertFalse(repository.highlightsFlow().first().isNotEmpty())
        } finally {
            database.close()
        }
    }
}
