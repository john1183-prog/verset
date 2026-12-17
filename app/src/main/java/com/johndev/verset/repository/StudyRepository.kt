package com.johndev.verset.repository

import androidx.room.withTransaction
import com.johndev.verset.data.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.util.Locale
import java.util.UUID

/**
 * Application boundary for personal study records.
 *
 * Study targets retain their own reference and text snapshots. Notes,
 * bookmarks, highlights, collections and personal links therefore do not
 * depend on the continued installation of a Bible resource.
 */
data class StudyTargetInput(
    val targetKey: String,
    val targetType: String,
    val referenceSnapshot: String,
    val textSnapshot: String? = null,
    val editionId: String? = null,
    val referenceSchemeId: String? = null,
    val bookKey: String? = null,
    val bookIndexSnapshot: Int? = null,
    val bookNameSnapshot: String? = null,
    val chapterLabel: String? = null,
    val startVerseLabel: String? = null
) {
    companion object {
        /** Builds a persistent target from a loaded KJV passage without using its temporary numeric UI ID. */
        fun fromVerse(verse: Verse): StudyTargetInput {
            require(verse.passageKey.isNotBlank()) {
                "A passage must have a stable key before it can be saved to personal study."
            }
            return StudyTargetInput(
                targetKey = verse.passageKey,
                targetType = "passage",
                referenceSnapshot = "${verse.book} ${verse.chapter}:${verse.verse}",
                textSnapshot = verse.text,
                editionId = BibleResourceIds.KJV_EDITION,
                referenceSchemeId = BibleResourceIds.KJV_REFERENCE_SCHEME,
                bookKey = BibleResourceIds.KJV_BOOK_KEYS.getOrNull(verse.bookIndex)
                    ?: error("Verse has an invalid KJV book index."),
                bookIndexSnapshot = verse.bookIndex,
                bookNameSnapshot = verse.book,
                chapterLabel = verse.chapter.toString(),
                startVerseLabel = verse.verse.toString()
            )
        }

        /**
         * Saves a printed surface word in its passage context. This deliberately
         * does not claim a lemma, Strong's number, morphology, or lexical meaning.
         */
        fun fromSurfaceWord(verse: Verse, word: String): StudyTargetInput {
            require(word.matches(Regex("[\\p{L}\\p{N}]+"))) {
                "A surface word must contain only letters or numbers."
            }
            require(Regex("[\\p{L}\\p{N}]+").findAll(verse.text)
                .any { it.value.equals(word, ignoreCase = true) }) {
                "The selected word does not occur in the supplied passage."
            }
            val passage = fromVerse(verse)
            val normalizedWord = word.lowercase(Locale.ROOT)
            return passage.copy(
                targetKey = "surface-word:${verse.passageKey}:$normalizedWord",
                targetType = "surface_word",
                referenceSnapshot = passage.referenceSnapshot,
                textSnapshot = "Surface word: $word"
            )
        }
    }
}

/** Complete snapshot. Every update must state which context should be retained or cleared. */
data class WorkspaceStateInput(
    val activeDestination: String,
    val activeEditionId: String?,
    val exploreView: String,
    val searchQuery: String?,
    val searchScope: String,
    val searchOpen: Boolean,
    val inspectorTarget: StudyTargetInput?,
    val inspectorExpanded: Boolean
)

class StudyRepository(private val db: AppDatabase) {
    fun notesFlow(): Flow<List<StudyNoteView>> = db.studyNoteDao().allViewsFlow()
    fun bookmarksFlow(): Flow<List<BookmarkView>> = db.bookmarkDao().allFlow()
    fun bookmarkExistsFlow(targetKey: String): Flow<Boolean> =
        db.bookmarkDao().existsForTargetKeyFlow(targetKey)
    fun highlightsFlow(): Flow<List<HighlightView>> = db.highlightDao().allFlow()
    fun collectionsFlow(): Flow<List<CollectionView>> = db.studyCollectionDao().allFlow()
    fun collectionItemsFlow(collectionId: String): Flow<List<CollectionItemView>> =
        db.studyCollectionDao().itemsFlow(collectionId)
    fun personalRelationshipsFlow(): Flow<List<PersonalRelationshipView>> =
        db.personalRelationshipDao().allFlow()

