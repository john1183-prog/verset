package com.johndev.verset.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ResourceDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertResource(resource: ResourceEntity)
    @Update
    suspend fun updateResource(resource: ResourceEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRelease(release: ResourceReleaseEntity)
    @Query("SELECT * FROM resource_releases WHERE releaseId = :releaseId LIMIT 1")
    suspend fun releaseById(releaseId: String): ResourceReleaseEntity?
    @Query("SELECT COUNT(*) FROM text_units WHERE resourceReleaseId = :releaseId")
    suspend fun textUnitCount(releaseId: String): Int
    @Update
    suspend fun updateRelease(release: ResourceReleaseEntity)
    @Query("SELECT EXISTS(SELECT 1 FROM resource_releases WHERE resourceId = :resourceId AND isActive = 1 AND isVerified = 1)")
    suspend fun hasActiveVerifiedRelease(resourceId: String): Boolean
    @Query("DELETE FROM resource_releases WHERE releaseId = :releaseId")
    suspend fun deleteRelease(releaseId: String)
    @Query("SELECT * FROM resource_releases WHERE resourceId = :resourceId")
    suspend fun releasesByResource(resourceId: String): List<ResourceReleaseEntity>

    /** Remove interrupted staging releases; verified releases are retained for rollback. */
    @Query("DELETE FROM resource_releases WHERE resourceId = :resourceId AND isVerified = 0")
    suspend fun deleteUnverifiedReleases(resourceId: String): Int

    @Query("UPDATE resource_releases SET isActive = 0 WHERE resourceId = :resourceId")
    suspend fun deactivateReleases(resourceId: String)

    @Query("SELECT * FROM resource_releases WHERE resourceId = :resourceId AND isActive = 1 AND isVerified = 1 LIMIT 1")
    suspend fun activeRelease(resourceId: String): ResourceReleaseEntity?
}

