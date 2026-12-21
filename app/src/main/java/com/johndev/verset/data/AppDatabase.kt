package com.johndev.verset.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ResourceEntity::class, ResourceReleaseEntity::class, ReferenceSchemeEntity::class,
        CanonProfileEntity::class, BookEntity::class, BookAliasEntity::class,
        CanonProfileBookEntity::class, BibleEditionEntity::class, PassageAnchorEntity::class,
        TextUnitEntity::class, TextUnitFtsEntity::class, SurfaceTermEntity::class,
        ProvenanceSourceEntity::class, ProvenanceRecordEntity::class, ResourceNodeEntity::class,
        RelationshipEdgeEntity::class, RelationshipEvidenceEntity::class,
        PassageAlignmentGroupEntity::class, PassageAlignmentMemberEntity::class,
        StudyTargetEntity::class, StudyNoteEntity::class, NoteTargetEntity::class,
        TagEntity::class, TagAssignmentEntity::class, BookmarkEntity::class, HighlightEntity::class,
        StudyCollectionEntity::class, CollectionItemEntity::class, ReadingEventEntity::class,
        ReadingPositionEntity::class, StudySessionEntity::class, SessionTargetEntity::class,
        StudyWorkspaceStateEntity::class, PersonalRelationshipEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun resourceDao(): ResourceDao
    abstract fun bookDao(): BookDao
    abstract fun verseDao(): VerseDao
    abstract fun tagDao(): TagDao
    abstract fun studyTargetDao(): StudyTargetDao
    abstract fun studyNoteDao(): StudyNoteDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun highlightDao(): HighlightDao
    abstract fun studyCollectionDao(): StudyCollectionDao
    abstract fun personalRelationshipDao(): PersonalRelationshipDao
    abstract fun readingPositionDao(): ReadingPositionDao
    abstract fun studySessionDao(): StudySessionDao
    abstract fun studyWorkspaceStateDao(): StudyWorkspaceStateDao
    abstract fun tagAssignmentDao(): TagAssignmentDao
    abstract fun entryDao(): VerseTagEntryDao
    abstract fun historyDao(): ReadingHistoryDao
    abstract fun referenceSchemeDao(): ReferenceSchemeDao
    abstract fun editionDao(): EditionDao
    abstract fun provenanceDao(): ProvenanceDao
    abstract fun surfaceTermDao(): SurfaceTermDao
    abstract fun resourceGraphDao(): ResourceGraphDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE resource_releases ADD COLUMN contentSha256 TEXT"
                )
            }
        }

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "verset-v2.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}
