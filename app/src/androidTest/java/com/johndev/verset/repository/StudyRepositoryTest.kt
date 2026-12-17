package com.johndev.verset.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.johndev.verset.data.AppDatabase
import com.johndev.verset.data.DailyVerseSelection
import com.johndev.verset.data.Verse
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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
            assertEquals("John 3:16", repository.notesFlow().first().single().targetReferences)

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
            val otherCollectionId = repository.createCollection("Other")
            assertTrue(
                "Collection names must be unique regardless of letter case",
                runCatching {
                    repository.renameCollection(otherCollectionId, "pRoMiSeS", null)
                }.isFailure
            )
            repository.renameCollection(otherCollectionId, "Other Study", null)
            assertTrue(repository.addToCollection(collectionId, john316))
            assertTrue(repository.addToCollection(collectionId, romans58))
            assertFalse("Duplicate collection entries should be reported as unchanged", repository.addToCollection(collectionId, john316))
            assertEquals(2, repository.collectionItemsFlow(collectionId).first().size)
            assertEquals(2, repository.collectionsFlow().first().single { it.collectionId == collectionId }.itemCount)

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
    fun notesCanAttachToMultipleTargetsWithoutDuplicatingNoteRows() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(database)
            val first = StudyTargetInput("note-target:first", "passage", "John 3:16", "For God so loved")
            val second = StudyTargetInput("note-target:second", "passage", "Romans 5:8", "But God commendeth")

            val noteId = repository.createNote(first, title = "Grace", body = "Compare these passages.")
            repository.linkNoteToTarget(noteId, second)
            repository.linkNoteToTarget(noteId, second)

            val firstTargetId = requireNotNull(database.studyTargetDao().byKey(first.targetKey)).id
            assertEquals(
                "Legacy single-target note editing must not accidentally edit a note shared by several targets",
                null,
                database.studyNoteDao().latestForTarget(firstTargetId)
            )

            val notes = repository.notesFlow().first()
            assertEquals("A note linked to two targets must still appear once", 1, notes.count { it.noteId == noteId })
            assertEquals(2, notes.single().targetCount)
            assertEquals(2, repository.noteTargetsFlow(noteId).first().size)

            repository.unlinkNoteFromTarget(noteId, first.targetKey)
            assertEquals(1, repository.noteTargetsFlow(noteId).first().size)
            assertEquals("Romans 5:8", repository.notesFlow().first().single().targetReferences)

            repository.unlinkNoteFromTarget(noteId, second.targetKey)
            assertTrue("Unlinking the last target must not silently delete the user's note", repository.notesFlow().first().any { it.noteId == noteId && it.targetCount == 0 })
        } finally {
            database.close()
        }
    }

    @Test
    fun standaloneNotesAndStableTargetIdentityAreSupported() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(database)
            val noteId = repository.createNote(title = "General study", body = "A note not tied to one passage.")
            val view = repository.notesFlow().first().single()
            assertEquals(noteId, view.noteId)
            assertEquals(0, view.targetCount)
            assertTrue(repository.noteTargetsFlow(noteId).first().isEmpty())

            val original = StudyTargetInput(
                "identity:stable", "passage", "John 3:16",
                editionId = "edition-one",
                referenceSchemeId = "scheme-one"
            )
            repository.addBookmark(original)

            val partialTarget = StudyTargetInput(
                targetKey = "identity:enrichment",
                targetType = "passage",
                referenceSnapshot = "John 3:16"
            )
            repository.addBookmark(partialTarget)
            val enrichedTarget = partialTarget.copy(
                textSnapshot = "For God so loved the world",
                editionId = "edition-one",
                referenceSchemeId = "scheme-one",
                bookKey = "JHN",
                bookIndexSnapshot = 42,
                bookNameSnapshot = "John",
                chapterLabel = "3",
                startVerseLabel = "16"
            )
            repository.addBookmark(enrichedTarget)
            val persistedEnriched = requireNotNull(database.studyTargetDao().byKey(partialTarget.targetKey))
            assertEquals("A later richer reference should fill a missing text snapshot", enrichedTarget.textSnapshot, persistedEnriched.textSnapshot)
            assertEquals("A later richer reference should fill missing edition metadata", enrichedTarget.editionId, persistedEnriched.editionId)
            assertEquals("A later richer reference should fill missing book metadata", enrichedTarget.bookKey, persistedEnriched.bookKey)
            assertEquals("A later richer reference should fill missing chapter metadata", enrichedTarget.chapterLabel, persistedEnriched.chapterLabel)

            val conflictingType = original.copy(targetType = "topic")
            assertTrue(
                "A stable target key cannot be silently reused for another object type",
                runCatching { repository.addBookmark(conflictingType) }.isFailure
            )
            val conflictingEdition = original.copy(editionId = "other-edition")
            assertTrue(
                "A stable target key cannot be reused across Bible editions",
                runCatching { repository.addBookmark(conflictingEdition) }.isFailure
            )
            val conflictingScheme = original.copy(referenceSchemeId = "scheme-two")
            assertTrue(
                "A stable target key cannot be reused across reference schemes",
                runCatching { repository.addBookmark(conflictingScheme) }.isFailure
            )
        } finally {
            database.close()
        }
    }

    @Test
    fun workspaceStateRestoresDestinationSearchAndInspectorContext() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(database)
            val sessionId = repository.createSession("Workspace restore")
            val defaultState = repository.workspaceStateFlow(sessionId).first()
            assertEquals("read", defaultState?.activeDestination)
            assertEquals("list", defaultState?.exploreView)
            assertFalse(defaultState?.searchOpen ?: true)
            assertEquals(null, defaultState?.inspectorTargetKey)

            val selected = StudyTargetInput(
                "workspace:john316", "passage", "John 3:16", "For God so loved the world"
            )
            repository.updateWorkspaceState(
                sessionId,
                WorkspaceStateInput(
                    activeDestination = "explore",
                    activeEditionId = "verset.edition.kjv-bundled",
                    exploreView = "graph",
                    searchQuery = "God so loved",
                    searchScope = "scripture",
                    searchOpen = true,
                    inspectorTarget = selected,
                    inspectorExpanded = true
                )
            )

            val restored = requireNotNull(repository.workspaceStateFlow(sessionId).first())
            assertEquals("explore", restored.activeDestination)
            assertEquals("verset.edition.kjv-bundled", restored.activeEditionId)
            assertEquals("graph", restored.exploreView)
            assertEquals("God so loved", restored.searchQuery)
            assertEquals("scripture", restored.searchScope)
            assertTrue(restored.searchOpen)
            assertTrue(restored.inspectorExpanded)
            assertEquals(
                selected.targetKey,
                restored.inspectorTargetKey
            )

            repository.updateWorkspaceState(
                sessionId,
                WorkspaceStateInput(
                    activeDestination = "my_study",
                    activeEditionId = null,
                    exploreView = "list",
                    searchQuery = null,
                    searchScope = "all",
                    searchOpen = false,
                    inspectorTarget = null,
                    inspectorExpanded = false
                )
            )
            val cleared = requireNotNull(repository.workspaceStateFlow(sessionId).first())
            assertEquals("my_study", cleared.activeDestination)
            assertFalse(cleared.searchOpen)
            assertEquals(null, cleared.inspectorTargetKey)
            assertFalse(cleared.inspectorExpanded)

            assertTrue(
                "Invalid destinations must be rejected",
                runCatching {
                    repository.updateWorkspaceState(
                        sessionId,
                        WorkspaceStateInput("settings", null, "list", null, "all", false, null, false)
                    )
                }.isFailure
            )
            assertTrue(
                "An expanded inspector requires a target",
                runCatching {
                    repository.updateWorkspaceState(
                        sessionId,
                        WorkspaceStateInput("read", null, "list", null, "all", false, null, true)
                    )
                }.isFailure
            )
            assertTrue(
                "An invalid search scope must be rejected",
                runCatching {
                    repository.updateWorkspaceState(
                        sessionId,
                        WorkspaceStateInput("read", null, "list", null, "unknown", false, null, false)
                    )
                }.isFailure
            )

            repository.deleteSession(sessionId)
            assertEquals(null, repository.workspaceStateFlow(sessionId).first())
        } finally {
            database.close()
        }
    }

    @Test
    fun sessionsAndReadingPositionsAreScopedAndRestorable() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(database)
            val john316 = StudyTargetInput(
                "session:john316", "passage", "John 3:16", "For God so loved the world",
                editionId = "verset.edition.kjv-bundled"
            )
            val romans85 = StudyTargetInput(
                "session:romans85", "passage", "Romans 8:5", "For they that are after the flesh",
                editionId = "verset.edition.kjv-bundled"
            )

            val sessionId = repository.createSession("Grace study", john316)
            assertEquals("John 3:16", repository.sessionsFlow().first().single().currentReference)
            assertEquals(1, repository.sessionTargetsFlow(sessionId).first().size)

            assertTrue(repository.addTargetToSession(sessionId, romans85, role = "comparison"))
            assertFalse("Adding the same target twice must be idempotent", repository.addTargetToSession(sessionId, romans85))
            val sessionBeforePosition = repository.sessionsFlow().first().single()
            assertEquals("John 3:16", sessionBeforePosition.currentReference)

            repository.saveReadingPosition(
                "verset.edition.kjv-bundled", john316, "chapter", 128f
            )
            repository.saveReadingPosition(
                "verset.edition.kjv-bundled", romans85, "continuous", 512f, sessionId
            )
            val defaultSnapshot = repository.readingPositionSnapshotFlow(
                "verset.edition.kjv-bundled"
            ).first()
            assertEquals("John 3:16", defaultSnapshot?.referenceSnapshot)
            assertEquals("chapter", defaultSnapshot?.readingMode)
            assertEquals(128f, defaultSnapshot?.scrollOffset ?: -1f, 0f)

            val sessionSnapshot = repository.readingPositionSnapshotFlow(
                "verset.edition.kjv-bundled", sessionId
            ).first()
            assertEquals("Romans 8:5", sessionSnapshot?.referenceSnapshot)
            assertEquals("continuous", sessionSnapshot?.readingMode)
            assertEquals(512f, sessionSnapshot?.scrollOffset ?: -1f, 0f)

            val session = repository.sessionsFlow().first().single()
            assertEquals("Romans 8:5", session.currentReference)
            assertEquals(2, session.targetCount)
            val secondSessionId = repository.createSession("Separate study", romans85)
            repository.renameSession(secondSessionId, "  Separate   focused study  ")
            assertEquals(
                "Separate focused study",
                repository.sessionsFlow().first().single { it.sessionId == secondSessionId }.title
            )
            assertTrue(
                "Empty study session titles must be rejected",
                runCatching { repository.renameSession(secondSessionId, "   ") }.isFailure
            )
            assertEquals(
                "Starting a new session must pause the previous active session",
                "paused",
                repository.sessionsFlow().first().single { it.sessionId == sessionId }.status
            )
            assertEquals(
                "Only the new session should remain active",
                1,
                repository.sessionsFlow().first().count { it.status == "active" }
            )
            repository.saveReadingPosition(
                "verset.edition.kjv-bundled", romans85, "chapter", 256f, secondSessionId
            )
            assertEquals(128f, repository.readingPositionFlow("verset.edition.kjv-bundled").first()!!.scrollOffset, 0f)
            assertEquals(512f, repository.readingPositionFlow("verset.edition.kjv-bundled", sessionId).first()!!.scrollOffset, 0f)
            assertEquals(256f, repository.readingPositionFlow("verset.edition.kjv-bundled", secondSessionId).first()!!.scrollOffset, 0f)

            repository.pauseSession(sessionId)
            assertEquals(
                "paused",
                repository.sessionsFlow().first().single { it.sessionId == sessionId }.status
            )
            repository.resumeSession(sessionId)
            assertEquals(
                "active",
                repository.sessionsFlow().first().single { it.sessionId == sessionId }.status
            )

            repository.removeTargetFromSession(sessionId, romans85.targetKey)
            assertEquals(
                null,
                repository.sessionsFlow().first().single { it.sessionId == sessionId }.currentReference
            )
            assertEquals(1, repository.sessionTargetsFlow(sessionId).first().size)
            assertEquals(null, repository.readingPositionFlow("verset.edition.kjv-bundled", sessionId).first())

            repository.deleteSession(sessionId)
            assertEquals(
                "Deleting one session must not affect another session's reading state",
                256f,
                repository.readingPositionFlow("verset.edition.kjv-bundled", secondSessionId).first()!!.scrollOffset,
                0f
            )
            assertEquals(1, repository.sessionsFlow().first().size)
            assertEquals(null, repository.readingPositionFlow("verset.edition.kjv-bundled", sessionId).first())
            assertNotEquals(null, repository.readingPositionFlow("verset.edition.kjv-bundled").first())
            repository.deleteSession(secondSessionId)
            assertTrue(repository.sessionsFlow().first().isEmpty())
        } finally {
            database.close()
        }
    }

    @Test
    fun readingPositionDoesNotPolluteSessionTargetsAndReclaimsOnlyUnreferencedTargets() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(database)
            val sessionId = repository.createSession("Reading pointer test")
            val john316 = StudyTargetInput(
                "reading-pointer:John:3:16", "passage", "John 3:16", "For God so loved the world"
            )
            val romans85 = StudyTargetInput(
                "reading-pointer:Romans:8:5", "passage", "Romans 8:5", "For they that are after the flesh"
            )

            repository.saveReadingPosition("test-edition", john316, "chapter", 32f, sessionId)
            assertTrue(
                "Reading position must not implicitly add every viewed passage to the curated session list",
                repository.sessionTargetsFlow(sessionId).first().isEmpty()
            )
            assertEquals(
                "John 3:16",
                repository.sessionsFlow().first().single { it.sessionId == sessionId }.currentReference
            )

            repository.saveReadingPosition("test-edition", romans85, "chapter", 64f, sessionId)
            assertTrue(repository.sessionTargetsFlow(sessionId).first().isEmpty())
            assertEquals(
                "Romans 8:5",
                repository.sessionsFlow().first().single { it.sessionId == sessionId }.currentReference
            )
            assertEquals(
                "The prior transient session position should be reclaimed after both pointers move",
                null,
                database.studyTargetDao().byKey(john316.targetKey)
            )

            val curatedTarget = StudyTargetInput(
                "reading-curated:Philippians:4:13",
                "passage",
                "Philippians 4:13",
                "I can do all things through Christ"
            )
            repository.setCurrentTarget(sessionId, curatedTarget)
            repository.removeTargetFromSession(sessionId, curatedTarget.targetKey)
            assertEquals(
                "Removing a current curated target should restore the session's latest remaining reading position",
                "Romans 8:5",
                repository.sessionsFlow().first().single { it.sessionId == sessionId }.currentReference
            )
            assertEquals(
                "A removed target with no other references should be reclaimed",
                null,
                database.studyTargetDao().byKey(curatedTarget.targetKey)
            )

            repository.deleteSession(sessionId)
            assertEquals(
                "Deleting a session should reclaim its transient current-position target",
                null,
                database.studyTargetDao().byKey(romans85.targetKey)
            )

            val defaultJohn = john316.copy(targetKey = "reading-default:John:3:16")
            val defaultRomans = romans85.copy(targetKey = "reading-default:Romans:8:5")
            repository.saveReadingPosition("test-edition-default", defaultJohn, "chapter", 12f)
            repository.saveReadingPosition("test-edition-default", defaultRomans, "chapter", 24f)
            assertEquals(
                "The prior default reading position should not accumulate as an orphan target",
                null,
                database.studyTargetDao().byKey(defaultJohn.targetKey)
            )

            val bookmarked = john316.copy(targetKey = "reading-bookmarked:John:3:16")
            repository.addBookmark(bookmarked)
            repository.saveReadingPosition("test-edition-default", bookmarked, "chapter", 48f)
            repository.saveReadingPosition("test-edition-default", defaultRomans, "chapter", 96f)
            assertNotNull(
                "A target referenced by a bookmark must never be reclaimed as transient",
                database.studyTargetDao().byKey(bookmarked.targetKey)
            )
            assertEquals(1, repository.bookmarksFlow().first().size)

            repository.clearReadingPosition("test-edition-default")
            assertEquals(
                "Clearing a reading pointer must preserve a target still owned by a bookmark",
                bookmarked.targetKey,
                database.studyTargetDao().byKey(bookmarked.targetKey)?.targetKey
            )
            assertEquals(
                null,
                repository.readingPositionFlow("test-edition-default").first()
            )
        } finally {
            database.close()
        }
    }

    @Test
    fun createCollectionWithTargetIsAtomicAndIdempotent() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(database)
            val target = StudyTargetInput(
                targetKey = "collection-atomic:John:3:16",
                targetType = "passage",
                referenceSnapshot = "John 3:16",
                textSnapshot = "For God so loved the world"
            )

            assertTrue(repository.createCollectionWithTarget("Gospel promises", target))
            val collectionId = repository.createCollection(" gospel   promises ")
            assertEquals(
                listOf("John 3:16"),
                repository.collectionItemsFlow(collectionId).first().map { it.referenceSnapshot }
            )
            assertFalse(repository.createCollectionWithTarget("Gospel promises", target))
            assertEquals(1, repository.collectionsFlow().first().count { it.name == "Gospel promises" })

            val invalidTarget = StudyTargetInput("", "passage", "Invalid target")
            assertTrue(
                "A failed first-passage insert must fail the whole collection transaction",
                runCatching {
                    repository.createCollectionWithTarget("Must roll back", invalidTarget)
                }.isFailure
            )
            assertFalse(
                "A collection must not remain after its atomic first-passage insert fails",
                repository.collectionsFlow().first().any { it.name == "Must roll back" }
            )
        } finally {
            database.close()
        }
    }

    @Test
    fun tagsUseStablePassageKeysAndRemainIndependentFromLegacyVerseIds() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(database)
            val verse = com.johndev.verset.data.Verse(
                id = 42_003_016L,
                bookIndex = 42,
                book = "John",
                chapter = 3,
                verse = 16,
                text = "For God so loved the world",
                passageKey = "kjv-native:John:3:16"
            )
            val target = StudyTargetInput.fromVerse(verse)
            assertEquals("kjv-native:John:3:16", target.targetKey)
            assertEquals("verset.edition.kjv-bundled", target.editionId)
            assertEquals("verset.reference.kjv-bundled-native", target.referenceSchemeId)
            assertEquals("JHN", target.bookKey)

            val tag = repository.getOrCreateTag("  grace   promises ")
            val sameTag = repository.getOrCreateTag("Grace promises")
            assertEquals("Tag names should normalize consistently", tag.id, sameTag.id)

            repository.saveTagAssignment(target, tag.id, "Read the surrounding chapter.")
            repository.saveTagAssignment(target, tag.id)
            assertEquals(listOf(target.targetKey), repository.taggedTargetKeysFlow().first())

            val assignment = repository.entriesForTarget(target.targetKey).first().single()
            assertEquals(tag.id, assignment.tagId)
            assertEquals("Read the surrounding chapter.", assignment.note)

            repository.addHighlight(
                target = target,
                selectedText = verse.text,
                startOffset = 0,
                endOffset = verse.text.length,
                colorHex = "#A5D6A7"
            )
            val savedHighlight = repository.highlightsFlow().first().single()
            assertEquals(target.targetKey, savedHighlight.targetKey)
            assertEquals(verse.text, savedHighlight.selectedText)
            assertEquals(0, savedHighlight.startOffset)
            assertEquals(verse.text.length, savedHighlight.endOffset)
            assertEquals("#A5D6A7", savedHighlight.colorHex)
            assertEquals(
                "Compatibility UI projections should derive their temporary numeric key from the stable target snapshot",
                42_003_016L,
                assignment.verseId
            )

            val storedTarget = requireNotNull(database.studyTargetDao().byKey(target.targetKey))
            assertEquals("Stable target identity must not depend on the old numeric verse formula", null, storedTarget.legacyReferenceId)
            assertEquals(
                "A legacy numeric lookup must not be required to discover a tag",
                listOf(target.targetKey),
                repository.taggedTargetKeysFlow().first()
            )
            assertEquals(1, repository.notesFlow().first().size)
        } finally {
            database.close()
        }
    }


    @Test
    fun dailyVerseSelectionOnlyUsesCompletePassagesAndKeepsAssignmentWeighting() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val studyRepository = StudyRepository(database)
            val bibleRepository = BibleRepository(database)
            val passage = StudyTargetInput(
                targetKey = "daily:John:3:16",
                targetType = "passage",
                referenceSnapshot = "John 3:16",
                textSnapshot = "For God so loved the world",
                bookIndexSnapshot = 42,
                bookNameSnapshot = "John",
                chapterLabel = "3",
                startVerseLabel = "16"
            )
            val wordWithPassageLikeMetadata = StudyTargetInput(
                targetKey = "daily-word:John:3:16",
                targetType = "surface_word",
                referenceSnapshot = "John 3:16 · word",
                textSnapshot = "loved",
                bookIndexSnapshot = 42,
                bookNameSnapshot = "John",
                chapterLabel = "3",
                startVerseLabel = "16"
            )
            val incompletePassage = StudyTargetInput(
                targetKey = "daily-incomplete:John:3:17",
                targetType = "passage",
                referenceSnapshot = "John 3:17",
                textSnapshot = "",
                bookIndexSnapshot = 42,
                bookNameSnapshot = "John",
                chapterLabel = "3",
                startVerseLabel = "17"
            )
            val firstTag = studyRepository.getOrCreateTag("Daily first")
            val secondTag = studyRepository.getOrCreateTag("Daily second")
            val wordTag = studyRepository.getOrCreateTag("Word target")
            val incompleteTag = studyRepository.getOrCreateTag("Incomplete passage")

            studyRepository.saveTagAssignment(passage, firstTag.id, "Keep this note.")
            studyRepository.saveTagAssignment(passage, secondTag.id)
            studyRepository.saveTagAssignment(wordWithPassageLikeMetadata, wordTag.id)
            studyRepository.saveTagAssignment(incompletePassage, incompleteTag.id)
            assertEquals(2, database.entryDao().eligibleDailyVerseCount())

            repeat(20) { seed ->
                val selected = bibleRepository.dailyVerseEntryFlow(seed.toLong() + 1L).first().entry
                assertNotNull("A complete tagged passage should be selectable", selected)
                requireNotNull(selected)
                assertEquals("John", selected.book)
                assertEquals(3, selected.chapter)
                assertEquals(16, selected.verse)
                assertTrue(selected.tagId == firstTag.id || selected.tagId == secondTag.id)
                assertEquals("Keep this note.", selected.note)
            }

            val targetId = requireNotNull(database.studyTargetDao().byKey(passage.targetKey)).id
            val savedNote = requireNotNull(database.studyNoteDao().latestForTarget(targetId))
            val updates = Channel<DailyVerseSelection>(capacity = 2)
            val collector = launch {
                bibleRepository.dailyVerseEntryFlow(73L).take(2).collect { updates.send(it) }
            }
            val initial = withTimeout(5_000L) { updates.receive() }
            assertEquals("Keep this note.", initial.entry?.note)

            database.studyNoteDao().update(
                savedNote.copy(body = "Updated daily note.", updatedAt = savedNote.updatedAt + 1L)
            )
            val refreshed = withTimeout(5_000L) { updates.receive() }
            assertEquals("Updated daily note.", refreshed.entry?.note)
            collector.join()

            val savedTarget = requireNotNull(database.studyTargetDao().byKey(passage.targetKey))
            database.studyTargetDao().update(savedTarget.copy(targetType = "topic"))
            assertEquals(null, bibleRepository.dailyVerseEntryFlow(73L).first().entry)
        } finally {
            database.close()
        }
    }

    @Test
    fun deletingLastOwnerReclaimsTargetsButPreservesSharedTargets() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(database)
            val bibleRepository = BibleRepository(database)
            fun target(key: String) = StudyTargetInput(
                targetKey = key, targetType = "passage",
                referenceSnapshot = key, textSnapshot = "A sample passage"
            )

            val noteTarget = target("cleanup:note")
            val noteId = repository.createNote(noteTarget, body = "Note body")
            repository.unlinkNoteFromTarget(noteId, noteTarget.targetKey)
            assertEquals(null, database.studyTargetDao().byKey(noteTarget.targetKey))
            repository.deleteNote(noteId)

            val deleteNoteTarget = target("cleanup:delete-note")
            val deleteNoteId = repository.createNote(deleteNoteTarget, body = "Delete me")
            repository.deleteNote(deleteNoteId)
            assertEquals(null, database.studyTargetDao().byKey(deleteNoteTarget.targetKey))

            val bookmarkTarget = target("cleanup:bookmark")
            repository.addBookmark(bookmarkTarget)
            repository.removeBookmark(bookmarkTarget.targetKey)
            assertEquals(null, database.studyTargetDao().byKey(bookmarkTarget.targetKey))

            val highlightTarget = target("cleanup:highlight")
            val highlightId = repository.addHighlight(highlightTarget, "A sample")
            repository.removeHighlight(highlightId)
            assertEquals(null, database.studyTargetDao().byKey(highlightTarget.targetKey))

            val collectionTarget = target("cleanup:collection-item")
            val collectionId = repository.createCollection("Cleanup collection")
            repository.addToCollection(collectionId, collectionTarget)
            repository.removeFromCollection(collectionId, collectionTarget.targetKey)
            assertEquals(null, database.studyTargetDao().byKey(collectionTarget.targetKey))

            val collectionDeleteTarget = target("cleanup:collection-delete")
            val collectionDeleteId = repository.createCollection("Delete collection")
            repository.addToCollection(collectionDeleteId, collectionDeleteTarget)
            repository.deleteCollection(collectionDeleteId)
            assertEquals(null, database.studyTargetDao().byKey(collectionDeleteTarget.targetKey))

            val relationSource = target("cleanup:relationship-source")
            val relationTarget = target("cleanup:relationship-target")
            val relationshipId = repository.relate(relationSource, relationTarget, "supports")
            repository.removeRelationship(relationshipId)
            assertEquals(null, database.studyTargetDao().byKey(relationSource.targetKey))
            assertEquals(null, database.studyTargetDao().byKey(relationTarget.targetKey))

            val tag = bibleRepository.getOrCreateTag("Temporary classification")
            val taggedTarget = target("cleanup:tag-assignment")
            bibleRepository.saveEntry(
                com.johndev.verset.data.Verse(
                    id = 0L, bookIndex = 42, book = "John", chapter = 3, verse = 16,
                    text = "A sample passage", passageKey = taggedTarget.targetKey
                ),
                tag.id, ""
            )
            val assignment = bibleRepository.entriesForTag(tag.id).first().single()
            bibleRepository.deleteEntry(assignment)
            assertEquals(null, database.studyTargetDao().byKey(taggedTarget.targetKey))

            val tagDeleteTarget = target("cleanup:tag-delete")
            repository.saveTagAssignment(tagDeleteTarget, tag.id)
            bibleRepository.deleteTag(tag)
            assertEquals(null, database.studyTargetDao().byKey(tagDeleteTarget.targetKey))

            val sharedTarget = target("cleanup:shared")
            val sharedNote = repository.createNote(sharedTarget, body = "Keep this")
            repository.addBookmark(sharedTarget)
            repository.removeBookmark(sharedTarget.targetKey)
            assertEquals(
                "Removing one owner must not delete a target still linked to a note",
                sharedTarget.targetKey,
                database.studyTargetDao().byKey(sharedTarget.targetKey)?.targetKey
            )
            repository.deleteNote(sharedNote)
            assertEquals(null, database.studyTargetDao().byKey(sharedTarget.targetKey))
        } finally {
            database.close()
        }
    }


    @Test
    fun clearingWorkspaceInspectorAndSessionPositionReclaimsOnlyUnreferencedTargets() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(database)
            val sessionId = repository.createSession("Workspace cleanup")
            val inspectorTarget = StudyTargetInput(
                "cleanup:inspector", "passage", "John 3:16", "A sample passage"
            )
            repository.updateWorkspaceState(
                sessionId,
                WorkspaceStateInput(
                    activeDestination = "read",
                    activeEditionId = null,
                    exploreView = "list",
                    searchQuery = null,
                    searchScope = "all",
                    searchOpen = false,
                    inspectorTarget = inspectorTarget,
                    inspectorExpanded = false
                )
            )
            assertEquals(
                inspectorTarget.targetKey,
                database.studyTargetDao().byKey(inspectorTarget.targetKey)?.targetKey
            )
            repository.updateWorkspaceState(
                sessionId,
                WorkspaceStateInput(
                    activeDestination = "read",
                    activeEditionId = null,
                    exploreView = "list",
                    searchQuery = null,
                    searchScope = "all",
                    searchOpen = false,
                    inspectorTarget = null,
                    inspectorExpanded = false
                )
            )
            assertEquals(null, database.studyTargetDao().byKey(inspectorTarget.targetKey))

            val positionTarget = StudyTargetInput(
                "cleanup:session-position", "passage", "Romans 8:5", "A sample passage"
            )
            repository.saveReadingPosition("test-edition", positionTarget, "chapter", 64f, sessionId)
            assertEquals(
                "Romans 8:5",
                repository.sessionsFlow().first().single { it.sessionId == sessionId }.currentReference
            )
            repository.clearReadingPosition("test-edition", sessionId)
            assertEquals(null, repository.readingPositionFlow("test-edition", sessionId).first())
            assertEquals(
                null,
                repository.sessionsFlow().first().single { it.sessionId == sessionId }.currentReference
            )
            assertEquals(null, database.studyTargetDao().byKey(positionTarget.targetKey))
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


    @Test
    fun surfaceWordBookmarkUsesStablePassageScopedIdentity() = runBlocking {
        val verse = Verse(
            id = 42_003_016L,
            bookIndex = 42,
            book = "John",
            chapter = 3,
            verse = 16,
            text = "For God so loved the world",
            passageKey = "kjv-native:John:3:16"
        )
        val lowerCase = StudyTargetInput.fromSurfaceWord(verse, "loved")
        val upperCase = StudyTargetInput.fromSurfaceWord(verse, "LOVED")

        assertEquals("surface_word", lowerCase.targetType)
        assertEquals("surface-word:kjv-native:John:3:16:loved", lowerCase.targetKey)
        assertEquals(lowerCase.targetKey, upperCase.targetKey)
        assertEquals("John 3:16", lowerCase.referenceSnapshot)
        assertEquals("Surface word: loved", lowerCase.textSnapshot)
        assertTrue(
            "A word not present in the passage must not become a study target",
            runCatching { StudyTargetInput.fromSurfaceWord(verse, "mercy") }.isFailure
        )

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(database)
            assertFalse(repository.bookmarkExistsFlow(lowerCase.targetKey).first())

            repository.addBookmark(lowerCase)
            assertTrue(repository.bookmarkExistsFlow(lowerCase.targetKey).first())
            repository.addBookmark(upperCase)

            val saved = repository.bookmarksFlow().first()
            assertEquals(1, saved.size)
            assertEquals(lowerCase.targetKey, saved.single().targetKey)
            assertEquals("surface_word", saved.single().targetType)
            assertEquals("John 3:16", saved.single().referenceSnapshot)

            repository.removeBookmark(lowerCase.targetKey)
            assertFalse(repository.bookmarkExistsFlow(lowerCase.targetKey).first())
        } finally {
            database.close()
        }
    }
}

    @Test
    fun readerDecorationFlowsAreScopedToBookChapterAndPassageTargets() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(database)
            val john316 = StudyTargetInput(
                targetKey = "reader:John:3:16",
                targetType = "passage",
                referenceSnapshot = "John 3:16",
                textSnapshot = "For God so loved the world",
                bookIndexSnapshot = 42,
                bookNameSnapshot = "John",
                chapterLabel = "3",
                startVerseLabel = "16"
            )
            val john317 = john316.copy(
                targetKey = "reader:John:3:17",
                referenceSnapshot = "John 3:17",
                textSnapshot = "For God sent not his Son",
                startVerseLabel = "17"
            )
            val john41 = john316.copy(
                targetKey = "reader:John:4:1",
                referenceSnapshot = "John 4:1",
                chapterLabel = "4",
                startVerseLabel = "1"
            )
            val acts11 = john316.copy(
                targetKey = "reader:Acts:1:1",
                referenceSnapshot = "Acts 1:1",
                bookIndexSnapshot = 43,
                bookNameSnapshot = "Acts",
                chapterLabel = "1",
                startVerseLabel = "1"
            )
            val surfaceWord = john316.copy(
                targetKey = "reader-word:John:3:16:love",
                targetType = "surface_word",
                referenceSnapshot = "John 3:16 · love",
                textSnapshot = "love"
            )

            val tag = repository.getOrCreateTag("Reader scope")
            listOf(john316, john317, john41, acts11, surfaceWord).forEach {
                repository.saveTagAssignment(it, tag.id)
            }
            repository.addHighlight(john316, "so loved", 8, 16)
            repository.addHighlight(john317, "sent not", 4, 12)
            repository.addHighlight(john41, "Jesus therefore", 0, 15)
            repository.addHighlight(acts11, "The former treatise", 0, 19)
            repository.addHighlight(surfaceWord, "love")

            assertEquals(
                listOf(john316.targetKey, john317.targetKey),
                repository.taggedTargetKeysInReaderScopeFlow(42, 3).first()
            )
            assertEquals(
                listOf(john41.targetKey),
                repository.taggedTargetKeysInReaderScopeFlow(42, 4).first()
            )
            assertEquals(
                listOf(john316.targetKey, john317.targetKey, john41.targetKey),
                repository.taggedTargetKeysInReaderScopeFlow(42, null).first()
            )
            assertEquals(
                listOf(john316.targetKey, john317.targetKey),
                repository.highlightsInReaderScopeFlow(42, 3).first().map { it.targetKey }.sorted()
            )
            assertEquals(
                listOf(john41.targetKey),
                repository.highlightsInReaderScopeFlow(42, 4).first().map { it.targetKey }
            )
            assertEquals(
                listOf(john316.targetKey, john317.targetKey, john41.targetKey),
                repository.highlightsInReaderScopeFlow(42, null).first().map { it.targetKey }.sorted()
            )

            val john318 = john316.copy(
                targetKey = "reader:John:3:18",
                referenceSnapshot = "John 3:18",
                startVerseLabel = "18"
            )
            val tagUpdates = Channel<List<String>>(capacity = 2)
            val tagCollector = launch {
                repository.taggedTargetKeysInReaderScopeFlow(42, 3).take(2).collect {
                    tagUpdates.send(it)
                }
            }
            assertEquals(
                listOf(john316.targetKey, john317.targetKey),
                withTimeout(5_000L) { tagUpdates.receive() }
            )
            repository.saveTagAssignment(john318, tag.id)
            assertEquals(
                listOf(john316.targetKey, john317.targetKey, john318.targetKey),
                withTimeout(5_000L) { tagUpdates.receive() }
            )
            tagCollector.join()

            val highlightUpdates = Channel<List<String>>(capacity = 2)
            val highlightCollector = launch {
                repository.highlightsInReaderScopeFlow(42, 3).take(2).collect {
                    highlightUpdates.send(it.map { highlight -> highlight.targetKey }.sorted())
                }
            }
            assertEquals(
                listOf(john316.targetKey, john317.targetKey),
                withTimeout(5_000L) { highlightUpdates.receive() }
            )
            repository.addHighlight(john318, "God sent", 0, 9)
            assertEquals(
                listOf(john316.targetKey, john317.targetKey, john318.targetKey),
                withTimeout(5_000L) { highlightUpdates.receive() }
            )
            highlightCollector.join()
        } finally {
            database.close()
        }
    }