@Dao
interface BookDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBooks(books: List<BookEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCanonProfile(profile: CanonProfileEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCanonBooks(rows: List<CanonProfileBookEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAliases(rows: List<BookAliasEntity>)

    @Query("""
        SELECT b.sortOrder AS bookIndex, bk.name AS name, bk.testament AS testament, bk.chapterCount AS chapterCount
        FROM canon_profile_books b INNER JOIN books bk ON bk.bookKey = b.bookKey
        WHERE b.profileId = 'verset.canon.protestant-66' ORDER BY b.sortOrder ASC
    """)
    fun booksForCanon(): Flow<List<BookMeta>>

    @Query("""
        SELECT b.sortOrder AS bookIndex, bk.name AS name, bk.testament AS testament, bk.chapterCount AS chapterCount
        FROM canon_profile_books b INNER JOIN books bk ON bk.bookKey = b.bookKey
        WHERE b.profileId = 'verset.canon.protestant-66' ORDER BY b.sortOrder ASC
    """)
    suspend fun booksForCanonOnce(): List<BookMeta>
}

@Dao
interface VerseDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPassageAnchors(rows: List<PassageAnchorEntity>)

    @Query("SELECT id, stableKey FROM passage_anchors WHERE stableKey IN (:stableKeys)")
    suspend fun passageIdsByStableKeys(stableKeys: List<String>): List<PassageAnchorIdProjection>
    @Update
    suspend fun updatePassageAnchors(rows: List<PassageAnchorEntity>)
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTextUnits(rows: List<TextUnitEntity>)

    @Query("""
        SELECT pa.bookOrder * 1000000 + CAST(pa.chapterLabel AS INTEGER) * 1000 + CAST(pa.startVerseLabel AS INTEGER) AS id,
               pa.bookOrder AS bookIndex, b.name AS book,
               CAST(pa.chapterLabel AS INTEGER) AS chapter, CAST(pa.startVerseLabel AS INTEGER) AS verse,
               tu.text AS text, pa.stableKey AS passageKey
        FROM text_units tu
        INNER JOIN passage_anchors pa ON pa.id = tu.passageAnchorId
        INNER JOIN books b ON b.bookKey = pa.bookKey
        INNER JOIN bible_editions be ON be.editionId = pa.editionId
        INNER JOIN resource_releases rr ON rr.releaseId = tu.resourceReleaseId
        WHERE rr.isActive = 1 AND rr.isVerified = 1
          AND be.editionId = 'verset.edition.kjv-bundled'
          AND pa.bookOrder = :bookIndex
          AND tu.unitType = 'verse'
        ORDER BY CAST(pa.chapterLabel AS INTEGER), CAST(pa.startVerseLabel AS INTEGER)
    """)
    fun versesInBook(bookIndex: Int): Flow<List<Verse>>

    @Query("""
        SELECT pa.bookOrder * 1000000 + CAST(pa.chapterLabel AS INTEGER) * 1000 + CAST(pa.startVerseLabel AS INTEGER) AS id,
               pa.bookOrder AS bookIndex, b.name AS book,
               CAST(pa.chapterLabel AS INTEGER) AS chapter, CAST(pa.startVerseLabel AS INTEGER) AS verse,
               tu.text AS text, pa.stableKey AS passageKey
        FROM text_units tu
        INNER JOIN passage_anchors pa ON pa.id = tu.passageAnchorId
        INNER JOIN books b ON b.bookKey = pa.bookKey
        INNER JOIN bible_editions be ON be.editionId = pa.editionId
        INNER JOIN resource_releases rr ON rr.releaseId = tu.resourceReleaseId
        WHERE rr.isActive = 1 AND rr.isVerified = 1
          AND be.editionId = 'verset.edition.kjv-bundled'
          AND pa.bookOrder = :bookIndex AND pa.chapterLabel = CAST(:chapter AS TEXT)
          AND tu.unitType = 'verse'
        ORDER BY CAST(pa.startVerseLabel AS INTEGER) ASC
    """)
    fun versesInChapter(bookIndex: Int, chapter: Int): Flow<List<Verse>>

    @Query("""
        SELECT pa.bookOrder * 1000000 + CAST(pa.chapterLabel AS INTEGER) * 1000 + CAST(pa.startVerseLabel AS INTEGER) AS id,
               pa.bookOrder AS bookIndex, b.name AS book,
               CAST(pa.chapterLabel AS INTEGER) AS chapter, CAST(pa.startVerseLabel AS INTEGER) AS verse,
               tu.text AS text, pa.stableKey AS passageKey
        FROM text_units tu
        INNER JOIN passage_anchors pa ON pa.id = tu.passageAnchorId
        INNER JOIN books b ON b.bookKey = pa.bookKey
        INNER JOIN bible_editions be ON be.editionId = pa.editionId
        INNER JOIN resource_releases rr ON rr.releaseId = tu.resourceReleaseId
        WHERE rr.isActive = 1 AND rr.isVerified = 1
          AND be.editionId = 'verset.edition.kjv-bundled'
          AND pa.bookOrder = :bookIndex AND pa.chapterLabel = CAST(:chapter AS TEXT)
          AND tu.unitType = 'verse'
        ORDER BY CAST(pa.startVerseLabel AS INTEGER) ASC
    """)
    suspend fun versesInChapterOnce(bookIndex: Int, chapter: Int): List<Verse>

    @Query("""
        SELECT pa.bookOrder * 1000000 + CAST(pa.chapterLabel AS INTEGER) * 1000 + CAST(pa.startVerseLabel AS INTEGER) AS id,
               pa.bookOrder AS bookIndex, b.name AS book,
               CAST(pa.chapterLabel AS INTEGER) AS chapter, CAST(pa.startVerseLabel AS INTEGER) AS verse,
               tu.text AS text, pa.stableKey AS passageKey
        FROM text_units tu
        INNER JOIN passage_anchors pa ON pa.id = tu.passageAnchorId
        INNER JOIN books b ON b.bookKey = pa.bookKey
        INNER JOIN bible_editions be ON be.editionId = pa.editionId
        INNER JOIN resource_releases rr ON rr.releaseId = tu.resourceReleaseId
        WHERE rr.isActive = 1 AND rr.isVerified = 1
          AND be.editionId = 'verset.edition.kjv-bundled'
          AND pa.bookOrder = :bookIndex AND pa.chapterLabel = CAST(:chapter AS TEXT)
          AND pa.startVerseLabel = CAST(:verse AS TEXT) AND tu.unitType = 'verse'
        LIMIT 1
    """)
    suspend fun byReference(bookIndex: Int, chapter: Int, verse: Int): Verse?

    @Query("""
        SELECT pa.bookOrder * 1000000 + CAST(pa.chapterLabel AS INTEGER) * 1000 + CAST(pa.startVerseLabel AS INTEGER) AS id,
               pa.bookOrder AS bookIndex, b.name AS book,
               CAST(pa.chapterLabel AS INTEGER) AS chapter, CAST(pa.startVerseLabel AS INTEGER) AS verse,
               tu.text AS text, pa.stableKey AS passageKey
        FROM text_units_fts
        INNER JOIN text_units tu ON tu.id = text_units_fts.rowid
        INNER JOIN passage_anchors pa ON pa.id = tu.passageAnchorId
        INNER JOIN books b ON b.bookKey = pa.bookKey
        INNER JOIN bible_editions be ON be.editionId = pa.editionId
        INNER JOIN resource_releases rr ON rr.releaseId = tu.resourceReleaseId
        WHERE text_units_fts MATCH :matchQuery
          AND rr.isActive = 1 AND rr.isVerified = 1
          AND be.editionId = 'verset.edition.kjv-bundled'
          AND tu.unitType = 'verse' AND (:bookIndex IS NULL OR pa.bookOrder = :bookIndex)
        ORDER BY pa.bookOrder, CAST(pa.chapterLabel AS INTEGER), CAST(pa.startVerseLabel AS INTEGER)
        LIMIT :limit OFFSET :offset
    """)
    suspend fun search(matchQuery: String, bookIndex: Int?, limit: Int, offset: Int): List<Verse>

    @Query("""
        SELECT COUNT(*)
        FROM text_units_fts
        INNER JOIN text_units tu ON tu.id = text_units_fts.rowid
        INNER JOIN passage_anchors pa ON pa.id = tu.passageAnchorId
        INNER JOIN bible_editions be ON be.editionId = pa.editionId
        INNER JOIN resource_releases rr ON rr.releaseId = tu.resourceReleaseId
        WHERE text_units_fts MATCH :matchQuery AND rr.isActive = 1 AND rr.isVerified = 1
          AND be.editionId = 'verset.edition.kjv-bundled'
          AND tu.unitType = 'verse' AND (:bookIndex IS NULL OR pa.bookOrder = :bookIndex)
    """)
    suspend fun countSearch(matchQuery: String, bookIndex: Int?): Int

    @Query("SELECT COUNT(*) FROM text_units WHERE resourceReleaseId = :releaseId")
    suspend fun countForRelease(releaseId: String): Int

    @Query("""
        SELECT COUNT(*) FROM (
            SELECT bookKey, chapterLabel
            FROM passage_anchors
            WHERE editionId = :editionId
            GROUP BY bookKey, chapterLabel
        )
    """)
    suspend fun chapterCount(editionId: String): Int

    @Query("""
        SELECT COUNT(*) FROM (
            SELECT bookKey, chapterLabel,
                   MIN(CAST(startVerseLabel AS INTEGER)) AS firstVerse,
                   MAX(CAST(startVerseLabel AS INTEGER)) AS lastVerse,
                   COUNT(*) AS verseRows
            FROM passage_anchors
            WHERE editionId = :editionId
            GROUP BY bookKey, chapterLabel
            HAVING MIN(CAST(startVerseLabel AS INTEGER)) != 1
                OR MAX(CAST(startVerseLabel AS INTEGER)) != COUNT(*)
        )
    """)
    suspend fun malformedChapterCount(editionId: String): Int

    @Query("""
        SELECT COUNT(*) FROM (
            SELECT b.bookKey, b.chapterCount,
                   MIN(CAST(pa.chapterLabel AS INTEGER)) AS firstChapter,
                   MAX(CAST(pa.chapterLabel AS INTEGER)) AS lastChapter,
                   COUNT(DISTINCT pa.chapterLabel) AS actualChapters
            FROM canon_profile_books cpb
            INNER JOIN books b ON b.bookKey = cpb.bookKey
            LEFT JOIN passage_anchors pa
              ON pa.bookKey = b.bookKey
             AND pa.editionId = :editionId
            WHERE cpb.profileId = :canonProfileId
            GROUP BY b.bookKey, b.chapterCount
            HAVING COALESCE(MIN(CAST(pa.chapterLabel AS INTEGER)), 0) != 1
                OR COALESCE(MAX(CAST(pa.chapterLabel AS INTEGER)), 0) != b.chapterCount
                OR COUNT(DISTINCT pa.chapterLabel) != b.chapterCount
        )
    """)
    suspend fun malformedBookChapterCount(editionId: String, canonProfileId: String): Int
}

@Dao
interface TagDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(tag: TagEntity): Long
    @Query("SELECT id, stableId, name, normalizedName, colorHex, createdAt, updatedAt FROM tags ORDER BY name COLLATE NOCASE")
    fun allTags(): Flow<List<Tag>>
    @Query("SELECT * FROM tags WHERE normalizedName = :normalizedName LIMIT 1")
    suspend fun byNormalizedName(normalizedName: String): TagEntity?
    @Query("SELECT * FROM tags WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): TagEntity?
    @Update
    suspend fun update(tag: TagEntity)
    @Query("DELETE FROM tags WHERE id = :tagId")
    suspend fun deleteById(tagId: Long)
}

@Dao
interface StudyTargetDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(target: StudyTargetEntity): Long
    @Query("SELECT * FROM study_targets WHERE targetKey = :targetKey LIMIT 1")
    suspend fun byKey(targetKey: String): StudyTargetEntity?
    @Query("SELECT * FROM study_targets WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): StudyTargetEntity?
    @Update
    suspend fun update(target: StudyTargetEntity)
    @Query("SELECT targetId FROM tag_assignments WHERE id = :assignmentId LIMIT 1")
    suspend fun targetIdForAssignment(assignmentId: Long): Long?


    /**
     * Removes a transient target only when no user-authored or history record
     * still references it. The active reading-position and session pointers
     * must be moved first.
     */
    @Query("""
        DELETE FROM study_targets
        WHERE id = :targetId
          AND NOT EXISTS (SELECT 1 FROM note_targets WHERE targetId = :targetId)
          AND NOT EXISTS (SELECT 1 FROM tag_assignments WHERE targetId = :targetId)
          AND NOT EXISTS (SELECT 1 FROM bookmarks WHERE targetId = :targetId)
          AND NOT EXISTS (SELECT 1 FROM highlights WHERE targetId = :targetId)
          AND NOT EXISTS (SELECT 1 FROM collection_items WHERE targetId = :targetId)
          AND NOT EXISTS (SELECT 1 FROM reading_events WHERE targetId = :targetId)
          AND NOT EXISTS (SELECT 1 FROM reading_positions WHERE targetId = :targetId)
          AND NOT EXISTS (SELECT 1 FROM study_sessions WHERE currentTargetId = :targetId)
          AND NOT EXISTS (SELECT 1 FROM study_workspace_states WHERE inspectorTargetId = :targetId)
          AND NOT EXISTS (SELECT 1 FROM session_targets WHERE targetId = :targetId)
          AND NOT EXISTS (
              SELECT 1 FROM personal_relationships
              WHERE sourceTargetId = :targetId OR targetTargetId = :targetId
          )
    """)
    suspend fun deleteIfUnreferenced(targetId: Long): Int
}

@Dao
interface StudyNoteDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(note: StudyNoteEntity)

    @Update
    suspend fun update(note: StudyNoteEntity)

    @Query("SELECT * FROM study_notes WHERE noteId = :noteId LIMIT 1")
    suspend fun byId(noteId: String): StudyNoteEntity?

    @Query("SELECT targetId FROM note_targets WHERE noteId = :noteId")
    suspend fun targetIdsForNote(noteId: String): List<Long>

    @Query("DELETE FROM study_notes WHERE noteId = :noteId")
    suspend fun deleteById(noteId: String)

    @Query("""
        SELECT sn.noteId, sn.title, sn.body, sn.createdAt, sn.updatedAt,
               (SELECT COUNT(*) FROM note_targets nt WHERE nt.noteId = sn.noteId) AS targetCount,
               (SELECT GROUP_CONCAT(st.referenceSnapshot, ' • ')
                FROM note_targets nt
                INNER JOIN study_targets st ON st.id = nt.targetId
                WHERE nt.noteId = sn.noteId) AS targetReferences
        FROM study_notes sn
        ORDER BY sn.updatedAt DESC
    """)
    fun allViewsFlow(): Flow<List<StudyNoteView>>

    @Query("""
        SELECT st.id AS targetId, st.targetKey, st.targetType,
               st.referenceSnapshot, st.textSnapshot
        FROM note_targets nt
        INNER JOIN study_targets st ON st.id = nt.targetId
        WHERE nt.noteId = :noteId
        ORDER BY st.referenceSnapshot COLLATE NOCASE
    """)
    fun targetsForNoteFlow(noteId: String): Flow<List<StudyNoteTargetView>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun linkTarget(link: NoteTargetEntity): Long

    @Query("DELETE FROM note_targets WHERE noteId = :noteId AND targetId = :targetId")
    suspend fun unlinkTarget(noteId: String, targetId: Long)

    @Query("""
        SELECT sn.* FROM study_notes sn INNER JOIN note_targets nt ON nt.noteId = sn.noteId
        WHERE nt.targetId = :targetId
          AND (SELECT COUNT(*) FROM note_targets nt2 WHERE nt2.noteId = sn.noteId) = 1
        ORDER BY sn.updatedAt DESC LIMIT 1
    """)
    suspend fun latestForTarget(targetId: Long): StudyNoteEntity?
}

