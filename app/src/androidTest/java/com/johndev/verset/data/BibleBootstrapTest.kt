package com.johndev.verset.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.johndev.verset.VersetApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BibleBootstrapTest {
    @Test
    fun bundledKjvImportsCompletelyAndSupportsFtsSearch() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation()
            .targetContext.applicationContext as VersetApp

        // The application starts the actual bundled-resource installation at process launch.
        withTimeout(180_000) {
            BibleLoadState.isLoading.first { isLoading -> !isLoading }
        }

        assertEquals("Bible bootstrap should not fail silently", null, BibleLoadState.errorMessage.value)
        val database = app.db
        val release = database.resourceDao().activeRelease(BibleResourceIds.KJV_RESOURCE)
        assertNotNull("A verified KJV release must be active after bootstrap", release)
        val activeRelease = requireNotNull(release)

        val books = database.bookDao().booksForCanonOnce()
        assertEquals("The KJV canon should contain 66 books", 66, books.size)
        assertEquals("Genesis", books.first().name)
        assertEquals("Revelation", books.last().name)

        assertTrue("The active KJV release must be marked verified", activeRelease.isVerified)
        assertTrue(
            "The release checksum must be a SHA-256 hex digest",
            activeRelease.payloadSha256?.matches(Regex("^[0-9a-f]{64}$")) == true
        )

        val verseCount = database.verseDao().countForRelease(activeRelease.releaseId)
        assertEquals("The standard KJV corpus should contain 31,102 verses", 31_102, verseCount)

        assertEquals(
            "The standard KJV should contain 1,189 chapters",
            1_189,
            database.verseDao().chapterCount(BibleResourceIds.KJV_EDITION)
        )
        assertEquals(
            "Every KJV chapter must have contiguous verse numbering",
            0,
            database.verseDao().malformedChapterCount(BibleResourceIds.KJV_EDITION)
        )
        assertEquals(
            "Every KJV book must span its declared chapter range",
            0,
            database.verseDao().malformedBookChapterCount(
                BibleResourceIds.KJV_EDITION,
                BibleResourceIds.KJV_CANON_PROFILE
            )
        )

        val genesis11 = database.verseDao().byReference(bookIndex = 0, chapter = 1, verse = 1)
        assertNotNull("Genesis 1:1 must resolve", genesis11)
        assertTrue(requireNotNull(genesis11).text.startsWith("In the beginning"))

        val genesisContinuous = database.verseDao().versesInBook(bookIndex = 0).first()
        assertEquals("Continuous Genesis reading should include all 1,533 verses", 1_533, genesisContinuous.size)
        assertEquals("Continuous reading begins at Genesis 1:1", 1, genesisContinuous.first().chapter)
        assertEquals(1, genesisContinuous.first().verse)
        assertEquals("Continuous reading ends at Genesis 50:26", 50, genesisContinuous.last().chapter)
        assertEquals(26, genesisContinuous.last().verse)
        assertTrue(
            "Continuous book results must be in canonical chapter/verse order",
            genesisContinuous.zipWithNext().all { (before, after) ->
                after.chapter > before.chapter ||
                    (after.chapter == before.chapter && after.verse > before.verse)
            }
        )

        val john316 = database.verseDao().byReference(bookIndex = 42, chapter = 3, verse = 16)
        assertNotNull("John 3:16 should resolve through its edition-scoped passage anchor", john316)
        assertTrue(requireNotNull(john316).text.startsWith("For God so loved the world"))

        val revelation2221 = database.verseDao().byReference(bookIndex = 65, chapter = 22, verse = 21)
        assertNotNull("Revelation 22:21 must resolve", revelation2221)
        assertTrue(requireNotNull(revelation2221).text.startsWith("The grace of our Lord Jesus Christ"))

        val searchCount = database.verseDao().countSearch("God AND world", bookIndex = null)
        val searchPage = database.verseDao().search("God AND world", bookIndex = null, limit = 10, offset = 0)
        assertTrue("FTS should find verses containing both terms", searchCount > 0)
        assertTrue(searchPage.isNotEmpty())

        assertTrue(
            "The word dictionary should contain terms from the active KJV release",
            database.surfaceTermDao().contains(BibleResourceIds.KJV_RESOURCE, "begotten")
        )
        val typoResult = com.johndev.verset.repository.BibleRepository(database)
            .searchVerses("begotton")
        assertTrue("A one-letter typo should produce a corrected result", typoResult.totalCount > 0)
        assertTrue(typoResult.correctedWords.containsKey("begotton"))

        val repository = com.johndev.verset.repository.BibleRepository(database)

        val phraseResult = repository.searchVerses("\"For God so loved the world\"")
        assertTrue("Quoted searches should match a contiguous phrase", phraseResult.totalCount >= 1)
        assertTrue(
            "The phrase search should include John 3:16",
            phraseResult.verses.any { it.bookIndex == 42 && it.chapter == 3 && it.verse == 16 }
        )

        val punctuationResult = repository.searchVerses("God, world")
        assertTrue("Punctuation should not break token matching", punctuationResult.totalCount > 0)

        val scopedResult = repository.searchVerses("God world", bookIndex = 42)
        assertTrue("Book-scoped search should find matches in John", scopedResult.totalCount > 0)
        assertTrue("Book-scoped results must not leak other books", scopedResult.verses.all { it.bookIndex == 42 })

        val firstPage = repository.searchVerses("God", limit = 1, offset = 0)
        val secondPage = repository.searchVerses("God", limit = 1, offset = 1)
        assertEquals("Search pagination should retain the full match count", firstPage.totalCount, secondPage.totalCount)
        assertEquals(1, firstPage.verses.size)
        assertEquals(1, secondPage.verses.size)
        assertTrue("Adjacent search pages must not repeat the same verse", firstPage.verses.single().id != secondPage.verses.single().id)

        // Stress the bounded correction candidate query: hundreds of same-
        // initial distractors must not starve the correct alternate-initial term.
        val decoyTokens = (0 until 600).map { "x" + it.toString(36).padStart(7, '0') }
        database.surfaceTermDao().insertTerms(
            decoyTokens.map { token ->
                SurfaceTermEntity(
                    resourceReleaseId = activeRelease.releaseId,
                    token = token,
                    tokenLength = token.length,
                    initial = token.first().toString()
                )
            }
        )
        try {
            val changedInitialTypo = repository.searchVerses("xegotten")
            assertTrue(
                "A common initial must not starve alternate-initial typo candidates",
                changedInitialTypo.totalCount > 0
            )
            assertEquals("begotten", changedInitialTypo.correctedWords["xegotten"])
        } finally {
            database.openHelper.writableDatabase.beginTransaction()
            try {
                decoyTokens.forEach { token ->
                    database.openHelper.writableDatabase.execSQL(
                        "DELETE FROM surface_terms WHERE resourceReleaseId = ? AND token = ?",
                        arrayOf(activeRelease.releaseId, token)
                    )
                }
                database.openHelper.writableDatabase.setTransactionSuccessful()
            } finally {
                database.openHelper.writableDatabase.endTransaction()
            }
        }

        val countBeforeSecondBootstrap = verseCount
        BibleLoader.loadIfNeeded(app, database)
        val countAfterSecondBootstrap = database.verseDao().countForRelease(activeRelease.releaseId)
        assertEquals("A second bootstrap must not duplicate the active Bible", countBeforeSecondBootstrap, countAfterSecondBootstrap)
    }

    @Test
    fun corruptedInstalledVerseIsDetectedAndRebuiltFromBundledSource() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation()
            .targetContext.applicationContext as VersetApp
        withTimeout(180_000) {
            BibleLoadState.isLoading.first { isLoading -> !isLoading }
        }
        assertEquals(null, BibleLoadState.errorMessage.value)

        val database = app.db
        val release = requireNotNull(
            database.resourceDao().activeRelease(BibleResourceIds.KJV_RESOURCE)
        )
        assertNotNull("Verified release must store a database-content digest", release.contentSha256)

        val original = requireNotNull(database.verseDao().byReference(0, 1, 1))
        database.openHelper.writableDatabase.execSQL(
            "UPDATE text_units SET text = ? WHERE stableUnitKey = ?",
            arrayOf("corrupted local Scripture text", "${release.releaseId}:${original.passageKey}")
        )
        assertEquals(
            "The test must actually corrupt the installed row",
            "corrupted local Scripture text",
            database.verseDao().byReference(0, 1, 1)?.text
        )

        BibleLoader.loadIfNeeded(app, database)

        val restored = requireNotNull(database.verseDao().byReference(0, 1, 1))
        assertTrue(
            "Startup verification must restore damaged text from the bundled source",
            restored.text.startsWith("In the beginning")
        )
        val rebuiltRelease = requireNotNull(
            database.resourceDao().activeRelease(BibleResourceIds.KJV_RESOURCE)
        )
        assertNotNull(rebuiltRelease.contentSha256)
        assertEquals(31_102, database.verseDao().countForRelease(rebuiltRelease.releaseId))

        // A matching total is not enough: a missing row must invalidate the release.
        val restoredKey = "${rebuiltRelease.releaseId}:${restored.passageKey}"
        database.openHelper.writableDatabase.execSQL(
            "DELETE FROM text_units WHERE stableUnitKey = ?",
            arrayOf(restoredKey)
        )
        assertEquals(31_101, database.verseDao().countForRelease(rebuiltRelease.releaseId))
        BibleLoader.loadIfNeeded(app, database)
        assertTrue(
            "Startup verification must rebuild a release with a missing passage",
            requireNotNull(database.verseDao().byReference(0, 1, 1)).text.startsWith("In the beginning")
        )
        val finalRelease = requireNotNull(
            database.resourceDao().activeRelease(BibleResourceIds.KJV_RESOURCE)
        )
        assertEquals(31_102, database.verseDao().countForRelease(finalRelease.releaseId))
    }

    @Test
    fun ftsIndexTracksTextUnitInsertUpdateAndDelete() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val now = System.currentTimeMillis()
            database.resourceDao().insertResource(
                ResourceEntity("fts-resource", "bible", "FTS test resource")
            )
            database.referenceSchemeDao().insert(ReferenceSchemeEntity("fts-scheme", "FTS scheme"))
            database.bookDao().insertCanonProfile(CanonProfileEntity("fts-canon", "FTS canon", "1"))
            database.bookDao().insertBooks(listOf(BookEntity("GEN", "Genesis", "OT", 50)))
            database.bookDao().insertCanonBooks(listOf(CanonProfileBookEntity("fts-canon", "GEN", 0)))
            database.editionDao().insert(
                BibleEditionEntity(
                    "fts-edition", "fts-resource", "FTS test edition", "FTS", "en",
                    "fts-scheme", "fts-canon"
                )
            )
            database.resourceDao().insertRelease(
                ResourceReleaseEntity("fts-release", "fts-resource", "1", installedAt = now)
            )

            val stableKey = "fts-edition:fts-scheme:GEN:1:1"
            database.verseDao().insertPassageAnchors(
                listOf(
                    PassageAnchorEntity(
                        stableKey = stableKey,
                        editionId = "fts-edition",
                        referenceSchemeId = "fts-scheme",
                        bookKey = "GEN",
                        bookOrder = 0,
                        chapterLabel = "1",
                        startVerseLabel = "1"
                    )
                )
            )
            val anchorId = database.verseDao().passageIdsByStableKeys(listOf(stableKey)).single().id
            database.verseDao().insertTextUnits(
                listOf(
                    TextUnitEntity(
                        stableUnitKey = "fts-release:$stableKey",
                        resourceReleaseId = "fts-release",
                        passageAnchorId = anchorId,
                        unitType = "verse",
                        text = "versetftsprobealpha",
                        sequence = 0
                    )
                )
            )

            assertEquals(
                "FTS insert trigger must index newly inserted text",
                1L,
                scalar(database, "SELECT COUNT(*) FROM text_units_fts WHERE text_units_fts MATCH 'versetftsprobealpha'")
            )

            database.openHelper.writableDatabase.execSQL(
                "UPDATE text_units SET text = 'versetftsprobebeta' WHERE stableUnitKey = ?",
                arrayOf("fts-release:$stableKey")
            )
            assertEquals(
                "FTS update trigger must remove the previous token",
                0L,
                scalar(database, "SELECT COUNT(*) FROM text_units_fts WHERE text_units_fts MATCH 'versetftsprobealpha'")
            )
            assertEquals(
                "FTS update trigger must index replacement text",
                1L,
                scalar(database, "SELECT COUNT(*) FROM text_units_fts WHERE text_units_fts MATCH 'versetftsprobebeta'")
            )

            database.openHelper.writableDatabase.execSQL(
                "DELETE FROM text_units WHERE stableUnitKey = ?",
                arrayOf("fts-release:$stableKey")
            )
            assertEquals(
                "FTS delete trigger must remove deleted text",
                0L,
                scalar(database, "SELECT COUNT(*) FROM text_units_fts WHERE text_units_fts MATCH 'versetftsprobebeta'")
            )
        } finally {
            database.close()
        }
    }

    @Test
    fun passageAnchorsAreReusedAcrossResourceReleases() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val now = System.currentTimeMillis()
            database.resourceDao().insertResource(
                ResourceEntity("versioned-resource", "bible", "Versioned test Bible")
            )
            database.referenceSchemeDao().insert(
                ReferenceSchemeEntity("test-scheme", "Test scheme")
            )
            database.bookDao().insertCanonProfile(
                CanonProfileEntity("test-canon", "Test canon", "1")
            )
            database.bookDao().insertBooks(
                listOf(BookEntity("GEN", "Genesis", "OT", 50))
            )
            database.bookDao().insertCanonBooks(
                listOf(CanonProfileBookEntity("test-canon", "GEN", 0))
            )
            database.editionDao().insert(
                BibleEditionEntity(
                    editionId = "test-edition",
                    resourceId = "versioned-resource",
                    name = "Test edition",
                    abbreviation = "TST",
                    languageTag = "en",
                    referenceSchemeId = "test-scheme",
                    canonProfileId = "test-canon"
                )
            )

            val stableKey = "test-edition:test-scheme:GEN:1:1"
            val anchor = PassageAnchorEntity(
                stableKey = stableKey,
                editionId = "test-edition",
                referenceSchemeId = "test-scheme",
                bookKey = "GEN",
                bookOrder = 0,
                chapterLabel = "1",
                startVerseLabel = "1"
            )

            database.resourceDao().insertRelease(
                ResourceReleaseEntity("release-one", "versioned-resource", "1", installedAt = now)
            )
            database.verseDao().insertPassageAnchors(listOf(anchor))
            val firstAnchor = database.verseDao()
                .passageIdsByStableKeys(listOf(stableKey)).single()
            database.verseDao().insertTextUnits(
                listOf(
                    TextUnitEntity(
                        stableUnitKey = "release-one:$stableKey",
                        resourceReleaseId = "release-one",
                        passageAnchorId = firstAnchor.id,
                        unitType = "verse",
                        text = "In the beginning",
                        sequence = 0
                    )
                )
            )

            database.resourceDao().insertRelease(
                ResourceReleaseEntity("release-two", "versioned-resource", "2", installedAt = now + 1)
            )
            database.verseDao().insertPassageAnchors(listOf(anchor))
            val secondAnchor = database.verseDao()
                .passageIdsByStableKeys(listOf(stableKey)).single()
            database.verseDao().insertTextUnits(
                listOf(
                    TextUnitEntity(
                        stableUnitKey = "release-two:$stableKey",
                        resourceReleaseId = "release-two",
                        passageAnchorId = secondAnchor.id,
                        unitType = "verse",
                        text = "In the beginning God created",
                        sequence = 0
                    )
                )
            )

            assertEquals("Passage identity must not change between releases", firstAnchor.id, secondAnchor.id)
            assertEquals(1L, scalar(database, "SELECT COUNT(*) FROM passage_anchors"))
            assertEquals(1, database.verseDao().countForRelease("release-one"))
            assertEquals(1, database.verseDao().countForRelease("release-two"))
        } finally {
            database.close()
        }
    }

    @Test
    fun removingResourceReleaseRemovesItsGraphAndSearchDataButKeepsPersonalData() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val now = System.currentTimeMillis()
            database.resourceDao().insertResource(
                ResourceEntity("test-resource", "bible", "Test resource")
            )
            database.resourceDao().insertRelease(
                ResourceReleaseEntity(
                    releaseId = "test-release",
                    resourceId = "test-resource",
                    version = "test-1",
                    installedAt = now
                )
            )
            database.referenceSchemeDao().insert(
                ReferenceSchemeEntity("removal-scheme", "Removal test scheme")
            )
            database.bookDao().insertCanonProfile(
                CanonProfileEntity("removal-canon", "Removal test canon", "1")
            )
            database.bookDao().insertBooks(
                listOf(BookEntity("GEN", "Genesis", "OT", 1))
            )
            database.bookDao().insertCanonBooks(
                listOf(CanonProfileBookEntity("removal-canon", "GEN", 0))
            )
            database.editionDao().insert(
                BibleEditionEntity(
                    "removal-edition", "test-resource", "Removal test edition", "TST", "en",
                    "removal-scheme", "removal-canon"
                )
            )
            val passageKey = "removal-edition:removal-scheme:GEN:1:1"
            database.verseDao().insertPassageAnchors(
                listOf(
                    PassageAnchorEntity(
                        stableKey = passageKey,
                        editionId = "removal-edition",
                        referenceSchemeId = "removal-scheme",
                        bookKey = "GEN",
                        bookOrder = 0,
                        chapterLabel = "1",
                        startVerseLabel = "1"
                    )
                )
            )
            val passageId = database.verseDao()
                .passageIdsByStableKeys(listOf(passageKey)).single().id
            database.verseDao().insertTextUnits(
                listOf(
                    TextUnitEntity(
                        stableUnitKey = "test-release:$passageKey",
                        resourceReleaseId = "test-release",
                        passageAnchorId = passageId,
                        unitType = "verse",
                        text = "versetremovalprobe",
                        sequence = 0
                    )
                )
            )
            assertEquals(
                "The resource's Scripture text must be indexed before removal",
                1L,
                scalar(
                    database,
                    "SELECT COUNT(*) FROM text_units_fts WHERE text_units_fts MATCH 'versetremovalprobe'"
                )
            )
            database.provenanceDao().insertSource(
                ProvenanceSourceEntity(
                    sourceId = "test-source",
                    sourceKey = "test-source",
                    name = "Test source"
                )
            )
            database.provenanceDao().insertRecord(
                ProvenanceRecordEntity(
                    provenanceRecordId = "test-provenance",
                    sourceId = "test-source",
                    resourceReleaseId = "test-release",
                    sourceRecordLocator = "record:1",
                    provenanceClass = "source_record"
                )
            )
            database.resourceGraphDao().insertNodes(
                listOf(
                    ResourceNodeEntity("node:a", "test-release", "topic", "a", "Topic A"),
                    ResourceNodeEntity("node:b", "test-release", "topic", "b", "Topic B")
                )
            )
            database.resourceGraphDao().insertEdges(
                listOf(
                    RelationshipEdgeEntity(
                        relationshipId = "edge:ab",
                        sourceNodeKey = "node:a",
                        targetNodeKey = "node:b",
                        relationshipType = "shared_topic",
                        directionality = "symmetric",
                        provenanceRecordId = "test-provenance"
                    )
                )
            )
            database.resourceGraphDao().insertEvidence(
                listOf(
                    RelationshipEvidenceEntity(
                        relationshipId = "edge:ab",
                        evidenceNodeKey = "node:a",
                        provenanceRecordId = "test-provenance"
                    )
                )
            )
            database.surfaceTermDao().insertTerms(
                listOf(
                    SurfaceTermEntity(
                        resourceReleaseId = "test-release",
                        token = "scripture",
                        tokenLength = 9,
                        initial = "s"
                    )
                )
            )

            val targetId = database.studyTargetDao().insert(
                StudyTargetEntity(
                    targetKey = "passage:stable:test",
                    targetType = "passage",
                    referenceSnapshot = "John 3:16",
                    textSnapshot = "Personal snapshot",
                    createdAt = now,
                    updatedAt = now
                )
            )
            database.studyNoteDao().insert(
                StudyNoteEntity("personal-note", "My note", "Keep this note", now, now)
            )
            database.studyNoteDao().linkTarget(NoteTargetEntity("personal-note", targetId))

            val foreignKeys = database.openHelper.readableDatabase
                .query("PRAGMA foreign_keys").use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    cursor.getInt(0)
                }
            assertEquals("SQLite foreign-key enforcement must be on", 1, foreignKeys)

            database.openHelper.writableDatabase.execSQL(
                "DELETE FROM resource_releases WHERE releaseId = ?",
                arrayOf("test-release")
            )

            assertEquals(0L, scalar(database, "SELECT COUNT(*) FROM surface_terms"))
            assertEquals(0L, scalar(database, "SELECT COUNT(*) FROM text_units"))
            assertEquals(
                "Deleting a release must remove its FTS rows through the text-unit cascade",
                0L,
                scalar(
                    database,
                    "SELECT COUNT(*) FROM text_units_fts WHERE text_units_fts MATCH 'versetremovalprobe'"
                )
            )
            assertEquals(0L, scalar(database, "SELECT COUNT(*) FROM provenance_records"))
            assertEquals(0L, scalar(database, "SELECT COUNT(*) FROM resource_nodes"))
            assertEquals(0L, scalar(database, "SELECT COUNT(*) FROM relationship_edges"))
            assertEquals(0L, scalar(database, "SELECT COUNT(*) FROM relationship_evidence"))

            assertEquals(1L, scalar(database, "SELECT COUNT(*) FROM study_targets"))
            assertEquals(1L, scalar(database, "SELECT COUNT(*) FROM study_notes"))
            assertEquals(1L, scalar(database, "SELECT COUNT(*) FROM note_targets"))
        } finally {
            database.close()
        }
    }

    private fun scalar(database: AppDatabase, sql: String): Long =
        database.openHelper.readableDatabase.query(sql).use { cursor ->
            check(cursor.moveToFirst())
            cursor.getLong(0)
        }
}
