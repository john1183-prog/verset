package com.johndev.verset.repository

import androidx.room.withTransaction
import com.johndev.verset.data.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

data class SearchResult(
    val verses: List<Verse>,
    val totalCount: Int,
    val correctedWords: Map<String, String> = emptyMap()
)

/**
 * The repository is the boundary between the normalized v2 schema and the
 * current UI projections. No screen receives Room entities directly.
 */
class BibleRepository(private val db: AppDatabase) {
    fun booksFlow(): Flow<List<BookMeta>> = db.bookDao().booksForCanon()
    fun chapterFlow(bookIndex: Int, chapter: Int): Flow<List<Verse>> =
        db.verseDao().versesInChapter(bookIndex, chapter)

    /**
     * Streams source-authored edges only after this process has verified the
     * installed optional pack. A persisted isVerified flag records successful
     * installation, not completion of the current process's integrity check.
     */
    fun crossReferencesForPassage(passageKey: String): Flow<List<CrossReferenceView>> =
        combine(
            db.resourceGraphDao().crossReferencesForPassage(passageKey),
            CrossReferenceLoadState.status
        ) { references, status ->
            if (status.phase == CrossReferencePackPhase.INSTALLED) references else emptyList()
        }

    /** Returns a bounded keyset page of source-authored cross-reference edges for Explore. */
    suspend fun exploreCrossReferencePage(
        limit: Int = 51,
        after: ExploreCrossReferenceCursor? = null
    ): List<ExploreCrossReferenceView> {
        val boundedLimit = limit.coerceIn(1, 101)
        val dao = db.resourceGraphDao()
        return if (after == null) {
            // The first page has no cursor; offset zero is cheap and avoids an
            // OR predicate that could weaken the deep-page keyset query plan.
            dao.exploreCrossReferencePage(limit = boundedLimit, offset = 0)
        } else {
            dao.exploreCrossReferencePageAfter(
                limit = boundedLimit,
                afterBookOrder = after.sourceBookIndex,
                afterChapter = after.sourceChapter,
                afterVerse = after.sourceVerse,
                afterSourceKey = after.sourceRecordKey,
                afterTargetKey = after.targetSortKey,
                afterRelationshipId = after.relationshipId
            )
        }
    }

    /** Streams one verified book in canonical chapter/verse order for continuous reading. */
    fun bookFlow(bookIndex: Int): Flow<List<Verse>> =
        db.verseDao().versesInBook(bookIndex)

    suspend fun chapterOnce(bookIndex: Int, chapter: Int): List<Verse> =
        db.verseDao().versesInChapterOnce(bookIndex, chapter)

    suspend fun getVerse(bookIndex: Int, chapter: Int, verse: Int): Verse? =
        db.verseDao().byReference(bookIndex, chapter, verse)

    fun tagsFlow(): Flow<List<Tag>> = db.tagDao().allTags()
    fun entriesForTag(tagId: Long): Flow<List<VerseTagEntry>> = db.entryDao().entriesForTag(tagId)
    fun entriesForVerse(verseId: Long): Flow<List<VerseTagEntry>> = db.entryDao().entriesForVerse(verseId)
    fun taggedVerseIds(): Flow<List<Long>> = db.entryDao().taggedVerseIds()
    fun allEntriesFlow(): Flow<List<VerseTagEntry>> = db.entryDao().allEntriesFlow()
    fun dailyVerseEntryFlow(seed: Long): Flow<DailyVerseSelection> =
        db.entryDao().dailyVerseInvalidationFlow().map {
            DailyVerseSelection(
                db.withTransaction {
                    val count = db.entryDao().eligibleDailyVerseCount()
                    if (count <= 0) null
                    else db.entryDao().dailyVerseEntryAt(Random(seed).nextInt(count))
                }
            )
        }

    fun historyFlow(): Flow<List<ReadingHistoryEntry>> = db.historyDao().recentFlow()