@Dao
interface TagAssignmentDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(assignment: TagAssignmentEntity): Long

    @Query("SELECT targetId FROM tag_assignments WHERE tagId = :tagId")
    suspend fun targetIdsForTag(tagId: Long): List<Long>
    @Query("UPDATE OR IGNORE tag_assignments SET tagId = :targetTagId WHERE tagId = :sourceTagId")
    suspend fun moveAssignments(sourceTagId: Long, targetTagId: Long)
    @Query("DELETE FROM tag_assignments WHERE tagId = :tagId")
    suspend fun deleteForTag(tagId: Long)
    @Query("DELETE FROM tag_assignments WHERE id = :assignmentId")
    suspend fun deleteById(assignmentId: Long)

    @Query("""
        SELECT DISTINCT st.targetKey
        FROM tag_assignments ta
        INNER JOIN study_targets st ON st.id = ta.targetId
        ORDER BY st.targetKey
    """)
    fun taggedTargetKeysFlow(): Flow<List<String>>

    @Query("""
        SELECT DISTINCT st.targetKey
        FROM tag_assignments ta
        INNER JOIN study_targets st ON st.id = ta.targetId
        WHERE st.targetType = 'passage'
          AND st.bookIndexSnapshot = :bookIndex
          AND (:chapter IS NULL OR st.chapterLabel = CAST(:chapter AS TEXT))
        ORDER BY st.targetKey
    """)
    fun taggedTargetKeysInReaderScopeFlow(bookIndex: Int, chapter: Int?): Flow<List<String>>
}

@Dao
interface VerseTagEntryDao {
    @Query("""
        SELECT ta.id AS id, COALESCE(st.legacyReferenceId, st.bookIndexSnapshot * 1000000 + CAST(COALESCE(st.chapterLabel, '0') AS INTEGER) * 1000 + CAST(COALESCE(st.startVerseLabel, '0') AS INTEGER), 0) AS verseId,
               COALESCE(st.bookNameSnapshot, '') AS book,
               CAST(COALESCE(st.chapterLabel, '0') AS INTEGER) AS chapter,
               CAST(COALESCE(st.startVerseLabel, '0') AS INTEGER) AS verse,
               COALESCE(st.textSnapshot, '') AS verseText, t.id AS tagId,
               COALESCE((SELECT sn.body FROM note_targets nt INNER JOIN study_notes sn ON sn.noteId = nt.noteId
                         WHERE nt.targetId = st.id ORDER BY sn.updatedAt DESC LIMIT 1), '') AS note,
               ta.createdAt AS createdAt,
               COALESCE((SELECT MAX(sn.updatedAt) FROM note_targets nt INNER JOIN study_notes sn ON sn.noteId = nt.noteId
                         WHERE nt.targetId = st.id), ta.createdAt) AS updatedAt,
               NULL AS remoteId, 0 AS dirty
        FROM tag_assignments ta INNER JOIN study_targets st ON st.id = ta.targetId
        INNER JOIN tags t ON t.id = ta.tagId ORDER BY ta.createdAt DESC
    """)
    fun allEntriesFlow(): Flow<List<VerseTagEntry>>

    /**
     * A cheap invalidation signal. The scalar subqueries touch every table used by
     * the daily-verse projection but stop after the first row in each table.
     */
    @Query("""
        SELECT
            (SELECT id FROM tag_assignments LIMIT 1) AS assignmentId,
            (SELECT id FROM study_targets LIMIT 1) AS targetId,
            (SELECT id FROM tags LIMIT 1) AS tagId,
            (SELECT noteId FROM study_notes LIMIT 1) AS noteId,
            (SELECT noteId FROM note_targets LIMIT 1) AS noteTargetId
    """)
    fun dailyVerseInvalidationFlow(): Flow<DailyVerseInvalidation>

    @Query("""
        SELECT COUNT(*)
        FROM tag_assignments ta
        INNER JOIN study_targets st ON st.id = ta.targetId
        INNER JOIN tags t ON t.id = ta.tagId
        WHERE st.targetType = 'passage'
          AND TRIM(COALESCE(st.bookNameSnapshot, '')) <> ''
          AND CAST(COALESCE(st.chapterLabel, '0') AS INTEGER) > 0
          AND CAST(COALESCE(st.startVerseLabel, '0') AS INTEGER) > 0
          AND TRIM(COALESCE(st.textSnapshot, '')) <> ''
    """)
    suspend fun eligibleDailyVerseCount(): Int