    fun sessionsFlow(): Flow<List<StudySessionView>> = db.studySessionDao().allFlow()
    fun tagsFlow(): Flow<List<Tag>> = db.tagDao().allTags()
    fun entriesForTarget(targetKey: String): Flow<List<VerseTagEntry>> =
        db.entryDao().entriesForTarget(targetKey)
    fun taggedTargetKeysFlow(): Flow<List<String>> =
        db.tagAssignmentDao().taggedTargetKeysFlow()
    fun taggedTargetKeysForTargetsFlow(targetKeys: List<String>): Flow<List<String>> =
        if (targetKeys.isEmpty()) flowOf(emptyList())
        else db.tagAssignmentDao().taggedTargetKeysForTargetsFlow(targetKeys)

    fun highlightsForTargetsFlow(targetKeys: List<String>): Flow<List<HighlightView>> =
        if (targetKeys.isEmpty()) flowOf(emptyList())
        else db.highlightDao().forTargetsFlow(targetKeys)

    suspend fun getOrCreateTag(name: String, colorHex: String = "#4A6FA5"): Tag {
        val displayName = normalizeTagDisplayName(name)
        require(displayName.isNotBlank()) { "Tag name cannot be empty." }
        val normalized = displayName.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        return db.withTransaction {
            db.tagDao().byNormalizedName(normalized)?.let { return@withTransaction it.toTag() }
            val now = System.currentTimeMillis()
            db.tagDao().insert(
                TagEntity(
                    stableId = UUID.randomUUID().toString(),
                    name = displayName,
                    normalizedName = normalized,
                    colorHex = colorHex,
                    createdAt = now,
                    updatedAt = now
                )
            )
            db.tagDao().byNormalizedName(normalized)?.toTag()
                ?: error("Tag could not be persisted.")
        }
    }

    suspend fun saveTagAssignment(target: StudyTargetInput, tagId: Long, note: String = "") {
        val now = System.currentTimeMillis()
        db.withTransaction {
            check(db.tagDao().byId(tagId) != null) { "Tag does not exist." }
            val targetId = ensureTarget(target, now)
            db.tagAssignmentDao().insert(
                TagAssignmentEntity(targetId = targetId, tagId = tagId, createdAt = now)
            )
            if (note.isNotBlank()) {
                val existingNote = db.studyNoteDao().latestForTarget(targetId)
                if (existingNote != null) {
                    db.studyNoteDao().update(existingNote.copy(body = note.trim(), updatedAt = now))
                } else {
                    val noteId = UUID.randomUUID().toString()
                    db.studyNoteDao().insert(StudyNoteEntity(noteId, "", note.trim(), now, now))
                    db.studyNoteDao().linkTarget(NoteTargetEntity(noteId, targetId))
                }
            }
        }
    }

    /** The last meaningful workspace state to restore when a saved session is resumed. */
    fun workspaceStateFlow(sessionId: String): Flow<WorkspaceStateView?> =
        db.studyWorkspaceStateDao().stateFlow(sessionId)

    suspend fun updateWorkspaceState(sessionId: String, state: WorkspaceStateInput) {
        require(state.activeDestination in WORKSPACE_DESTINATIONS) {
            "Unsupported workspace destination."
        }
        require(state.activeEditionId == null || state.activeEditionId.isNotBlank()) {
            "Active edition ID cannot be blank."
        }
        require(state.exploreView in EXPLORE_VIEWS) { "Unsupported Explore view." }
        require(state.searchScope in SEARCH_SCOPES) { "Unsupported search scope." }
        require(state.searchQuery == null || state.searchQuery.length <= MAX_SEARCH_QUERY_LENGTH) {
            "Saved search query is too long."
        }
        require(!state.inspectorExpanded || state.inspectorTarget != null) {
            "An expanded inspector must have a selected target."
        }

        val now = System.currentTimeMillis()
        db.withTransaction {
            val session = db.studySessionDao().byId(sessionId)
                ?: error("Study session does not exist.")
            val previousInspectorTargetId = db.studyWorkspaceStateDao().inspectorTargetId(sessionId)
            val inspectorTargetId = state.inspectorTarget?.let { ensureTarget(it, now) }
            db.studyWorkspaceStateDao().upsert(
                StudyWorkspaceStateEntity(
                    sessionId = sessionId,
                    activeDestination = state.activeDestination,
                    activeEditionId = state.activeEditionId,
                    exploreView = state.exploreView,
                    searchQuery = state.searchQuery,
                    searchScope = state.searchScope,
                    searchOpen = state.searchOpen,
                    inspectorTargetId = inspectorTargetId,
                    inspectorExpanded = state.inspectorExpanded,
                    updatedAt = now
                )
            )
            db.studySessionDao().update(session.copy(updatedAt = now))
            previousInspectorTargetId
                ?.takeIf { it != inspectorTargetId }
                ?.let { reclaimTargets(listOf(it)) }
        }
    }