    suspend fun recordChapterView(bookIndex: Int, book: String, chapter: Int) {
        db.withTransaction {
            val now = System.currentTimeMillis()
            val bookKey = BibleResourceIds.KJV_BOOK_KEYS.getOrNull(bookIndex)
                ?: error("Invalid KJV book index: $bookIndex")
            val key = "chapter:${BibleResourceIds.KJV_EDITION}:$bookKey:$chapter"
            val existing = db.studyTargetDao().byKey(key)
            val targetId = existing?.id ?: db.studyTargetDao().insert(
                StudyTargetEntity(
                    targetKey = key,
                    targetType = "chapter",
                    referenceSnapshot = "$book $chapter",
                    bookKey = bookKey,
                    bookIndexSnapshot = bookIndex,
                    bookNameSnapshot = book,
                    chapterLabel = chapter.toString(),
                    createdAt = now,
                    updatedAt = now
                )
            ).let { inserted ->
                if (inserted > 0) inserted else db.studyTargetDao().byKey(key)?.id
                    ?: error("Could not create reading history target")
            }
            db.historyDao().insertEvent(
                ReadingEventEntity(
                    targetId = targetId,
                    bookIndexSnapshot = bookIndex,
                    bookNameSnapshot = book,
                    chapterLabel = chapter.toString(),
                    openedAt = now
                )
            )
        }
    }

    suspend fun clearHistory() {
        db.withTransaction {
            val formerTargetIds = db.historyDao().targetIds()
            db.historyDao().clearAll()
            formerTargetIds.forEach { targetId ->
                db.studyTargetDao().deleteIfUnreferenced(targetId)
            }
        }
    }

    suspend fun searchVerses(
        query: String,
        bookIndex: Int? = null,
        limit: Int = 2000,
        offset: Int = 0
    ): SearchResult {
        val raw = query.trim()
        if (raw.isEmpty()) return SearchResult(emptyList(), 0)

        val quoted = raw.length >= 2 && raw.first() == '"' && raw.last() == '"'
        val source = if (quoted) raw.substring(1, raw.length - 1) else raw
        val tokens = Regex("[\\p{L}\\p{N}]+")
            .findAll(source.lowercase(Locale.ROOT))
            .map { it.value }
            .toList()
        if (tokens.isEmpty()) return SearchResult(emptyList(), 0)

        var searchTokens = tokens
        var match = buildFtsMatch(searchTokens, quoted)
        var count = db.verseDao().countSearch(match, bookIndex)
        var corrections: Map<String, String> = emptyMap()

        // Preserve the old typo-help behaviour without loading every verse into RAM.
        // Suggestions are looked up in the SQL-indexed dictionary built at import time.
        if (count == 0 && !quoted) {
            val correctionMap = linkedMapOf<String, String>()
            for (token in tokens.distinct()) {
                val suggestion = closestIndexedWord(token)
                if (suggestion != null) correctionMap[token] = suggestion
            }

            if (correctionMap.isNotEmpty()) {
                val corrected = tokens.map { correctionMap[it] ?: it }
                val correctedMatch = buildFtsMatch(corrected, quoted = false)
                val correctedCount = db.verseDao().countSearch(correctedMatch, bookIndex)
                if (correctedCount > 0) {
                    searchTokens = corrected
                    match = correctedMatch
                    count = correctedCount
                    corrections = correctionMap
                }
            }
        }

        if (count == 0) return SearchResult(emptyList(), 0, corrections)
        val safeLimit = limit.coerceIn(1, 500)
        val safeOffset = offset.coerceAtLeast(0)
        val results = db.verseDao().search(match, bookIndex, safeLimit, safeOffset)
        return SearchResult(results, count, corrections)
    }

    private fun buildFtsMatch(tokens: List<String>, quoted: Boolean): String =
        if (quoted) "\"" + tokens.joinToString(" ") + "\""
        else tokens.joinToString(" AND ") { token -> "\"$token\"" }

