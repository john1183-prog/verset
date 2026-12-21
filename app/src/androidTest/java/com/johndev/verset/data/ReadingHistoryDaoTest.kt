package com.johndev.verset.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.johndev.verset.repository.BibleRepository
import com.johndev.verset.repository.StudyRepository
import com.johndev.verset.repository.StudyTargetInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReadingHistoryDaoTest {
    @Test
    fun recentHistoryReturnsOnlyTheLatestChapterPerBook() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            suspend fun target(
                key: String,
                reference: String,
                bookIndex: Int,
                bookName: String,
                chapter: Int
            ): Long {
                val now = System.currentTimeMillis()
                return database.studyTargetDao().insert(
                    StudyTargetEntity(
                        targetKey = key,
                        targetType = "chapter",
                        referenceSnapshot = reference,
                        bookIndexSnapshot = bookIndex,
                        bookNameSnapshot = bookName,
                        chapterLabel = chapter.toString(),
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }

            val genesisOne = target("history:genesis:1", "Genesis 1", 0, "Genesis", 1)
            val johnFive = target("history:john:5", "John 5", 42, "John", 5)
            val genesisTwo = target("history:genesis:2", "Genesis 2", 0, "Genesis", 2)

            database.historyDao().insertEvent(
                ReadingEventEntity(
                    targetId = genesisOne,
                    bookIndexSnapshot = 0,
                    bookNameSnapshot = "Genesis",
                    chapterLabel = "1",
                    openedAt = 1_000L
                )
            )
            database.historyDao().insertEvent(
                ReadingEventEntity(
                    targetId = johnFive,
                    bookIndexSnapshot = 42,
                    bookNameSnapshot = "John",
                    chapterLabel = "5",
                    openedAt = 2_000L
                )
            )
            database.historyDao().insertEvent(
                ReadingEventEntity(
                    targetId = genesisTwo,
                    bookIndexSnapshot = 0,
                    bookNameSnapshot = "Genesis",
                    chapterLabel = "2",
                    openedAt = 3_000L
                )
            )

            val recent = database.historyDao().recentFlow().first()
            assertEquals("One latest row per book", 2, recent.size)
            assertEquals("Most recently visited book is first", "Genesis", recent[0].book)
            assertEquals("Genesis should show its latest chapter", 2, recent[0].chapter)
            assertEquals("Second most recently visited book follows", "John", recent[1].book)
            assertEquals(5, recent[1].chapter)

            val studyRepository = StudyRepository(database)
            studyRepository.addBookmark(
                StudyTargetInput(
                    targetKey = "history:john:5",
                    targetType = "chapter",
                    referenceSnapshot = "John 5"
                )
            )
            BibleRepository(database).clearHistory()

            assertTrue("Clearing history should remove all history rows", database.historyDao().recentFlow().first().isEmpty())
            assertNull(
                "Unreferenced chapter targets created only for history should be reclaimed",
                database.studyTargetDao().byKey("history:genesis:1")
            )
            assertNull(
                "Latest history-only target should also be reclaimed",
                database.studyTargetDao().byKey("history:genesis:2")
            )
            assertNotNull(
                "A chapter target still referenced by a bookmark must survive history clearing",
                database.studyTargetDao().byKey("history:john:5")
            )
            assertEquals(1, studyRepository.bookmarksFlow().first().size)
        } finally {
            database.close()
        }
    }
}