    @Query("""
        SELECT ta.id AS id,
               COALESCE(st.legacyReferenceId, st.bookIndexSnapshot * 1000000
                   + CAST(COALESCE(st.chapterLabel, '0') AS INTEGER) * 1000
                   + CAST(COALESCE(st.startVerseLabel, '0') AS INTEGER), 0) AS verseId,
               COALESCE(st.bookNameSnapshot, '') AS book,
               CAST(COALESCE(st.chapterLabel, '0') AS INTEGER) AS chapter,
               CAST(COALESCE(st.startVerseLabel, '0') AS INTEGER) AS verse,
               COALESCE(st.textSnapshot, '') AS verseText,
               t.id AS tagId,
               COALESCE((SELECT sn.body FROM note_targets nt
                         INNER JOIN study_notes sn ON sn.noteId = nt.noteId
                         WHERE nt.targetId = st.id ORDER BY sn.updatedAt DESC LIMIT 1), '') AS note,
               ta.createdAt AS createdAt,
               COALESCE((SELECT MAX(sn.updatedAt) FROM note_targets nt
                         INNER JOIN study_notes sn ON sn.noteId = nt.noteId
                         WHERE nt.targetId = st.id), ta.createdAt) AS updatedAt,
               NULL AS remoteId, 0 AS dirty
        FROM tag_assignments ta
        INNER JOIN study_targets st ON st.id = ta.targetId
        INNER JOIN tags t ON t.id = ta.tagId
        WHERE st.targetType = 'passage'
          AND TRIM(COALESCE(st.bookNameSnapshot, '')) <> ''
          AND CAST(COALESCE(st.chapterLabel, '0') AS INTEGER) > 0
          AND CAST(COALESCE(st.startVerseLabel, '0') AS INTEGER) > 0
          AND TRIM(COALESCE(st.textSnapshot, '')) <> ''
        ORDER BY ta.id ASC
        LIMIT 1 OFFSET :offset
    """)
    suspend fun dailyVerseEntryAt(offset: Int): VerseTagEntry?


    @Query("""
        SELECT ta.id AS id, COALESCE(st.legacyReferenceId, st.bookIndexSnapshot * 1000000 + CAST(COALESCE(st.chapterLabel, '0') AS INTEGER) * 1000 + CAST(COALESCE(st.startVerseLabel, '0') AS INTEGER), 0) AS verseId, COALESCE(st.bookNameSnapshot, '') AS book,
               CAST(COALESCE(st.chapterLabel, '0') AS INTEGER) AS chapter,
               CAST(COALESCE(st.startVerseLabel, '0') AS INTEGER) AS verse,
               COALESCE(st.textSnapshot, '') AS verseText, t.id AS tagId,
               COALESCE((SELECT sn.body FROM note_targets nt INNER JOIN study_notes sn ON sn.noteId = nt.noteId
                         WHERE nt.targetId = st.id ORDER BY sn.updatedAt DESC LIMIT 1), '') AS note,
               ta.createdAt AS createdAt,
               COALESCE((SELECT MAX(sn.updatedAt) FROM note_targets nt INNER JOIN study_notes sn ON sn.noteId = nt.noteId
                         WHERE nt.targetId = st.id), ta.createdAt) AS updatedAt,
               NULL AS remoteId, 0 AS dirty
        FROM tag_assignments ta INNER JOIN study_targets st ON st.id = ta.targetId
        INNER JOIN tags t ON t.id = ta.tagId
        WHERE ta.tagId = :tagId ORDER BY ta.createdAt DESC
    """)
    fun entriesForTag(tagId: Long): Flow<List<VerseTagEntry>>

    @Query("""
        SELECT ta.id AS id, COALESCE(st.legacyReferenceId, st.bookIndexSnapshot * 1000000 + CAST(COALESCE(st.chapterLabel, '0') AS INTEGER) * 1000 + CAST(COALESCE(st.startVerseLabel, '0') AS INTEGER), 0) AS verseId, COALESCE(st.bookNameSnapshot, '') AS book,
               CAST(COALESCE(st.chapterLabel, '0') AS INTEGER) AS chapter,
               CAST(COALESCE(st.startVerseLabel, '0') AS INTEGER) AS verse,
               COALESCE(st.textSnapshot, '') AS verseText, t.id AS tagId,
               COALESCE((SELECT sn.body FROM note_targets nt INNER JOIN study_notes sn ON sn.noteId = nt.noteId
                         WHERE nt.targetId = st.id ORDER BY sn.updatedAt DESC LIMIT 1), '') AS note,
               ta.createdAt AS createdAt,
               COALESCE((SELECT MAX(sn.updatedAt) FROM note_targets nt INNER JOIN study_notes sn ON sn.noteId = nt.noteId
                         WHERE nt.targetId = st.id), ta.createdAt) AS updatedAt,
               NULL AS remoteId, 0 AS dirty
        FROM tag_assignments ta INNER JOIN study_targets st ON st.id = ta.targetId
        INNER JOIN tags t ON t.id = ta.tagId
        WHERE st.legacyReferenceId = :verseId ORDER BY ta.createdAt DESC
    """)
    fun entriesForVerse(verseId: Long): Flow<List<VerseTagEntry>>

    @Query("""
        SELECT ta.id AS id, COALESCE(st.legacyReferenceId, st.bookIndexSnapshot * 1000000 + CAST(COALESCE(st.chapterLabel, '0') AS INTEGER) * 1000 + CAST(COALESCE(st.startVerseLabel, '0') AS INTEGER), 0) AS verseId,
               COALESCE(st.bookNameSnapshot, '') AS book,
               CAST(COALESCE(st.chapterLabel, '0') AS INTEGER) AS chapter,
               CAST(COALESCE(st.startVerseLabel, '0') AS INTEGER) AS verse,
               COALESCE(st.textSnapshot, '') AS verseText, t.id AS tagId,
               COALESCE((SELECT sn.body FROM note_targets nt INNER JOIN study_notes sn ON sn.noteId = nt.noteId
                         WHERE nt.targetId = st.id ORDER BY sn.updatedAt DESC LIMIT 1), '') AS note,
               ta.createdAt AS createdAt,
               COALESCE((SELECT MAX(sn.updatedAt) FROM note_targets nt INNER JOIN study_notes sn ON sn.noteId = nt.noteId
                         WHERE nt.targetId = st.id), ta.createdAt) AS updatedAt,
               NULL AS remoteId, 0 AS dirty
        FROM tag_assignments ta
        INNER JOIN study_targets st ON st.id = ta.targetId
        INNER JOIN tags t ON t.id = ta.tagId
        WHERE st.targetKey = :targetKey
        ORDER BY ta.createdAt DESC
    """)
    fun entriesForTarget(targetKey: String): Flow<List<VerseTagEntry>>

    @Query("SELECT DISTINCT legacyReferenceId FROM study_targets WHERE legacyReferenceId IS NOT NULL AND id IN (SELECT targetId FROM tag_assignments)")
    fun taggedVerseIds(): Flow<List<Long>>

    @Query("SELECT * FROM tags WHERE id = :tagId LIMIT 1")
    suspend fun tagById(tagId: Long): TagEntity?
    @Query("SELECT * FROM tag_assignments WHERE id = :assignmentId LIMIT 1")
    suspend fun assignmentById(assignmentId: Long): TagAssignmentEntity?
    @Query("SELECT * FROM study_notes WHERE noteId IN (SELECT noteId FROM note_targets WHERE targetId = :targetId) ORDER BY updatedAt DESC LIMIT 1")
    suspend fun latestNoteForTarget(targetId: Long): StudyNoteEntity?
    @Query("SELECT * FROM study_targets WHERE id = :targetId LIMIT 1")
    suspend fun targetById(targetId: Long): StudyTargetEntity?
    @Query("SELECT * FROM study_targets WHERE legacyReferenceId = :verseId LIMIT 1")
    suspend fun targetForLegacyVerse(verseId: Long): StudyTargetEntity?
}

