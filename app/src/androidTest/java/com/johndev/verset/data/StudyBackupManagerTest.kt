package com.johndev.verset.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.johndev.verset.repository.StudyRepository
import com.johndev.verset.repository.StudyTargetInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.SequenceInputStream

@RunWith(AndroidJUnit4::class)
class StudyBackupManagerTest {
    @Test
    fun restoreKeepsCallerOwnedInputStreamOpenOnSuccessAndFailure() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val manager = StudyBackupManager(db)
            val output = ByteArrayOutputStream()
            manager.exportTo(output)
            val validBackup = output.toByteArray()

            val successfulInput = object : ByteArrayInputStream(validBackup) {
                var wasClosed = false
                override fun close() {
                    wasClosed = true
                    super.close()
                }
            }
            manager.restoreFrom(successfulInput)
            assertFalse("Restore must not close a caller-owned stream", successfulInput.wasClosed)

            val invalidInput = object : ByteArrayInputStream(
                validBackup + " trailing".toByteArray(Charsets.UTF_8)
            ) {
                var wasClosed = false
                override fun close() {
                    wasClosed = true
                    super.close()
                }
            }
            val failure = runCatching { manager.restoreFrom(invalidInput) }
            assertTrue("Malformed input must fail", failure.isFailure)
            assertFalse("Failed restore must not close a caller-owned stream", invalidInput.wasClosed)
        } finally {
            db.close()
        }
    }

    @Test
    fun personalStudyRecordsRoundTripWithoutChangingStableIds() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(db)
            val target = StudyTargetInput(
                targetKey = "kjv-native:John:3:16",
                targetType = "passage",
                referenceSnapshot = "John 3:16",
                textSnapshot = "For God so loved the world"
            )
            val noteId = repository.createNote(target, "God's love", "Study the context.")
            val bookmarkId = repository.addBookmark(target, "Return here")
            val highlightId = repository.addHighlight(
                target, "so loved", 8, 16, "#FFF176"
            )
            val collectionId = repository.createCollection("Promises")
            repository.addToCollection(collectionId, target)
            val sessionId = repository.createSession("John study", target)

            val output = ByteArrayOutputStream()
            val manager = StudyBackupManager(db)
            val exported = manager.exportTo(output)
            assertTrue(exported.totalRecords >= 6)

            repository.deleteNote(noteId)
            repository.removeBookmark(target.targetKey)
            repository.removeHighlight(highlightId)
            repository.deleteCollection(collectionId)
            repository.deleteSession(sessionId)
            assertTrue(repository.notesFlow().first().isEmpty())
            assertTrue(repository.bookmarksFlow().first().isEmpty())

            val restored = manager.restoreFrom(ByteArrayInputStream(output.toByteArray()))
            assertEquals(exported.tableCounts, restored.tableCounts)
            assertEquals(noteId, repository.notesFlow().first().single().noteId)
            assertEquals(bookmarkId, repository.bookmarksFlow().first().single().bookmarkId)
            assertEquals(highlightId, repository.highlightsFlow().first().single().highlightId)
            assertEquals(collectionId, repository.collectionsFlow().first().single().collectionId)
            assertEquals(sessionId, repository.sessionsFlow().first().single().sessionId)
            assertEquals("John 3:16", repository.notesFlow().first().single().targetReferences)
            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
                assertTrue("Restored study data must satisfy all foreign keys", !cursor.moveToFirst())
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun invalidBackupIsRejectedBeforeExistingRecordsAreChanged() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(db)
            repository.createNote(title = "Keep me", body = "Existing local note.")
            val manager = StudyBackupManager(db)
            val output = ByteArrayOutputStream()
            manager.exportTo(output)
            val malformed = output.toString("UTF-8")
                .replace("\"study_targets\"", "\"unexpected_table\"")
            val failure = runCatching {
                manager.restoreFrom(ByteArrayInputStream(malformed.toByteArray(Charsets.UTF_8)))
            }
            assertTrue("An incomplete table set must be rejected", failure.isFailure)
            assertEquals("Keep me", repository.notesFlow().first().single().title)
            assertEquals("Existing local note.", repository.notesFlow().first().single().body)
        } finally {
            db.close()
        }
    }
    
    @Test
    fun restoreRollsBackWhenForeignKeyFailsAfterExistingDataWasDeleted() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(db)
            val target = StudyTargetInput(
                targetKey = "kjv-native:John:3:16",
                targetType = "passage",
                referenceSnapshot = "John 3:16",
                textSnapshot = "For God so loved the world"
            )
            repository.createNote(target, "Keep this note", "It must survive a failed restore.")
            val manager = StudyBackupManager(db)
            val output = ByteArrayOutputStream()
            manager.exportTo(output)

            // This backup has the correct format, complete table set and column
            // structure. Its bad target ID is only rejected when SQLite enforces
            // the foreign key during the restore transaction.
            val root = JSONObject(output.toString("UTF-8"))
            val noteTargets = root.getJSONObject("tables")
                .getJSONObject("note_targets")
                .getJSONArray("rows")
            assertTrue("The fixture must contain a linked note target", noteTargets.length() > 0)
            noteTargets.getJSONObject(0).put("targetId", Long.MAX_VALUE)

            val failure = runCatching {
                manager.restoreFrom(
                    ByteArrayInputStream(root.toString().toByteArray(Charsets.UTF_8))
                )
            }
            assertTrue("A broken foreign key must abort restore", failure.isFailure)
            val restoredNotes = repository.notesFlow().first()
            assertEquals(1, restoredNotes.size)
            assertEquals("Keep this note", restoredNotes.single().title)
            assertEquals("It must survive a failed restore.", restoredNotes.single().body)
            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
                assertTrue("Rollback must preserve a valid database", !cursor.moveToFirst())
            }
        } finally {
            db.close()
        }
    }


    @Test
    fun wrongColumnTypeIsRejectedWithoutReplacingExistingRecords() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(db)
            repository.createNote(title = "Keep me", body = "Existing local note.")
            val manager = StudyBackupManager(db)
            val output = ByteArrayOutputStream()
            manager.exportTo(output)

            val root = JSONObject(output.toString("UTF-8"))
            val notes = root.getJSONObject("tables")
                .getJSONObject("study_notes")
                .getJSONArray("rows")
            notes.getJSONObject(0).put("createdAt", "not a timestamp")

            val failure = runCatching {
                manager.restoreFrom(
                    ByteArrayInputStream(root.toString().toByteArray(Charsets.UTF_8))
                )
            }
            assertTrue("A text value must not be accepted for an INTEGER column", failure.isFailure)
            assertEquals("Keep me", repository.notesFlow().first().single().title)
            assertEquals("Existing local note.", repository.notesFlow().first().single().body)
        } finally {
            db.close()
        }
    }

    @Test
    fun nullPrimaryKeyIsRejectedWithoutReplacingExistingRecords() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(db)
            repository.createNote(title = "Keep me", body = "A null primary key must not replace this.")
            val manager = StudyBackupManager(db)
            val output = ByteArrayOutputStream()
            manager.exportTo(output)

            val root = JSONObject(output.toString("UTF-8"))
            val notes = root.getJSONObject("tables")
                .getJSONObject("study_notes")
                .getJSONArray("rows")
            assertTrue("The exported fixture must contain a note", notes.length() > 0)
            notes.getJSONObject(0).put("noteId", JSONObject.NULL)

            val failure = runCatching {
                manager.restoreFrom(
                    ByteArrayInputStream(root.toString().toByteArray(Charsets.UTF_8))
                )
            }
            assertTrue("A null primary key must be rejected during staging", failure.isFailure)
            val preserved = repository.notesFlow().first()
            assertEquals(1, preserved.size)
            assertEquals("Keep me", preserved.single().title)
            assertEquals(
                "A null primary key must not replace this.",
                preserved.single().body
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun oversizedBackupIsRejectedWithoutReplacingExistingRecords() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(db)
            repository.createNote(title = "Keep me", body = "Existing local note.")
            val manager = StudyBackupManager(db)
            val backupOutput = ByteArrayOutputStream()
            manager.exportTo(backupOutput)
            val validBackup = backupOutput.toByteArray()
            val padding = object : InputStream() {
                private var remaining = 20 * 1024 * 1024 + 1 - validBackup.size

                override fun read(): Int {
                    if (remaining == 0) return -1
                    remaining--
                    return ' '.code
                }

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (remaining == 0) return -1
                    val count = minOf(length, remaining)
                    buffer.fill(' '.code.toByte(), offset, offset + count)
                    remaining -= count
                    return count
                }
            }
            val oversized = SequenceInputStream(ByteArrayInputStream(validBackup), padding)

            val failure = runCatching { manager.restoreFrom(oversized) }
            assertTrue("A backup over the documented size limit must be rejected", failure.isFailure)
            assertEquals("Keep me", repository.notesFlow().first().single().title)
            assertEquals("Existing local note.", repository.notesFlow().first().single().body)
        } finally {
            db.close()
        }
    }


    @Test
    fun trailingDataIsRejectedWithoutReplacingExistingRecords() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(db)
            repository.createNote(title = "Keep me", body = "Trailing data must not replace this.")
            val manager = StudyBackupManager(db)
            val output = ByteArrayOutputStream()
            manager.exportTo(output)
            val malformed = output.toByteArray() + " unexpected".toByteArray(Charsets.UTF_8)

            val failure = runCatching {
                manager.restoreFrom(ByteArrayInputStream(malformed))
            }
            assertTrue("Trailing non-JSON data must be rejected", failure.isFailure)
            assertEquals("Keep me", repository.notesFlow().first().single().title)
            assertEquals(
                "Trailing data must not replace this.",
                repository.notesFlow().first().single().body
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun malformedUtf8IsRejectedWithoutReplacingExistingRecords() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(db)
            repository.createNote(title = "Keep me", body = "Invalid UTF-8 must not replace this.")
            val manager = StudyBackupManager(db)
            val output = ByteArrayOutputStream()
            manager.exportTo(output)
            val malformed = output.toByteArray() + byteArrayOf(0xC3.toByte())

            val failure = runCatching {
                manager.restoreFrom(ByteArrayInputStream(malformed))
            }
            assertTrue("Malformed UTF-8 must be rejected", failure.isFailure)
            assertEquals("Keep me", repository.notesFlow().first().single().title)
            assertEquals(
                "Invalid UTF-8 must not replace this.",
                repository.notesFlow().first().single().body
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun duplicateJsonFieldsAreRejectedWithoutReplacingExistingRecords() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(db)
            repository.createNote(
                title = "Keep me",
                body = "Duplicate fields must not replace this."
            )
            val manager = StudyBackupManager(db)
            val output = ByteArrayOutputStream()
            manager.exportTo(output)

            val validBackup = output.toString("UTF-8")
            val originalField = "\"title\":\"Keep me\""
            assertTrue("The exported fixture must contain the target title", validBackup.contains(originalField))
            val malformed = validBackup.replaceFirst(
                originalField,
                "\"title\":\"Keep me\",\"title\":\"Overwrite attempt\""
            )

            val failure = runCatching {
                manager.restoreFrom(ByteArrayInputStream(malformed.toByteArray(Charsets.UTF_8)))
            }
            assertTrue("Duplicate record fields must be rejected", failure.isFailure)
            val notes = repository.notesFlow().first()
            assertEquals(1, notes.size)
            assertEquals("Keep me", notes.single().title)
            assertEquals("Duplicate fields must not replace this.", notes.single().body)
        } finally {
            db.close()
        }
    }

    @Test
    fun diskBackedRestoreUsesAndCleansPrivateDatabaseStagingDirectory() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val databaseName = "restore-disk-${System.nanoTime()}.db"
        val db = Room.databaseBuilder(context, AppDatabase::class.java, databaseName)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(db)
            repository.createNote(
                title = "Disk-backed note",
                body = "The staging database must share private app storage."
            )
            val manager = StudyBackupManager(db)
            val output = ByteArrayOutputStream()
            manager.exportTo(output)

            val liveDatabasePath = db.openHelper.writableDatabase.path
            assertTrue("The test must use a file-backed database", liveDatabasePath != ":memory:")
            val databaseDirectory = File(liveDatabasePath).absoluteFile.parentFile
            val stagingDirectory = File(databaseDirectory, "verseweb-restore-staging")
            val initialFiles = stagingDirectory.list()?.toSet() ?: emptySet<String>()

            val invalidBackup = output.toByteArray() + " trailing".toByteArray(Charsets.UTF_8)
            val failure = runCatching {
                manager.restoreFrom(ByteArrayInputStream(invalidBackup))
            }
            assertTrue("Malformed restore must fail", failure.isFailure)
            assertEquals(initialFiles, stagingDirectory.list()?.toSet() ?: emptySet<String>())

            manager.restoreFrom(ByteArrayInputStream(output.toByteArray()))
            assertEquals(initialFiles, stagingDirectory.list()?.toSet() ?: emptySet<String>())
            assertEquals("Disk-backed note", repository.notesFlow().first().single().title)
        } finally {
            db.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun stagingFilesAreRemovedAfterSuccessfulAndFailedRestore() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(db)
            repository.createNote(title = "Keep me", body = "Cleanup verification.")
            val manager = StudyBackupManager(db)
            val output = ByteArrayOutputStream()
            manager.exportTo(output)

            val tempRoot = File(System.getProperty("java.io.tmpdir") ?: ".").absoluteFile
            val stagingDirectory = File(tempRoot, "verseweb-restore-staging")
            val initialFiles = stagingDirectory.list()?.toSet() ?: emptySet<String>()

            val failedInput = output.toByteArray() + " trailing".toByteArray(Charsets.UTF_8)
            val failure = runCatching {
                manager.restoreFrom(ByteArrayInputStream(failedInput))
            }
            assertTrue("Invalid restore fixture must fail", failure.isFailure)
            assertEquals(initialFiles, stagingDirectory.list()?.toSet() ?: emptySet<String>())

            manager.restoreFrom(ByteArrayInputStream(output.toByteArray()))
            assertEquals(initialFiles, stagingDirectory.list()?.toSet() ?: emptySet<String>())
            assertEquals("Keep me", repository.notesFlow().first().single().title)
        } finally {
            db.close()
        }
    }


    @Test
    fun remainingPersonalDataTablesRoundTripWithStableValues() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = StudyRepository(db)
            val targetInput = StudyTargetInput(
                targetKey = "kjv-native:John:3:16",
                targetType = "passage",
                referenceSnapshot = "John 3:16",
                textSnapshot = "For God so loved the world"
            )
            repository.createNote(targetInput, "Round-trip fixture", "Preserve every personal record.")
            val targetId = checkNotNull(db.studyTargetDao().byKey(targetInput.targetKey)).id
            val secondTargetId = db.studyTargetDao().insert(
                StudyTargetEntity(
                    targetKey = "kjv-native:John:3:17",
                    targetType = "passage",
                    referenceSnapshot = "John 3:17",
                    textSnapshot = "For God sent not his Son",
                    createdAt = 100L,
                    updatedAt = 101L
                )
            )
            assertTrue(secondTargetId > 0L)

            val tagId = db.tagDao().insert(
                TagEntity(
                    stableId = "test:salvation",
                    name = "Salvation",
                    normalizedName = "salvation",
                    colorHex = "#336699",
                    createdAt = 100L,
                    updatedAt = 101L
                )
            )
            assertTrue(tagId > 0L)
            val assignmentId = db.tagAssignmentDao().insert(
                TagAssignmentEntity(
                    targetId = targetId,
                    tagId = tagId,
                    createdAt = 102L
                )
            )
            assertTrue(assignmentId > 0L)

            val sessionId = repository.createSession("Round-trip workspace", targetInput)
            db.historyDao().insertEvent(
                ReadingEventEntity(
                    targetId = targetId,
                    bookIndexSnapshot = 42,
                    bookNameSnapshot = "John",
                    chapterLabel = "3",
                    openedAt = 103L,
                    closedAt = 104L,
                    durationMillis = 1000L
                )
            )
            db.personalRelationshipDao().insert(
                PersonalRelationshipEntity(
                    relationshipId = "relationship-round-trip",
                    sourceTargetId = targetId,
                    targetTargetId = secondTargetId,
                    relationshipType = "supports",
                    note = "Explicitly user-authored relationship.",
                    createdAt = 105L,
                    updatedAt = 106L
                )
            )
            db.studyWorkspaceStateDao().upsert(
                StudyWorkspaceStateEntity(
                    sessionId = sessionId,
                    activeDestination = "explore",
                    activeEditionId = "test-edition",
                    exploreView = "graph",
                    searchQuery = "love",
                    searchScope = "all",
                    searchOpen = true,
                    inspectorTargetId = secondTargetId,
                    inspectorExpanded = true,
                    updatedAt = 107L
                )
            )
            db.readingPositionDao().upsert(
                ReadingPositionEntity(
                    editionId = "test-edition",
                    scopeKey = "default",
                    targetId = targetId,
                    readingMode = "both",
                    scrollOffset = 123.5f,
                    updatedAt = 108L
                )
            )

            val manager = StudyBackupManager(db)
            val output = ByteArrayOutputStream()
            val exported = manager.exportTo(output)
            assertEquals(1, exported.tableCounts.getValue("tag_assignments"))
            assertEquals(1, exported.tableCounts.getValue("reading_events"))
            assertEquals(1, exported.tableCounts.getValue("personal_relationships"))
            assertEquals(1, exported.tableCounts.getValue("study_workspace_states"))
            assertEquals(1, exported.tableCounts.getValue("reading_positions"))

            val sqlite = db.openHelper.writableDatabase
            listOf(
                "reading_positions",
                "study_workspace_states",
                "personal_relationships",
                "reading_events",
                "tag_assignments"
            ).forEach { table -> sqlite.execSQL("DELETE FROM `$table`") }

            val restored = manager.restoreFrom(ByteArrayInputStream(output.toByteArray()))
            assertEquals(exported.tableCounts, restored.tableCounts)

            sqlite.query("SELECT id FROM tag_assignments").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(assignmentId, cursor.getLong(0))
            }
            sqlite.query("SELECT id, targetId, bookNameSnapshot, chapterLabel, durationMillis FROM reading_events")
                .use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(targetId, cursor.getLong(1))
                    assertEquals("John", cursor.getString(2))
                    assertEquals("3", cursor.getString(3))
                    assertEquals(1000L, cursor.getLong(4))
                }
            val relationship = checkNotNull(
                db.personalRelationshipDao().find(
                    targetId,
                    secondTargetId,
                    "supports"
                )
            )
            assertEquals(targetId, relationship.sourceTargetId)
            assertEquals(secondTargetId, relationship.targetTargetId)
            assertEquals("supports", relationship.relationshipType)
            val workspace = db.studyWorkspaceStateDao().stateFlow(sessionId).first()
            assertEquals("explore", workspace?.activeDestination)
            assertEquals("graph", workspace?.exploreView)
            assertEquals(secondTargetId, db.studyWorkspaceStateDao().inspectorTargetId(sessionId))
            val position = checkNotNull(db.readingPositionDao().byScope("test-edition", "default"))
            assertEquals(targetId, position.targetId)
            assertEquals("both", position.readingMode)
            assertEquals(123.5f, position.scrollOffset, 0.001f)

            sqlite.query("PRAGMA foreign_key_check").use { cursor ->
                assertTrue("All restored personal-data foreign keys must remain valid", !cursor.moveToFirst())
            }
        } finally {
            db.close()
        }
    }

}