    private suspend fun closestIndexedWord(word: String): String? {
        if (word.length < 3 || db.surfaceTermDao().contains(BibleResourceIds.KJV_RESOURCE, word)) return null
        val maxDistance = if (word.length <= 4) 1 else 2
        val candidateDao = db.surfaceTermDao()
        val initial = word.first().toString()
        val minLength = (word.length - maxDistance).coerceAtLeast(2)
        val maxLength = word.length + maxDistance
        // Keep a large same-initial group from consuming the entire candidate
        // budget. First-letter substitutions are common, so reserve half the
        // bounded pool for candidates beginning with another character.
        val candidates = (
            candidateDao.candidatesWithInitial(
                resourceId = BibleResourceIds.KJV_RESOURCE,
                initial = initial,
                wordLength = word.length,
                minLength = minLength,
                maxLength = maxLength,
                limit = 256
            ) + candidateDao.candidatesWithOtherInitials(
                resourceId = BibleResourceIds.KJV_RESOURCE,
                initial = initial,
                wordLength = word.length,
                minLength = minLength,
                maxLength = maxLength,
                limit = 256
            )
        ).distinct()

        var best: String? = null
        var bestDistance = maxDistance + 1
        for (candidate in candidates) {
            val distance = levenshteinDistance(word, candidate, maxDistance)
            if (distance < bestDistance) {
                best = candidate
                bestDistance = distance
                if (distance == 1) break
            }
        }
        return best?.takeIf { bestDistance in 1..maxDistance }
    }

    /** Two-row bounded Levenshtein. Memory is O(min(a.length, b.length)). */
    /** Two-row bounded Levenshtein. Memory is O(min(a.length, b.length)). */
    private fun levenshteinDistance(inputA: String, inputB: String, cutoff: Int): Int {
        var a = inputA
        var b = inputB
        if (a.length < b.length) {
            val swap = a
            a = b
            b = swap
        }
        if (kotlin.math.abs(a.length - b.length) > cutoff) return cutoff + 1

        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            var rowMinimum = current[0]
            for (j in 1..b.length) {
                current[j] = if (a[i - 1] == b[j - 1]) {
                    previous[j - 1]
                } else {
                    1 + minOf(previous[j - 1], previous[j], current[j - 1])
                }
                rowMinimum = minOf(rowMinimum, current[j])
            }
            if (rowMinimum > cutoff) return cutoff + 1
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }

    suspend fun getOrCreateTag(name: String, colorHex: String = "#4A6FA5"): Tag {
        val displayName = normalizeDisplayName(name)
        require(displayName.isNotBlank()) { "Tag name cannot be empty" }
        val normalized = normalizeTag(displayName)

        return db.withTransaction {
            db.tagDao().byNormalizedName(normalized)?.toTag()?.let { return@withTransaction it }

            val now = System.currentTimeMillis()
            val stableId = UUID.randomUUID().toString()
            db.tagDao().insert(
                TagEntity(
                    stableId = stableId,
                    name = displayName,
                    normalizedName = normalized,
                    colorHex = colorHex,
                    createdAt = now,
                    updatedAt = now
                )
            )
            db.tagDao().byNormalizedName(normalized)?.toTag()
                ?: error("Tag insert did not produce a row")
        }
    }

    suspend fun deleteTag(tag: Tag) {
        db.withTransaction {
            val targetIds = db.tagAssignmentDao().targetIdsForTag(tag.id)
            db.tagDao().deleteById(tag.id)
            targetIds.distinct().forEach { targetId ->
                db.studyTargetDao().deleteIfUnreferenced(targetId)
            }
        }
    }