@Dao
interface ReadingHistoryDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEvent(event: ReadingEventEntity)
    @Query("""
        SELECT r.bookIndexSnapshot AS bookIndex, r.bookNameSnapshot AS book,
               CAST(r.chapterLabel AS INTEGER) AS chapter, r.openedAt AS viewedAt
        FROM reading_events r
        WHERE r.id = (
            SELECT latest.id
            FROM reading_events latest
            WHERE latest.bookIndexSnapshot = r.bookIndexSnapshot
            ORDER BY latest.openedAt DESC, latest.id DESC
            LIMIT 1
        )
        ORDER BY r.openedAt DESC, r.id DESC
        LIMIT :limit
    """)
    fun recentFlow(limit: Int = 30): Flow<List<ReadingHistoryEntry>>

    @Query("SELECT DISTINCT targetId FROM reading_events")
    suspend fun targetIds(): List<Long>

    @Query("DELETE FROM reading_events")
    suspend fun clearAll()
}


/** One row per note. Target labels are summarized to avoid duplicate note cards. */
data class StudyNoteView(
    val noteId: String,
    val title: String,
    val body: String,
    val createdAt: Long,
    val updatedAt: Long,
    val targetCount: Int,
    val targetReferences: String?
)

data class StudyNoteTargetView(
    val targetId: Long,
    val targetKey: String,
    val targetType: String,
    val referenceSnapshot: String,
    val textSnapshot: String?
)

data class BookmarkView(
    val bookmarkId: String,
    val targetId: Long,
    val targetKey: String,
    val targetType: String,
    val referenceSnapshot: String,
    val textSnapshot: String?,
    val label: String?,
    val createdAt: Long
)

data class HighlightView(
    val highlightId: String,
    val targetId: Long,
    val targetKey: String,
    val referenceSnapshot: String,
    val selectedText: String,
    val startOffset: Int?,
    val endOffset: Int?,
    val colorHex: String,
    val createdAt: Long,
    val updatedAt: Long
)

data class CollectionView(
    val collectionId: String,
    val name: String,
    val description: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val itemCount: Int
)

data class CollectionItemView(
    val collectionId: String,
    val targetId: Long,
    val targetKey: String,
    val targetType: String,
    val referenceSnapshot: String,
    val textSnapshot: String?,
    val position: Int,
    val addedAt: Long
)

data class PersonalRelationshipView(
    val relationshipId: String,
    val sourceTargetId: Long,
    val sourceReference: String,
    val targetTargetId: Long,
    val targetReference: String,
    val relationshipType: String,
    val note: String?,
    val createdAt: Long,
    val updatedAt: Long
)

data class ReadingPositionSnapshot(
    val referenceSnapshot: String,
    val readingMode: String,
    val scrollOffset: Float
)

@Dao
interface ReadingPositionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(position: ReadingPositionEntity)

    @Query("""
        SELECT * FROM reading_positions
        WHERE editionId = :editionId AND scopeKey = :scopeKey
        LIMIT 1
    """)
    suspend fun byScope(editionId: String, scopeKey: String): ReadingPositionEntity?

    @Query("""
        SELECT targetId FROM reading_positions
        WHERE sessionId = :sessionId
        ORDER BY updatedAt DESC
        LIMIT 1
    """)
    suspend fun latestTargetIdForSession(sessionId: String): Long?

    @Query("SELECT targetId FROM reading_positions WHERE sessionId = :sessionId")
    suspend fun targetIdsForSession(sessionId: String): List<Long>

    @Query("""
        SELECT * FROM reading_positions
        WHERE editionId = :editionId AND scopeKey = :scopeKey
        LIMIT 1
    """)
    fun positionFlow(editionId: String, scopeKey: String): Flow<ReadingPositionEntity?>

    @Query("""
        SELECT st.referenceSnapshot AS referenceSnapshot,
               rp.readingMode AS readingMode,
               rp.scrollOffset AS scrollOffset
        FROM reading_positions rp
        INNER JOIN study_targets st ON st.id = rp.targetId
        WHERE rp.editionId = :editionId AND rp.scopeKey = :scopeKey
        LIMIT 1
    """)
    fun positionSnapshotFlow(editionId: String, scopeKey: String): Flow<ReadingPositionSnapshot?>

    @Query("DELETE FROM reading_positions WHERE editionId = :editionId AND scopeKey = :scopeKey")
    suspend fun delete(editionId: String, scopeKey: String)

    @Query("DELETE FROM reading_positions WHERE sessionId = :sessionId AND targetId = :targetId")
    suspend fun deleteForSessionTarget(sessionId: String, targetId: Long)
}

data class StudySessionView(
    val sessionId: String,
    val title: String,
    val status: String,
    val currentTargetId: Long?,
    val currentReference: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val targetCount: Int
)

data class SessionTargetView(
    val sessionId: String,
    val targetId: Long,
    val targetKey: String,
    val targetType: String,
    val referenceSnapshot: String,
    val textSnapshot: String?,
    val role: String,
    val position: Int,
    val note: String?
)

@Dao
interface StudySessionDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(session: StudySessionEntity)

    @Update
    suspend fun update(session: StudySessionEntity)

    @Query("""
        UPDATE study_sessions
        SET status = 'paused', updatedAt = :updatedAt
        WHERE status = 'active'
          AND (:exceptSessionId IS NULL OR sessionId != :exceptSessionId)
    """)
    suspend fun pauseOtherActiveSessions(exceptSessionId: String?, updatedAt: Long)

    @Query("SELECT * FROM study_sessions WHERE sessionId = :sessionId LIMIT 1")
    suspend fun byId(sessionId: String): StudySessionEntity?

    @Query("""
        SELECT s.sessionId, s.title, s.status, s.currentTargetId,
               st.referenceSnapshot AS currentReference,
               s.createdAt, s.updatedAt,
               (SELECT COUNT(*) FROM session_targets x WHERE x.sessionId = s.sessionId) AS targetCount
        FROM study_sessions s
        LEFT JOIN study_targets st ON st.id = s.currentTargetId
        ORDER BY s.updatedAt DESC
    """)
    fun allFlow(): Flow<List<StudySessionView>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTarget(target: SessionTargetEntity): Long

    @Query("""
        SELECT x.sessionId, x.targetId, st.targetKey, st.targetType,
               st.referenceSnapshot, st.textSnapshot, x.role, x.position, x.note
        FROM session_targets x
        INNER JOIN study_targets st ON st.id = x.targetId
        WHERE x.sessionId = :sessionId
        ORDER BY x.position ASC
    """)
    fun targetsFlow(sessionId: String): Flow<List<SessionTargetView>>

    @Query("SELECT targetId FROM session_targets WHERE sessionId = :sessionId")
    suspend fun targetIdsForSession(sessionId: String): List<Long>

    @Query("SELECT * FROM session_targets WHERE sessionId = :sessionId AND targetId = :targetId LIMIT 1")
    suspend fun targetById(sessionId: String, targetId: Long): SessionTargetEntity?

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM session_targets WHERE sessionId = :sessionId")
    suspend fun nextPosition(sessionId: String): Int

    @Query("DELETE FROM session_targets WHERE sessionId = :sessionId AND targetId = :targetId")
    suspend fun removeTarget(sessionId: String, targetId: Long)

    @Query("DELETE FROM study_sessions WHERE sessionId = :sessionId")
    suspend fun delete(sessionId: String)
}