    fun sessionTargetsFlow(sessionId: String): Flow<List<SessionTargetView>> =
        db.studySessionDao().targetsFlow(sessionId)

    fun readingPositionFlow(
        editionId: String,
        sessionId: String? = null
    ): Flow<ReadingPositionEntity?> =
        db.readingPositionDao().positionFlow(editionId, sessionId ?: DEFAULT_READING_SCOPE)

    fun readingPositionSnapshotFlow(
        editionId: String,
        sessionId: String? = null
    ): Flow<ReadingPositionSnapshot?> =
        db.readingPositionDao().positionSnapshotFlow(editionId, sessionId ?: DEFAULT_READING_SCOPE)

    suspend fun saveReadingPosition(
        editionId: String,
        target: StudyTargetInput,
        readingMode: String,
        scrollOffset: Float,
        sessionId: String? = null
    ) {
        require(editionId.isNotBlank()) { "Edition ID cannot be empty." }
        require(readingMode in READING_MODES) { "Unsupported reading mode." }
        require(scrollOffset.isFinite() && scrollOffset >= 0f) { "Scroll offset must be finite and non-negative." }
        require(target.editionId == null || target.editionId == editionId) {
            "Reading position target belongs to a different edition."
        }
        val now = System.currentTimeMillis()
        db.withTransaction {
            val scopeKey = sessionId ?: DEFAULT_READING_SCOPE
            val previousPosition = db.readingPositionDao().byScope(editionId, scopeKey)
            val targetId = ensureTarget(target, now)

            // The current reading pointer is separate from the user's curated
            // session passage list. Scrolling must never append every verse to
            // session_targets.
            if (sessionId != null) {
                val session = db.studySessionDao().byId(sessionId)
                    ?: error("Study session does not exist.")
                db.studySessionDao().update(
                    session.copy(currentTargetId = targetId, updatedAt = now)
                )
            }

            db.readingPositionDao().upsert(
                ReadingPositionEntity(
                    editionId = editionId,
                    scopeKey = scopeKey,
                    targetId = targetId,
                    readingMode = readingMode,
                    scrollOffset = scrollOffset,
                    sessionId = sessionId,
                    updatedAt = now
                )
            )

            // A target is only discarded after both active pointers move, and
            // only when no saved study record or history entry still uses it.
            previousPosition?.targetId
                ?.takeIf { it != targetId }
                ?.let { db.studyTargetDao().deleteIfUnreferenced(it) }
        }
    }