    suspend fun updateTag(tag: Tag) {
        val displayName = normalizeDisplayName(tag.name)
        require(displayName.isNotBlank()) { "Tag name cannot be empty" }
        val existing = db.tagDao().byId(tag.id) ?: return
        db.tagDao().update(
            existing.copy(
                name = displayName,
                normalizedName = normalizeTag(displayName),
                colorHex = tag.colorHex,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    /** Reassigns classifications without touching the independent study notes. */
    suspend fun mergeTag(sourceTag: Tag, targetTag: Tag) {
        if (sourceTag.id == targetTag.id) return
        db.withTransaction {
            val formerTargetIds = db.tagAssignmentDao().targetIdsForTag(sourceTag.id)
            db.tagAssignmentDao().moveAssignments(sourceTag.id, targetTag.id)
            db.tagAssignmentDao().deleteForTag(sourceTag.id)
            db.tagDao().deleteById(sourceTag.id)
            formerTargetIds.distinct().forEach { targetId ->
                db.studyTargetDao().deleteIfUnreferenced(targetId)
            }
        }
    }

    suspend fun saveEntry(verse: Verse, tagId: Long, note: String) {
        db.withTransaction {
            val now = System.currentTimeMillis()
            val targetKey = verse.passageKey.ifBlank {
                "legacy-kjv:${verse.bookIndex}:${verse.chapter}:${verse.verse}"
            }
            val bookKey = BibleResourceIds.KJV_BOOK_KEYS.getOrNull(verse.bookIndex)
            val current = db.studyTargetDao().byKey(targetKey)
            val targetId = current?.id ?: db.studyTargetDao().insert(
                StudyTargetEntity(
                    targetKey = targetKey,
                    targetType = "passage",
                    referenceSnapshot = "${verse.book} ${verse.chapter}:${verse.verse}",
                    textSnapshot = verse.text,
                    editionId = BibleResourceIds.KJV_EDITION,
                    referenceSchemeId = BibleResourceIds.KJV_REFERENCE_SCHEME,
                    bookKey = bookKey,
                    bookIndexSnapshot = verse.bookIndex,
                    bookNameSnapshot = verse.book,
                    chapterLabel = verse.chapter.toString(),
                    startVerseLabel = verse.verse.toString(),
                    legacyReferenceId = verse.id,
                    createdAt = now,
                    updatedAt = now
                )
            ).let { inserted ->
                if (inserted > 0) inserted else db.studyTargetDao().byKey(targetKey)?.id
                    ?: error("Could not create study target")
            }

            db.tagAssignmentDao().insert(
                TagAssignmentEntity(
                    targetId = targetId,
                    tagId = tagId,
                    createdAt = now
                )
            )

            if (note.isNotBlank()) {
                val existingNote = db.studyNoteDao().latestForTarget(targetId)
                if (existingNote != null) {
                    db.studyNoteDao().update(existingNote.copy(body = note, updatedAt = now))
                } else {
                    val noteId = UUID.randomUUID().toString()
                    db.studyNoteDao().insert(
                        StudyNoteEntity(
                            noteId = noteId,
                            title = "",
                            body = note,
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                    db.studyNoteDao().linkTarget(NoteTargetEntity(noteId, targetId))
                }
            }
        }
    }

    suspend fun updateEntry(entry: VerseTagEntry) {
        db.withTransaction {
            val targetId = db.studyTargetDao().targetIdForAssignment(entry.id) ?: return@withTransaction
            val now = System.currentTimeMillis()
            val existing = db.studyNoteDao().latestForTarget(targetId)
            if (existing == null) {
                val noteId = UUID.randomUUID().toString()
                db.studyNoteDao().insert(
                    StudyNoteEntity(noteId, "", entry.note, now, now)
                )
                db.studyNoteDao().linkTarget(NoteTargetEntity(noteId, targetId))
            } else {
                db.studyNoteDao().update(existing.copy(body = entry.note, updatedAt = now))
            }
        }
    }

    /** Removing a tag assignment does not delete notes attached to the passage. */
    suspend fun deleteEntry(entry: VerseTagEntry) {
        db.withTransaction {
            val targetId = db.studyTargetDao().targetIdForAssignment(entry.id)
                ?: return@withTransaction
            db.tagAssignmentDao().deleteById(entry.id)
            db.studyTargetDao().deleteIfUnreferenced(targetId)
        }
    }

    private fun normalizeDisplayName(value: String): String =
        value.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.joinToString(" ") { word ->
            word.replaceFirstChar { first ->
                if (first.isLowerCase()) first.titlecase(Locale.ROOT) else first.toString()
            }
        }

    private fun normalizeTag(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    private fun TagEntity.toTag(): Tag =
        Tag(id = id, name = name, colorHex = colorHex, createdAt = createdAt, stableId = stableId)


}