data class WorkspaceStateView(
    val sessionId: String,
    val activeDestination: String,
    val activeEditionId: String?,
    val exploreView: String,
    val searchQuery: String?,
    val searchScope: String,
    val searchOpen: Boolean,
    val inspectorTargetKey: String?,
    val inspectorTargetType: String?,
    val inspectorReference: String?,
    val inspectorText: String?,
    val inspectorExpanded: Boolean,
    val updatedAt: Long
)

@Dao
interface StudyWorkspaceStateDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: StudyWorkspaceStateEntity)

    @Query("""
        SELECT w.sessionId, w.activeDestination, w.activeEditionId, w.exploreView,
               w.searchQuery, w.searchScope, w.searchOpen,
               t.targetKey AS inspectorTargetKey,
               t.targetType AS inspectorTargetType,
               t.referenceSnapshot AS inspectorReference,
               t.textSnapshot AS inspectorText,
               w.inspectorExpanded, w.updatedAt
        FROM study_workspace_states w
        LEFT JOIN study_targets t ON t.id = w.inspectorTargetId
        WHERE w.sessionId = :sessionId
        LIMIT 1
    """)
    fun stateFlow(sessionId: String): Flow<WorkspaceStateView?>

    @Query("SELECT inspectorTargetId FROM study_workspace_states WHERE sessionId = :sessionId LIMIT 1")
    suspend fun inspectorTargetId(sessionId: String): Long?
}