    suspend fun clearReadingPosition(editionId: String, sessionId: String? = null) {
        db.withTransaction {
            val scopeKey = sessionId ?: DEFAULT_READING_SCOPE
            val previous = db.readingPositionDao().byScope(editionId, scopeKey)
            db.readingPositionDao().delete(editionId, scopeKey)
            if (sessionId != null && previous != null) {
                val session = db.studySessionDao().byId(sessionId)
                if (session?.currentTargetId == previous.targetId) {
                    db.studySessionDao().update(
                        session.copy(
                            currentTargetId = db.readingPositionDao().latestTargetIdForSession(sessionId),
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            }
            previous?.let { db.studyTargetDao().deleteIfUnreferenced(it.targetId) }
        }
    }

    suspend fun createSession(
        title: String = "Untitled study",
        initialTarget: StudyTargetInput? = null
    ): String {
        val cleanTitle = title.trim().ifEmpty { "Untitled study" }
        val now = System.currentTimeMillis()
        val sessionId = UUID.randomUUID().toString()
        db.withTransaction {
            db.studySessionDao().pauseOtherActiveSessions(null, now)
            db.studySessionDao().insert(
                StudySessionEntity(sessionId, cleanTitle, SESSION_ACTIVE, null, now, now)
            )
            db.studyWorkspaceStateDao().upsert(
                StudyWorkspaceStateEntity(
                    sessionId = sessionId,
                    activeDestination = "read",
                    exploreView = "list",
                    searchScope = "all",
                    updatedAt = now
                )
            )
            if (initialTarget != null) setCurrentTargetInsideTransaction(sessionId, initialTarget, now)
        }
        return sessionId
    }

    suspend fun addTargetToSession(
        sessionId: String,
        target: StudyTargetInput,
        role: String = "context",
        note: String? = null
    ): Boolean {
        val cleanRole = role.trim().lowercase(Locale.ROOT)
        require(cleanRole.isNotBlank()) { "Session target role cannot be empty." }
        return db.withTransaction {
            val session = db.studySessionDao().byId(sessionId)
                ?: error("Study session does not exist.")
            val now = System.currentTimeMillis()
            val targetId = ensureTarget(target, now)
            if (db.studySessionDao().targetById(sessionId, targetId) != null) {
                return@withTransaction false
            }
            val inserted = db.studySessionDao().addTarget(
                SessionTargetEntity(
                    sessionId, targetId, cleanRole,
                    db.studySessionDao().nextPosition(sessionId),
                    note?.trim()?.takeIf { it.isNotEmpty() }
                )
            ) > 0
            if (inserted) {
                db.studySessionDao().update(session.copy(updatedAt = now))
            }
            inserted
        }
    }

    suspend fun setCurrentTarget(sessionId: String, target: StudyTargetInput) {
        db.withTransaction {
            setCurrentTargetInsideTransaction(sessionId, target, System.currentTimeMillis())
        }
    }

    suspend fun setSessionStatus(sessionId: String, status: String) {
        val normalized = status.trim().lowercase(Locale.ROOT)
        require(normalized in SESSION_STATUSES) { "Unsupported study-session status." }
        db.withTransaction {
            val current = db.studySessionDao().byId(sessionId)
                ?: error("Study session does not exist.")
            val now = System.currentTimeMillis()
            if (normalized == SESSION_ACTIVE) {
                db.studySessionDao().pauseOtherActiveSessions(sessionId, now)
            }
            db.studySessionDao().update(current.copy(status = normalized, updatedAt = now))
        }
    }

    suspend fun pauseSession(sessionId: String) = setSessionStatus(sessionId, SESSION_PAUSED)

    suspend fun resumeSession(sessionId: String) = setSessionStatus(sessionId, SESSION_ACTIVE)

    suspend fun completeSession(sessionId: String) = setSessionStatus(sessionId, SESSION_COMPLETED)

    suspend fun removeTargetFromSession(sessionId: String, targetKey: String) {
        db.withTransaction {
            val session = db.studySessionDao().byId(sessionId) ?: return@withTransaction
            val target = db.studyTargetDao().byKey(targetKey) ?: return@withTransaction
            if (db.studySessionDao().targetById(sessionId, target.id) == null) return@withTransaction

            val now = System.currentTimeMillis()
            db.studySessionDao().removeTarget(sessionId, target.id)
            db.readingPositionDao().deleteForSessionTarget(sessionId, target.id)
            val currentTargetId = if (session.currentTargetId == target.id) {
                // If the removed focus was current, fall back to the most recent
                // reading position that remains in this session.
                db.readingPositionDao().latestTargetIdForSession(sessionId)
            } else {
                session.currentTargetId
            }
            db.studySessionDao().update(
                session.copy(currentTargetId = currentTargetId, updatedAt = now)
            )
            db.studyTargetDao().deleteIfUnreferenced(target.id)
        }
    }

    suspend fun renameSession(sessionId: String, title: String) {
        val normalized = normalizeName(title)
        require(normalized.length <= 120) { "Study session titles cannot exceed 120 characters." }
        db.withTransaction {
            val current = db.studySessionDao().byId(sessionId)
                ?: error("Study session does not exist.")
            db.studySessionDao().update(
                current.copy(title = normalized, updatedAt = System.currentTimeMillis())
            )
        }
    }

    suspend fun deleteSession(sessionId: String) {
        db.withTransaction {
            val session = db.studySessionDao().byId(sessionId) ?: return@withTransaction
            val formerTargetIds = (
                db.studySessionDao().targetIdsForSession(sessionId) +
                    db.readingPositionDao().targetIdsForSession(sessionId) +
                    listOfNotNull(session.currentTargetId)
                ).distinct()
            db.studySessionDao().delete(sessionId)
            formerTargetIds.forEach { targetId ->
                db.studyTargetDao().deleteIfUnreferenced(targetId)
            }
        }
    }

    private suspend fun setCurrentTargetInsideTransaction(
        sessionId: String,
        target: StudyTargetInput,
        now: Long
    ): Long {
        val session = db.studySessionDao().byId(sessionId)
            ?: error("Study session does not exist.")
        val targetId = ensureTarget(target, now)
        if (db.studySessionDao().targetById(sessionId, targetId) == null) {
            db.studySessionDao().addTarget(
                SessionTargetEntity(
                    sessionId, targetId, "focus",
                    db.studySessionDao().nextPosition(sessionId), null
                )
            )
        }
        db.studySessionDao().update(session.copy(currentTargetId = targetId, updatedAt = now))
        return targetId
    }

    private companion object {
        const val DEFAULT_READING_SCOPE = "default"
        const val MAX_SEARCH_QUERY_LENGTH = 512
        val WORKSPACE_DESTINATIONS = setOf("explore", "read", "library", "my_study")
        val EXPLORE_VIEWS = setOf("list", "graph")
        val SEARCH_SCOPES = setOf("all", "scripture", "notes", "library")
        const val SESSION_ACTIVE = "active"
        const val SESSION_PAUSED = "paused"
        const val SESSION_COMPLETED = "completed"
        val SESSION_STATUSES = setOf(SESSION_ACTIVE, SESSION_PAUSED, SESSION_COMPLETED)
        val READING_MODES = setOf("chapter", "continuous")
    }

    suspend fun createNote(title: String = "", body: String): String =
        createNote(emptyList(), title, body)

    suspend fun createNote(target: StudyTargetInput, title: String = "", body: String): String =
        createNote(listOf(target), title, body)

    suspend fun createNote(
        targets: List<StudyTargetInput>,
        title: String = "",
        body: String
    ): String {
        require(title.isNotBlank() || body.isNotBlank()) { "A note needs a title or body." }
        val distinctTargets = targets.distinctBy { it.targetKey }
        val now = System.currentTimeMillis()
        val noteId = UUID.randomUUID().toString()
        db.withTransaction {
            db.studyNoteDao().insert(StudyNoteEntity(noteId, title.trim(), body, now, now))
            distinctTargets.forEach { target ->
                val targetId = ensureTarget(target, now)
                db.studyNoteDao().linkTarget(NoteTargetEntity(noteId, targetId))
            }
        }
        return noteId
    }

    fun noteTargetsFlow(noteId: String): Flow<List<StudyNoteTargetView>> =
        db.studyNoteDao().targetsForNoteFlow(noteId)

    suspend fun linkNoteToTarget(noteId: String, target: StudyTargetInput) {
        db.withTransaction {
            check(db.studyNoteDao().byId(noteId) != null) { "Note does not exist." }
            val targetId = ensureTarget(target, System.currentTimeMillis())
            db.studyNoteDao().linkTarget(NoteTargetEntity(noteId, targetId))
        }
    }

    suspend fun unlinkNoteFromTarget(noteId: String, targetKey: String) {
        db.withTransaction {
            val target = db.studyTargetDao().byKey(targetKey) ?: return@withTransaction
            db.studyNoteDao().unlinkTarget(noteId, target.id)
            reclaimTargets(listOf(target.id))
        }
    }

    suspend fun updateNote(noteId: String, title: String, body: String) {
        require(title.isNotBlank() || body.isNotBlank()) { "A note needs a title or body." }
        db.withTransaction {
            val current = db.studyNoteDao().byId(noteId) ?: return@withTransaction
            db.studyNoteDao().update(
                current.copy(title = title.trim(), body = body, updatedAt = System.currentTimeMillis())
            )
        }
    }

    suspend fun deleteNote(noteId: String) {
        db.withTransaction {
            val targetIds = db.studyNoteDao().targetIdsForNote(noteId)
            db.studyNoteDao().deleteById(noteId)
            reclaimTargets(targetIds)
        }
    }

    suspend fun addBookmark(target: StudyTargetInput, label: String? = null): String {
        val now = System.currentTimeMillis()
        return db.withTransaction {
            val targetId = ensureTarget(target, now)
            val existing = db.bookmarkDao().byTarget(targetId)
            if (existing != null) return@withTransaction existing.bookmarkId
            val id = UUID.randomUUID().toString()
            db.bookmarkDao().insert(
                BookmarkEntity(id, targetId, label?.trim()?.takeIf { it.isNotEmpty() }, now)
            )
            db.bookmarkDao().byTarget(targetId)?.bookmarkId
                ?: error("Bookmark could not be persisted")
        }
    }

    suspend fun removeBookmark(targetKey: String) {
        db.withTransaction {
            val target = db.studyTargetDao().byKey(targetKey) ?: return@withTransaction
            db.bookmarkDao().deleteForTarget(target.id)
            reclaimTargets(listOf(target.id))
        }
    }

    suspend fun addHighlight(
        target: StudyTargetInput,
        selectedText: String,
        startOffset: Int? = null,
        endOffset: Int? = null,
        colorHex: String = "#FFF176"
    ): String {
        validateHighlight(selectedText, startOffset, endOffset, colorHex, target.textSnapshot)
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        db.withTransaction {
            val targetId = ensureTarget(target, now)
            db.highlightDao().insert(
                HighlightEntity(
                    id, targetId, selectedText, startOffset, endOffset,
                    colorHex.uppercase(Locale.ROOT), now, now
                )
            )
        }
        return id
    }

    suspend fun updateHighlight(
        highlightId: String,
        selectedText: String,
        startOffset: Int?,
        endOffset: Int?,
        colorHex: String
    ) {
        db.withTransaction {
            val current = db.highlightDao().byId(highlightId) ?: return@withTransaction
            val target = db.studyTargetDao().byId(current.targetId)
            validateHighlight(selectedText, startOffset, endOffset, colorHex, target?.textSnapshot)
            db.highlightDao().update(
                current.copy(
                    selectedText = selectedText,
                    startOffset = startOffset,
                    endOffset = endOffset,
                    colorHex = colorHex.uppercase(Locale.ROOT),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun removeHighlight(highlightId: String) {
        db.withTransaction {
            val highlight = db.highlightDao().byId(highlightId) ?: return@withTransaction
            db.highlightDao().deleteById(highlightId)
            reclaimTargets(listOf(highlight.targetId))
        }
    }

    suspend fun createCollection(name: String, description: String? = null): String {
        val normalized = normalizeName(name)
        val normalizedKey = normalized.lowercase(Locale.ROOT)
        val now = System.currentTimeMillis()
        return db.withTransaction {
            db.studyCollectionDao().byNormalizedName(normalizedKey)?.let {
                return@withTransaction it.collectionId
            }
            val id = UUID.randomUUID().toString()
            db.studyCollectionDao().insert(
                StudyCollectionEntity(
                    id, normalized, normalizedKey,
                    description?.trim()?.takeIf { it.isNotEmpty() }, now, now
                )
            )
            db.studyCollectionDao().byId(id)?.collectionId
                ?: error("Collection could not be persisted")
        }
    }

    /** Creates or reuses a collection and adds its first passage in one transaction. */
    suspend fun createCollectionWithTarget(name: String, target: StudyTargetInput): Boolean {
        val normalized = normalizeName(name)
        val normalizedKey = normalized.lowercase(Locale.ROOT)
        val now = System.currentTimeMillis()
        return db.withTransaction {
            val collection = db.studyCollectionDao().byNormalizedName(normalizedKey)
            val collectionId = if (collection != null) {
                collection.collectionId
            } else {
                val id = UUID.randomUUID().toString()
                db.studyCollectionDao().insert(
                    StudyCollectionEntity(id, normalized, normalizedKey, null, now, now)
                )
                db.studyCollectionDao().byId(id)?.collectionId
                    ?: error("Collection could not be persisted")
            }
            val targetId = ensureTarget(target, now)
            addTargetToCollectionInsideTransaction(collectionId, targetId, now)
        }
    }

    suspend fun renameCollection(collectionId: String, name: String, description: String?) {
        val normalized = normalizeName(name)
        val normalizedKey = normalized.lowercase(Locale.ROOT)
        db.withTransaction {
            val current = db.studyCollectionDao().byId(collectionId) ?: return@withTransaction
            val duplicate = db.studyCollectionDao().byNormalizedName(normalizedKey)
            check(duplicate == null || duplicate.collectionId == collectionId) {
                "A collection with this name already exists."
            }
            db.studyCollectionDao().update(
                current.copy(
                    name = normalized,
                    normalizedName = normalizedKey,
                    description = description?.trim()?.takeIf { it.isNotEmpty() },
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun deleteCollection(collectionId: String) {
        db.withTransaction {
            val targetIds = db.studyCollectionDao().targetIdsForCollection(collectionId)
            db.studyCollectionDao().deleteById(collectionId)
            reclaimTargets(targetIds)
        }
    }

    suspend fun addToCollection(collectionId: String, target: StudyTargetInput): Boolean {
        return db.withTransaction {
            check(db.studyCollectionDao().byId(collectionId) != null) {
                "Collection does not exist."
            }
            val now = System.currentTimeMillis()
            val targetId = ensureTarget(target, now)
            addTargetToCollectionInsideTransaction(collectionId, targetId, now)
        }
    }

    private suspend fun addTargetToCollectionInsideTransaction(
        collectionId: String,
        targetId: Long,
        now: Long
    ): Boolean {
        val inserted = db.studyCollectionDao().addItem(
            CollectionItemEntity(
                collectionId,
                targetId,
                db.studyCollectionDao().nextPosition(collectionId),
                now
            )
        ) > 0
        if (inserted) {
            db.studyCollectionDao().byId(collectionId)?.let { collection ->
                db.studyCollectionDao().update(collection.copy(updatedAt = now))
            }
        }
        return inserted
    }

    suspend fun removeFromCollection(collectionId: String, targetKey: String) {
        db.withTransaction {
            val target = db.studyTargetDao().byKey(targetKey) ?: return@withTransaction
            db.studyCollectionDao().removeItem(collectionId, target.id)
            reclaimTargets(listOf(target.id))
        }
    }

    suspend fun relate(
        source: StudyTargetInput,
        target: StudyTargetInput,
        relationshipType: String,
        note: String? = null
    ): String {
        val type = relationshipType.trim().lowercase(Locale.ROOT)
        require(type.isNotBlank()) { "Relationship type cannot be empty." }
        require(source.targetKey != target.targetKey) { "A target cannot be related to itself." }
        val now = System.currentTimeMillis()
        return db.withTransaction {
            val sourceId = ensureTarget(source, now)
            val targetId = ensureTarget(target, now)
            db.personalRelationshipDao().find(sourceId, targetId, type)?.let {
                return@withTransaction it.relationshipId
            }
            val id = UUID.randomUUID().toString()
            db.personalRelationshipDao().insert(
                PersonalRelationshipEntity(
                    id, sourceId, targetId, type,
                    note?.trim()?.takeIf { it.isNotEmpty() }, now, now
                )
            )
            db.personalRelationshipDao().find(sourceId, targetId, type)?.relationshipId
                ?: error("Personal relationship could not be persisted")
        }
    }

    suspend fun removeRelationship(relationshipId: String) {
        db.withTransaction {
            val targetIds = db.personalRelationshipDao().targetIdsForRelationship(relationshipId)
            db.personalRelationshipDao().deleteById(relationshipId)
            reclaimTargets(targetIds)
        }
    }

    /** Reclaim only targets whose final owning or navigational reference has been removed. */
    private suspend fun reclaimTargets(targetIds: Iterable<Long>) {
        targetIds.distinct().forEach { targetId ->
            db.studyTargetDao().deleteIfUnreferenced(targetId)
        }
    }

    private suspend fun ensureTarget(input: StudyTargetInput, now: Long): Long {
        require(input.targetKey.isNotBlank()) { "Target key cannot be empty." }
        require(input.targetType.isNotBlank()) { "Target type cannot be empty." }
        require(input.referenceSnapshot.isNotBlank()) { "Target reference cannot be empty." }
        db.studyTargetDao().byKey(input.targetKey)?.let { existing ->
            require(existing.targetType == input.targetType) {
                "Study target key is already used by a different target type."
            }
            require(
                existing.editionId == null || input.editionId == null ||
                    existing.editionId == input.editionId
            ) {
                "Study target key is already used by a different Bible edition."
            }
            require(
                existing.referenceSchemeId == null || input.referenceSchemeId == null ||
                    existing.referenceSchemeId == input.referenceSchemeId
            ) {
                "Study target key is already used by a different reference scheme."
            }

            // Stable identity can be discovered before all descriptive metadata is
            // available. Enrich missing snapshots later, but never overwrite an
            // existing snapshot or silently change its edition/reference scheme.
            val enriched = existing.copy(
                textSnapshot = existing.textSnapshot ?: input.textSnapshot,
                editionId = existing.editionId ?: input.editionId,
                referenceSchemeId = existing.referenceSchemeId ?: input.referenceSchemeId,
                bookKey = existing.bookKey ?: input.bookKey,
                bookIndexSnapshot = existing.bookIndexSnapshot ?: input.bookIndexSnapshot,
                bookNameSnapshot = existing.bookNameSnapshot ?: input.bookNameSnapshot,
                chapterLabel = existing.chapterLabel ?: input.chapterLabel,
                startVerseLabel = existing.startVerseLabel ?: input.startVerseLabel
            )
            if (enriched != existing) {
                db.studyTargetDao().update(enriched.copy(updatedAt = now))
            }
            return existing.id
        }

        val inserted = db.studyTargetDao().insert(
            StudyTargetEntity(
                targetKey = input.targetKey,
                targetType = input.targetType,
                referenceSnapshot = input.referenceSnapshot,
                textSnapshot = input.textSnapshot,
                editionId = input.editionId,
                referenceSchemeId = input.referenceSchemeId,
                bookKey = input.bookKey,
                bookIndexSnapshot = input.bookIndexSnapshot,
                bookNameSnapshot = input.bookNameSnapshot,
                chapterLabel = input.chapterLabel,
                startVerseLabel = input.startVerseLabel,
                createdAt = now,
                updatedAt = now
            )
        )
        return if (inserted > 0) inserted else db.studyTargetDao().byKey(input.targetKey)?.id
            ?: error("Study target could not be persisted")
    }

    private fun validateHighlight(
        selectedText: String,
        startOffset: Int?,
        endOffset: Int?,
        colorHex: String,
        textSnapshot: String?
    ) {
        require(selectedText.isNotBlank()) { "Highlighted text cannot be empty." }
        require((startOffset == null) == (endOffset == null)) {
            "Both selection offsets must be supplied together."
        }
        if (startOffset != null && endOffset != null) {
            require(startOffset >= 0 && endOffset > startOffset) { "Highlight offsets are invalid." }
            if (textSnapshot != null) {
                require(endOffset <= textSnapshot.length) { "Highlight offsets exceed the saved text." }
                require(textSnapshot.substring(startOffset, endOffset) == selectedText) {
                    "Selected text does not match the saved text at the supplied offsets."
                }
            }
        }
        require(colorHex.matches(Regex("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$"))) {
            "Highlight color must be a hex color."
        }
    }

    private fun normalizeTagDisplayName(value: String): String =
        value.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.joinToString(" ") { word ->
            word.replaceFirstChar { first ->
                if (first.isLowerCase()) first.titlecase(Locale.ROOT) else first.toString()
            }
        }

    private fun TagEntity.toTag(): Tag =
        Tag(id = id, name = name, colorHex = colorHex, createdAt = createdAt, stableId = stableId)

    private fun normalizeName(name: String): String {
        val normalized = name.trim().replace(Regex("\\s+"), " ")
        require(normalized.isNotBlank()) { "Collection name cannot be empty." }
        return normalized
    }
}