@Dao
interface BookmarkDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(bookmark: BookmarkEntity): Long

    @Query("""
        SELECT b.bookmarkId, b.targetId, st.targetKey, st.targetType,
               st.referenceSnapshot, st.textSnapshot, b.label, b.createdAt
        FROM bookmarks b INNER JOIN study_targets st ON st.id = b.targetId
        ORDER BY b.createdAt DESC
    """)
    fun allFlow(): Flow<List<BookmarkView>>

    /** Observe one target without materializing the entire bookmark library. */
    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM bookmarks b
            INNER JOIN study_targets st ON st.id = b.targetId
            WHERE st.targetKey = :targetKey
        )
    """)
    fun existsForTargetKeyFlow(targetKey: String): Flow<Boolean>

    @Query("SELECT * FROM bookmarks WHERE targetId = :targetId LIMIT 1")
    suspend fun byTarget(targetId: Long): BookmarkEntity?

    @Query("DELETE FROM bookmarks WHERE targetId = :targetId")
    suspend fun deleteForTarget(targetId: Long)
}

@Dao
interface HighlightDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(highlight: HighlightEntity)

    @Update
    suspend fun update(highlight: HighlightEntity)

    @Query("""
        SELECT h.highlightId, h.targetId, st.targetKey, st.referenceSnapshot,
               h.selectedText, h.startOffset, h.endOffset, h.colorHex, h.createdAt, h.updatedAt
        FROM highlights h INNER JOIN study_targets st ON st.id = h.targetId
        ORDER BY h.createdAt DESC
    """)
    fun allFlow(): Flow<List<HighlightView>>

    @Query("""
        SELECT h.highlightId, h.targetId, st.targetKey, st.referenceSnapshot,
               h.selectedText, h.startOffset, h.endOffset, h.colorHex, h.createdAt, h.updatedAt
        FROM highlights h
        INNER JOIN study_targets st ON st.id = h.targetId
        WHERE st.targetType = 'passage'
          AND st.bookIndexSnapshot = :bookIndex
          AND (:chapter IS NULL OR st.chapterLabel = CAST(:chapter AS TEXT))
        ORDER BY h.createdAt DESC
    """)
    fun inReaderScopeFlow(bookIndex: Int, chapter: Int?): Flow<List<HighlightView>>

    @Query("SELECT * FROM highlights WHERE highlightId = :highlightId LIMIT 1")
    suspend fun byId(highlightId: String): HighlightEntity?

    @Query("DELETE FROM highlights WHERE highlightId = :highlightId")
    suspend fun deleteById(highlightId: String)
}

@Dao
interface StudyCollectionDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(collection: StudyCollectionEntity)

    @Update
    suspend fun update(collection: StudyCollectionEntity)

    @Query("""
        SELECT c.collectionId, c.name, c.description, c.createdAt, c.updatedAt,
               (SELECT COUNT(*) FROM collection_items ci WHERE ci.collectionId = c.collectionId) AS itemCount
        FROM study_collections c ORDER BY c.name COLLATE NOCASE
    """)
    fun allFlow(): Flow<List<CollectionView>>

    @Query("SELECT * FROM study_collections WHERE collectionId = :collectionId LIMIT 1")
    suspend fun byId(collectionId: String): StudyCollectionEntity?

    @Query("SELECT * FROM study_collections WHERE normalizedName = :normalizedName LIMIT 1")
    suspend fun byNormalizedName(normalizedName: String): StudyCollectionEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addItem(item: CollectionItemEntity): Long

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM collection_items WHERE collectionId = :collectionId")
    suspend fun nextPosition(collectionId: String): Int

    @Query("""
        SELECT ci.collectionId, ci.targetId, st.targetKey, st.targetType,
               st.referenceSnapshot, st.textSnapshot, ci.position, ci.addedAt
        FROM collection_items ci INNER JOIN study_targets st ON st.id = ci.targetId
        WHERE ci.collectionId = :collectionId ORDER BY ci.position ASC
    """)
    fun itemsFlow(collectionId: String): Flow<List<CollectionItemView>>

    @Query("SELECT targetId FROM collection_items WHERE collectionId = :collectionId")
    suspend fun targetIdsForCollection(collectionId: String): List<Long>

    @Query("DELETE FROM collection_items WHERE collectionId = :collectionId AND targetId = :targetId")
    suspend fun removeItem(collectionId: String, targetId: Long)

    @Query("DELETE FROM study_collections WHERE collectionId = :collectionId")
    suspend fun deleteById(collectionId: String)
}

@Dao
interface PersonalRelationshipDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(relationship: PersonalRelationshipEntity): Long

    @Query("""
        SELECT r.relationshipId, r.sourceTargetId, source.referenceSnapshot AS sourceReference,
               r.targetTargetId, target.referenceSnapshot AS targetReference,
               r.relationshipType, r.note, r.createdAt, r.updatedAt
        FROM personal_relationships r
        INNER JOIN study_targets source ON source.id = r.sourceTargetId
        INNER JOIN study_targets target ON target.id = r.targetTargetId
        ORDER BY r.updatedAt DESC
    """)
    fun allFlow(): Flow<List<PersonalRelationshipView>>

    @Query("""
        SELECT * FROM personal_relationships
        WHERE sourceTargetId = :sourceTargetId
          AND targetTargetId = :targetTargetId
          AND relationshipType = :relationshipType
        LIMIT 1
    """)
    suspend fun find(sourceTargetId: Long, targetTargetId: Long, relationshipType: String): PersonalRelationshipEntity?

    @Query("""
        SELECT sourceTargetId FROM personal_relationships WHERE relationshipId = :relationshipId
        UNION
        SELECT targetTargetId FROM personal_relationships WHERE relationshipId = :relationshipId
    """)
    suspend fun targetIdsForRelationship(relationshipId: String): List<Long>

    @Query("DELETE FROM personal_relationships WHERE relationshipId = :relationshipId")
    suspend fun deleteById(relationshipId: String)
}

object BibleResourceIds {
    const val KJV_RESOURCE = "org.verset.bible.kjv"
    const val KJV_EDITION = "verset.edition.kjv-bundled"
    const val KJV_REFERENCE_SCHEME = "verset.reference.kjv-bundled-native"
    const val KJV_CANON_PROFILE = "verset.canon.protestant-66"
    const val KJV_PROVENANCE_SOURCE = "verset.source.bundled-kjv"

    val KJV_BOOK_KEYS = listOf(
        "GEN", "EXO", "LEV", "NUM", "DEU", "JOS", "JDG", "RUT", "1SA", "2SA", "1KI", "2KI",
        "1CH", "2CH", "EZR", "NEH", "EST", "JOB", "PSA", "PRO", "ECC", "SNG", "ISA", "JER",
        "LAM", "EZK", "DAN", "HOS", "JOL", "AMO", "OBA", "JON", "MIC", "NAM", "HAB", "ZEP",
        "HAG", "ZEC", "MAL", "MAT", "MRK", "LUK", "JHN", "ACT", "ROM", "1CO", "2CO", "GAL",
        "EPH", "PHP", "COL", "1TH", "2TH", "1TI", "2TI", "TIT", "PHM", "HEB", "JAS", "1PE",
        "2PE", "1JN", "2JN", "3JN", "JUD", "REV"
    )
}

@Dao
interface ReferenceSchemeDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(scheme: ReferenceSchemeEntity)
}
@Dao
interface EditionDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(edition: BibleEditionEntity)
}
data class PassageAnchorLookup(
    val id: Long,
    val bookOrder: Int,
    val chapterLabel: String,
    val startVerseLabel: String
)

data class ExploreCrossReferenceCursor(
    val sourceBookIndex: Int,
    val sourceChapter: Int,
    val sourceVerse: Int,
    val sourceRecordKey: String,
    val targetSortKey: String,
    val relationshipId: String
)

data class ExploreCrossReferenceView(
    val relationshipId: String,
    val sourceBookIndex: Int,
    val sourceChapter: Int,
    val sourceVerse: Int,
    val sourcePhrase: String,
    val sourceRecordKey: String,
    val targetBookIndex: Int,
    val targetChapter: Int,
    val targetVerse: Int,
    val targetReference: String,
    val relationshipType: String,
    val sourceName: String,
    val sourceUrl: String?,
    val licenseId: String?,
    val attribution: String?,
    val sourceRevision: String?,
    val provenanceClass: String,
    val derivationMethod: String?,
    val limitations: String?,
    val sourceRecordLocator: String,
    val targetSortKey: String
)

data class CrossReferenceView(
    val sourceNodeKey: String,
    val sourceKey: String,
    val anchorPhrase: String,
    val targetReference: String,
    val targetBookIndex: Int,
    val targetChapter: Int,
    val targetVerse: Int,
    val relationshipType: String,
    val directionality: String,
    val sourceName: String,
    val sourceUrl: String?,
    val licenseId: String?,
    val licenseUrl: String?,
    val attribution: String?,
    val sourceRevision: String?,
    val provenanceClass: String,
    val derivationMethod: String?,
    val limitations: String?,
    val sourceRecordLocator: String
)

@Dao
interface ProvenanceDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSource(source: ProvenanceSourceEntity)
    @Update
    suspend fun updateSource(source: ProvenanceSourceEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRecord(record: ProvenanceRecordEntity)

    @Query("SELECT COUNT(*) FROM provenance_records WHERE resourceReleaseId = :releaseId")
    suspend fun recordCountForRelease(releaseId: String): Int
}

@Dao
interface ResourceGraphDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertNodes(nodes: List<ResourceNodeEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNodesIgnoringDuplicates(nodes: List<ResourceNodeEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEdges(edges: List<RelationshipEdgeEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEvidence(evidence: List<RelationshipEvidenceEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAlignmentGroup(group: PassageAlignmentGroupEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAlignmentMembers(members: List<PassageAlignmentMemberEntity>)

    @Query("""
        SELECT id, bookOrder, chapterLabel, startVerseLabel
        FROM passage_anchors
        WHERE editionId = :editionId
    """)
    suspend fun passageAnchorsForEdition(editionId: String): List<PassageAnchorLookup>

    @Query("SELECT COUNT(*) FROM resource_nodes WHERE resourceReleaseId = :releaseId")
    suspend fun nodeCountForRelease(releaseId: String): Int

    @Query("""
        SELECT COUNT(*) FROM resource_nodes
        WHERE resourceReleaseId = :releaseId AND nodeType = 'passage_reference'
    """)
    suspend fun targetNodeCountForRelease(releaseId: String): Int

    @Query("""
        SELECT COUNT(*)
        FROM relationship_edges edge
        INNER JOIN resource_nodes source ON source.nodeKey = edge.sourceNodeKey
        WHERE source.resourceReleaseId = :releaseId
    """)
    suspend fun edgeCountForRelease(releaseId: String): Int

    @Query("""
        SELECT COUNT(*)
        FROM relationship_edges edge
        INNER JOIN resource_nodes source ON source.nodeKey = edge.sourceNodeKey
        INNER JOIN resource_nodes target ON target.nodeKey = edge.targetNodeKey
        INNER JOIN provenance_records provenance ON provenance.provenanceRecordId = edge.provenanceRecordId
        WHERE source.resourceReleaseId = :releaseId
          AND (
            target.resourceReleaseId != :releaseId
            OR provenance.resourceReleaseId != :releaseId
          )
    """)
    suspend fun invalidEdgeCountForRelease(releaseId: String): Int

    @Query("""
        SELECT
            source.nodeKey AS sourceNodeKey,
            source.sourceKey AS sourceKey,
            source.displayLabel AS anchorPhrase,
            target.displayLabel AS targetReference,
            targetAnchor.bookOrder AS targetBookIndex,
            CAST(targetAnchor.chapterLabel AS INTEGER) AS targetChapter,
            CAST(targetAnchor.startVerseLabel AS INTEGER) AS targetVerse,
            edge.relationshipType AS relationshipType,
            edge.directionality AS directionality,
            provenanceSource.name AS sourceName,
            provenanceSource.sourceUrl AS sourceUrl,
            provenanceSource.licenseId AS licenseId,
            resource.licenseUrl AS licenseUrl,
            provenanceSource.attribution AS attribution,
            resourceRelease.sourceRevision AS sourceRevision,
            provenance.provenanceClass AS provenanceClass,
            provenance.derivationMethod AS derivationMethod,
            provenance.limitations AS limitations,
            provenance.sourceRecordLocator AS sourceRecordLocator
        FROM resource_nodes source
        INNER JOIN relationship_edges edge ON edge.sourceNodeKey = source.nodeKey
        INNER JOIN resource_nodes target ON target.nodeKey = edge.targetNodeKey
        INNER JOIN passage_anchors sourceAnchor ON sourceAnchor.id = source.passageAnchorId
        INNER JOIN passage_anchors targetAnchor ON targetAnchor.id = target.passageAnchorId
        INNER JOIN provenance_records provenance ON provenance.provenanceRecordId = edge.provenanceRecordId
        INNER JOIN provenance_sources provenanceSource ON provenanceSource.sourceId = provenance.sourceId
        INNER JOIN resource_releases resourceRelease ON resourceRelease.releaseId = source.resourceReleaseId
        INNER JOIN resources resource ON resource.resourceId = resourceRelease.resourceId
        WHERE sourceAnchor.stableKey = :passageKey
          AND source.nodeType = 'phrase_anchor'
          AND edge.relationshipType = 'cross_reference'
          AND resourceRelease.isActive = 1
          AND resourceRelease.isVerified = 1
        ORDER BY source.sourceKey ASC, target.sourceKey ASC, edge.relationshipId ASC
    """)
    fun crossReferencesForPassage(passageKey: String): Flow<List<CrossReferenceView>>

    @Query("""
        SELECT
            edge.relationshipId AS relationshipId,
            sourceAnchor.bookOrder AS sourceBookIndex,
            CAST(sourceAnchor.chapterLabel AS INTEGER) AS sourceChapter,
            CAST(sourceAnchor.startVerseLabel AS INTEGER) AS sourceVerse,
            source.displayLabel AS sourcePhrase,
            source.sourceKey AS sourceRecordKey,
            targetAnchor.bookOrder AS targetBookIndex,
            CAST(targetAnchor.chapterLabel AS INTEGER) AS targetChapter,
            CAST(targetAnchor.startVerseLabel AS INTEGER) AS targetVerse,
            target.displayLabel AS targetReference,
            edge.relationshipType AS relationshipType,
            provenanceSource.name AS sourceName,
            provenanceSource.sourceUrl AS sourceUrl,
            provenanceSource.licenseId AS licenseId,
            provenanceSource.attribution AS attribution,
            resourceRelease.sourceRevision AS sourceRevision,
            provenance.provenanceClass AS provenanceClass,
            provenance.derivationMethod AS derivationMethod,
            provenance.limitations AS limitations,
            provenance.sourceRecordLocator AS sourceRecordLocator,
            target.sourceKey AS targetSortKey
        FROM relationship_edges edge
        INNER JOIN resource_nodes source ON source.nodeKey = edge.sourceNodeKey
        INNER JOIN resource_nodes target ON target.nodeKey = edge.targetNodeKey
        INNER JOIN passage_anchors sourceAnchor ON sourceAnchor.id = source.passageAnchorId
        INNER JOIN passage_anchors targetAnchor ON targetAnchor.id = target.passageAnchorId
        INNER JOIN provenance_records provenance ON provenance.provenanceRecordId = edge.provenanceRecordId
        INNER JOIN provenance_sources provenanceSource ON provenanceSource.sourceId = provenance.sourceId
        INNER JOIN resource_releases resourceRelease ON resourceRelease.releaseId = source.resourceReleaseId
        WHERE source.nodeType = 'phrase_anchor'
          AND edge.relationshipType = 'cross_reference'
          AND resourceRelease.isActive = 1
          AND resourceRelease.isVerified = 1
        ORDER BY sourceAnchor.bookOrder, CAST(sourceAnchor.chapterLabel AS INTEGER),
                 CAST(sourceAnchor.startVerseLabel AS INTEGER), source.sourceKey, target.sourceKey,
                 edge.relationshipId
        LIMIT :limit OFFSET :offset
    """)
    suspend fun exploreCrossReferencePage(limit: Int, offset: Int): List<ExploreCrossReferenceView>

    @Query("""
        SELECT
            edge.relationshipId AS relationshipId,
            sourceAnchor.bookOrder AS sourceBookIndex,
            CAST(sourceAnchor.chapterLabel AS INTEGER) AS sourceChapter,
            CAST(sourceAnchor.startVerseLabel AS INTEGER) AS sourceVerse,
            source.displayLabel AS sourcePhrase,
            source.sourceKey AS sourceRecordKey,
            targetAnchor.bookOrder AS targetBookIndex,
            CAST(targetAnchor.chapterLabel AS INTEGER) AS targetChapter,
            CAST(targetAnchor.startVerseLabel AS INTEGER) AS targetVerse,
            target.displayLabel AS targetReference,
            edge.relationshipType AS relationshipType,
            provenanceSource.name AS sourceName,
            provenanceSource.sourceUrl AS sourceUrl,
            provenanceSource.licenseId AS licenseId,
            provenanceSource.attribution AS attribution,
            resourceRelease.sourceRevision AS sourceRevision,
            provenance.provenanceClass AS provenanceClass,
            provenance.derivationMethod AS derivationMethod,
            provenance.limitations AS limitations,
            provenance.sourceRecordLocator AS sourceRecordLocator,
            target.sourceKey AS targetSortKey
        FROM relationship_edges edge
        INNER JOIN resource_nodes source ON source.nodeKey = edge.sourceNodeKey
        INNER JOIN resource_nodes target ON target.nodeKey = edge.targetNodeKey
        INNER JOIN passage_anchors sourceAnchor ON sourceAnchor.id = source.passageAnchorId
        INNER JOIN passage_anchors targetAnchor ON targetAnchor.id = target.passageAnchorId
        INNER JOIN provenance_records provenance ON provenance.provenanceRecordId = edge.provenanceRecordId
        INNER JOIN provenance_sources provenanceSource ON provenanceSource.sourceId = provenance.sourceId
        INNER JOIN resource_releases resourceRelease ON resourceRelease.releaseId = source.resourceReleaseId
        WHERE source.nodeType = 'phrase_anchor'
          AND edge.relationshipType = 'cross_reference'
          AND resourceRelease.isActive = 1
          AND resourceRelease.isVerified = 1
          AND (
              sourceAnchor.bookOrder,
              CAST(sourceAnchor.chapterLabel AS INTEGER),
              CAST(sourceAnchor.startVerseLabel AS INTEGER),
              source.sourceKey,
              target.sourceKey,
              edge.relationshipId
          ) > (
              :afterBookOrder,
              :afterChapter,
              :afterVerse,
              :afterSourceKey,
              :afterTargetKey,
              :afterRelationshipId
          )
        ORDER BY sourceAnchor.bookOrder, CAST(sourceAnchor.chapterLabel AS INTEGER),
                 CAST(sourceAnchor.startVerseLabel AS INTEGER), source.sourceKey, target.sourceKey,
                 edge.relationshipId
        LIMIT :limit
    """)
    suspend fun exploreCrossReferencePageAfter(
        limit: Int,
        afterBookOrder: Int,
        afterChapter: Int,
        afterVerse: Int,
        afterSourceKey: String,
        afterTargetKey: String,
        afterRelationshipId: String
    ): List<ExploreCrossReferenceView>
}

@Dao
interface SurfaceTermDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTerms(terms: List<SurfaceTermEntity>)

    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM surface_terms st
            INNER JOIN resource_releases rr ON rr.releaseId = st.resourceReleaseId
            WHERE st.token = :token
              AND rr.resourceId = :resourceId
              AND rr.isActive = 1 AND rr.isVerified = 1
        )
    """)
    suspend fun contains(resourceId: String, token: String): Boolean

    @Query("""
        SELECT st.token FROM surface_terms st
        INNER JOIN resource_releases rr ON rr.releaseId = st.resourceReleaseId
        WHERE rr.resourceId = :resourceId
          AND rr.isActive = 1 AND rr.isVerified = 1
          AND st.initial = :initial
          AND st.tokenLength BETWEEN :minLength AND :maxLength
        ORDER BY ABS(st.tokenLength - :wordLength), st.token
        LIMIT :limit
    """)
    suspend fun candidatesWithInitial(
        resourceId: String,
        initial: String,
        wordLength: Int,
        minLength: Int,
        maxLength: Int,
        limit: Int
    ): List<String>

    @Query("""
        SELECT st.token FROM surface_terms st
        INNER JOIN resource_releases rr ON rr.releaseId = st.resourceReleaseId
        WHERE rr.resourceId = :resourceId
          AND rr.isActive = 1 AND rr.isVerified = 1
          AND st.initial != :initial
          AND st.tokenLength BETWEEN :minLength AND :maxLength
        ORDER BY ABS(st.tokenLength - :wordLength), st.token
        LIMIT :limit
    """)
    suspend fun candidatesWithOtherInitials(
        resourceId: String,
        initial: String,
        wordLength: Int,
        minLength: Int,
        maxLength: Int,
        limit: Int
    ): List<String>
}
