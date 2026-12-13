package com.johndev.verset.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "resources")
data class ResourceEntity(
    @PrimaryKey val resourceId: String,
    val resourceType: String,
    val name: String,
    val sourceUrl: String? = null,
    val licenseId: String? = null,
    val licenseUrl: String? = null,
    val attribution: String? = null
)

@Entity(
    tableName = "resource_releases",
    foreignKeys = [ForeignKey(
        entity = ResourceEntity::class,
        parentColumns = ["resourceId"],
        childColumns = ["resourceId"],
        onDelete = ForeignKey.RESTRICT
    )],
    indices = [Index("resourceId"), Index(value = ["resourceId", "version"], unique = true)]
)
data class ResourceReleaseEntity(
    @PrimaryKey val releaseId: String,
    val resourceId: String,
    val version: String,
    val sourceRevision: String? = null,
    val payloadSha256: String? = null,
    /** SHA-256 of ordered passage stable keys and text stored in SQLite. */
    val contentSha256: String? = null,
    val installedAt: Long,
    val isVerified: Boolean = false,
    val isActive: Boolean = false
)

@Entity(tableName = "reference_schemes")
data class ReferenceSchemeEntity(
    @PrimaryKey val schemeId: String,
    val name: String,
    val description: String? = null
)

@Entity(tableName = "canon_profiles")
data class CanonProfileEntity(
    @PrimaryKey val profileId: String,
    val name: String,
    val version: String
)

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val bookKey: String,
    val name: String,
    val testament: String,
    val chapterCount: Int
)

@Entity(
    tableName = "canon_profile_books",
    primaryKeys = ["profileId", "bookKey"],
    foreignKeys = [
        ForeignKey(entity = CanonProfileEntity::class, parentColumns = ["profileId"], childColumns = ["profileId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = BookEntity::class, parentColumns = ["bookKey"], childColumns = ["bookKey"], onDelete = ForeignKey.RESTRICT)
    ],
    indices = [Index("bookKey"), Index(value = ["profileId", "sortOrder"], unique = true)]
)
data class CanonProfileBookEntity(
    val profileId: String,
    val bookKey: String,
    val sortOrder: Int
)

@Entity(
    tableName = "bible_editions",
    foreignKeys = [
        ForeignKey(entity = ResourceEntity::class, parentColumns = ["resourceId"], childColumns = ["resourceId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = ReferenceSchemeEntity::class, parentColumns = ["schemeId"], childColumns = ["referenceSchemeId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = CanonProfileEntity::class, parentColumns = ["profileId"], childColumns = ["canonProfileId"], onDelete = ForeignKey.RESTRICT)
    ],
    indices = [Index("resourceId"), Index("referenceSchemeId"), Index("canonProfileId")]
)
data class BibleEditionEntity(
    @PrimaryKey val editionId: String,
    val resourceId: String,
    val name: String,
    val abbreviation: String,
    val languageTag: String,
    val referenceSchemeId: String,
    val canonProfileId: String,
    val publisher: String? = null
)

@Entity(
    tableName = "passage_anchors",
    foreignKeys = [
        ForeignKey(entity = BibleEditionEntity::class, parentColumns = ["editionId"], childColumns = ["editionId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = ReferenceSchemeEntity::class, parentColumns = ["schemeId"], childColumns = ["referenceSchemeId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = BookEntity::class, parentColumns = ["bookKey"], childColumns = ["bookKey"], onDelete = ForeignKey.RESTRICT)
    ],
    indices = [
        Index(value = ["stableKey"], unique = true),
        Index("referenceSchemeId"),
        Index("bookKey"),
        Index(value = ["editionId", "referenceSchemeId", "bookKey", "chapterLabel", "startVerseLabel"]),
        Index(value = ["editionId", "bookOrder", "chapterLabel", "startVerseLabel"])
    ]
)
data class PassageAnchorEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val stableKey: String,
    val editionId: String,
    val referenceSchemeId: String,
    val bookKey: String,
    val bookOrder: Int,
    val chapterLabel: String,
    val startVerseLabel: String,
    val endVerseLabel: String? = null,
    val segmentLabel: String? = null
)

@Entity(
    tableName = "text_units",
    foreignKeys = [
        ForeignKey(entity = ResourceReleaseEntity::class, parentColumns = ["releaseId"], childColumns = ["resourceReleaseId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = PassageAnchorEntity::class, parentColumns = ["id"], childColumns = ["passageAnchorId"], onDelete = ForeignKey.RESTRICT)
    ],
    indices = [
        Index("resourceReleaseId"),
        Index("passageAnchorId"),
        Index(value = ["stableUnitKey"], unique = true),
        Index(value = ["resourceReleaseId", "unitType", "sequence"])
    ]
)
data class TextUnitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val stableUnitKey: String,
    val resourceReleaseId: String,
    val passageAnchorId: Long,
    val unitType: String,
    val text: String,
    val sequence: Int
)

@Fts4(
    contentEntity = TextUnitEntity::class,
    tokenizer = androidx.room.FtsOptions.TOKENIZER_UNICODE61
)
@Entity(tableName = "text_units_fts")
data class TextUnitFtsEntity(
    @PrimaryKey @ColumnInfo(name = "rowid") val rowId: Long,
    @ColumnInfo(name = "text") val text: String
)

@Entity(
    tableName = "surface_terms",
    primaryKeys = ["resourceReleaseId", "token"],
    foreignKeys = [ForeignKey(
        entity = ResourceReleaseEntity::class,
        parentColumns = ["releaseId"],
        childColumns = ["resourceReleaseId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [
        Index("resourceReleaseId"),
        Index(value = ["resourceReleaseId", "tokenLength"]),
        Index(value = ["resourceReleaseId", "initial"])
    ]
)
data class SurfaceTermEntity(
    val resourceReleaseId: String,
    val token: String,
    val tokenLength: Int,
    val initial: String
)

@Entity(
    tableName = "provenance_sources",
    indices = [Index(value = ["sourceKey"], unique = true)]
)
data class ProvenanceSourceEntity(
    @PrimaryKey val sourceId: String,
    val sourceKey: String,
    val name: String,
    val publisher: String? = null,
    val sourceUrl: String? = null,
    val licenseId: String? = null,
    val attribution: String? = null
)

@Entity(
    tableName = "provenance_records",
    foreignKeys = [
        ForeignKey(entity = ProvenanceSourceEntity::class, parentColumns = ["sourceId"], childColumns = ["sourceId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = ResourceReleaseEntity::class, parentColumns = ["releaseId"], childColumns = ["resourceReleaseId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("sourceId"), Index("resourceReleaseId"), Index("provenanceClass")]
)
data class ProvenanceRecordEntity(
    @PrimaryKey val provenanceRecordId: String,
    val sourceId: String,
    val resourceReleaseId: String,
    val sourceRecordLocator: String,
    val provenanceClass: String,
    val derivationMethod: String? = null,
    val derivationVersion: String? = null,
    val limitations: String? = null
)

@Entity(
    tableName = "resource_nodes",
    foreignKeys = [
        ForeignKey(
            entity = ResourceReleaseEntity::class,
            parentColumns = ["releaseId"],
            childColumns = ["resourceReleaseId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = PassageAnchorEntity::class,
            parentColumns = ["id"],
            childColumns = ["passageAnchorId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("resourceReleaseId"),
        Index("passageAnchorId"),
        Index(value = ["resourceReleaseId", "sourceKey"], unique = true)
    ]
)
data class ResourceNodeEntity(
    @PrimaryKey val nodeKey: String,
    val resourceReleaseId: String,
    val nodeType: String,
    val sourceKey: String,
    val displayLabel: String,
    val passageAnchorId: Long? = null
)

@Entity(
    tableName = "relationship_edges",
    foreignKeys = [
        ForeignKey(entity = ResourceNodeEntity::class, parentColumns = ["nodeKey"], childColumns = ["sourceNodeKey"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ResourceNodeEntity::class, parentColumns = ["nodeKey"], childColumns = ["targetNodeKey"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ProvenanceRecordEntity::class, parentColumns = ["provenanceRecordId"], childColumns = ["provenanceRecordId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("sourceNodeKey"), Index("targetNodeKey"), Index("provenanceRecordId"), Index("relationshipType")]
)
data class RelationshipEdgeEntity(
    @PrimaryKey val relationshipId: String,
    val sourceNodeKey: String,
    val targetNodeKey: String,
    val relationshipType: String,
    val directionality: String,
    val provenanceRecordId: String
)

@Entity(
    tableName = "relationship_evidence",
    primaryKeys = ["relationshipId", "evidenceNodeKey", "provenanceRecordId"],
    foreignKeys = [
        ForeignKey(entity = RelationshipEdgeEntity::class, parentColumns = ["relationshipId"], childColumns = ["relationshipId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ResourceNodeEntity::class, parentColumns = ["nodeKey"], childColumns = ["evidenceNodeKey"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ProvenanceRecordEntity::class, parentColumns = ["provenanceRecordId"], childColumns = ["provenanceRecordId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("evidenceNodeKey"), Index("provenanceRecordId")]
)
data class RelationshipEvidenceEntity(
    val relationshipId: String,
    val evidenceNodeKey: String,
    val provenanceRecordId: String,
    val evidenceNote: String? = null
)

@Entity(
    tableName = "passage_alignment_groups",
    foreignKeys = [
        ForeignKey(entity = ResourceReleaseEntity::class, parentColumns = ["releaseId"], childColumns = ["resourceReleaseId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ProvenanceRecordEntity::class, parentColumns = ["provenanceRecordId"], childColumns = ["provenanceRecordId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("resourceReleaseId"), Index("provenanceRecordId")]
)
data class PassageAlignmentGroupEntity(
    @PrimaryKey val groupId: String,
    val resourceReleaseId: String,
    val mappingType: String,
    val derivationMethod: String,
    val provenanceRecordId: String
)

@Entity(
    tableName = "passage_alignment_members",
    primaryKeys = ["groupId", "passageAnchorId"],
    foreignKeys = [
        ForeignKey(entity = PassageAlignmentGroupEntity::class, parentColumns = ["groupId"], childColumns = ["groupId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = PassageAnchorEntity::class, parentColumns = ["id"], childColumns = ["passageAnchorId"], onDelete = ForeignKey.RESTRICT)
    ],
    indices = [
        Index("passageAnchorId"),
        Index(value = ["groupId", "side", "memberOrder"], unique = true)
    ]
)
data class PassageAlignmentMemberEntity(
    val groupId: String,
    val passageAnchorId: Long,
    val side: String,
    val memberOrder: Int
)

@Entity(
    tableName = "study_targets",
    indices = [Index(value = ["targetKey"], unique = true), Index("targetType"), Index("legacyReferenceId")]
)
data class StudyTargetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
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
    val startVerseLabel: String? = null,
    val legacyReferenceId: Long? = null,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "study_notes",
    indices = [Index("updatedAt")]
)
data class StudyNoteEntity(
    @PrimaryKey val noteId: String,
    val title: String,
    val body: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "note_targets",
    primaryKeys = ["noteId", "targetId"],
    foreignKeys = [
        ForeignKey(entity = StudyNoteEntity::class, parentColumns = ["noteId"], childColumns = ["noteId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = StudyTargetEntity::class, parentColumns = ["id"], childColumns = ["targetId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("targetId")]
)
data class NoteTargetEntity(
    val noteId: String,
    val targetId: Long
)

@Entity(
    tableName = "tags",
    indices = [
        Index(value = ["normalizedName"], unique = true),
        Index(value = ["stableId"], unique = true)
    ]
)
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val stableId: String,
    val name: String,
    val normalizedName: String,
    val colorHex: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "tag_assignments",
    foreignKeys = [
        ForeignKey(entity = TagEntity::class, parentColumns = ["id"], childColumns = ["tagId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = StudyTargetEntity::class, parentColumns = ["id"], childColumns = ["targetId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [
        Index("tagId"),
        Index("targetId"),
        Index(value = ["targetId", "tagId"], unique = true)
    ]
)
data class TagAssignmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val targetId: Long,
    val tagId: Long,
    val createdAt: Long
)

@Entity(
    tableName = "bookmarks",
    foreignKeys = [ForeignKey(entity = StudyTargetEntity::class, parentColumns = ["id"], childColumns = ["targetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["targetId"], unique = true)]
)
data class BookmarkEntity(
    @PrimaryKey val bookmarkId: String,
    val targetId: Long,
    val label: String? = null,
    val createdAt: Long
)

@Entity(
    tableName = "highlights",
    foreignKeys = [ForeignKey(entity = StudyTargetEntity::class, parentColumns = ["id"], childColumns = ["targetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("targetId")]
)
data class HighlightEntity(
    @PrimaryKey val highlightId: String,
    val targetId: Long,
    val selectedText: String,
    val startOffset: Int?,
    val endOffset: Int?,
    val colorHex: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "study_collections", indices = [Index(value = ["normalizedName"], unique = true)])
data class StudyCollectionEntity(
    @PrimaryKey val collectionId: String,
    val name: String,
    val normalizedName: String,
    val description: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "collection_items",
    primaryKeys = ["collectionId", "targetId"],
    foreignKeys = [
        ForeignKey(entity = StudyCollectionEntity::class, parentColumns = ["collectionId"], childColumns = ["collectionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = StudyTargetEntity::class, parentColumns = ["id"], childColumns = ["targetId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("targetId"), Index(value = ["collectionId", "position"], unique = true)]
)
data class CollectionItemEntity(
    val collectionId: String,
    val targetId: Long,
    val position: Int,
    val addedAt: Long
)

@Entity(
    tableName = "reading_events",
    foreignKeys = [ForeignKey(entity = StudyTargetEntity::class, parentColumns = ["id"], childColumns = ["targetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("targetId"), Index("openedAt"), Index(value = ["bookIndexSnapshot", "chapterLabel"])]
)
data class ReadingEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val targetId: Long,
    val bookIndexSnapshot: Int,
    val bookNameSnapshot: String,
    val chapterLabel: String,
    val openedAt: Long,
    val closedAt: Long? = null,
    val durationMillis: Long = 0
)

@Entity(
    tableName = "reading_positions",
    primaryKeys = ["editionId", "scopeKey"],
    foreignKeys = [
        ForeignKey(entity = StudyTargetEntity::class, parentColumns = ["id"], childColumns = ["targetId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = StudySessionEntity::class, parentColumns = ["sessionId"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("targetId"), Index("sessionId"), Index("updatedAt")]
)
data class ReadingPositionEntity(
    val editionId: String,
    /** "default" for the ordinary reader, or the owning study-session UUID. */
    val scopeKey: String,
    val targetId: Long,
    val readingMode: String,
    val scrollOffset: Float,
    val sessionId: String? = null,
    val updatedAt: Long
)

@Entity(
    tableName = "study_sessions",
    foreignKeys = [ForeignKey(entity = StudyTargetEntity::class, parentColumns = ["id"], childColumns = ["currentTargetId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("updatedAt"), Index("currentTargetId"), Index("status")]
)
data class StudySessionEntity(
    @PrimaryKey val sessionId: String,
    val title: String,
    val status: String,
    val currentTargetId: Long? = null,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "study_workspace_states",
    foreignKeys = [
        ForeignKey(entity = StudySessionEntity::class, parentColumns = ["sessionId"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = StudyTargetEntity::class, parentColumns = ["id"], childColumns = ["inspectorTargetId"], onDelete = ForeignKey.SET_NULL)
    ],
    indices = [Index("inspectorTargetId"), Index("updatedAt")]
)
data class StudyWorkspaceStateEntity(
    @PrimaryKey val sessionId: String,
    val activeDestination: String,
    val activeEditionId: String? = null,
    val exploreView: String = "list",
    val searchQuery: String? = null,
    val searchScope: String = "all",
    val searchOpen: Boolean = false,
    val inspectorTargetId: Long? = null,
    val inspectorExpanded: Boolean = false,
    val updatedAt: Long
)

@Entity(
    tableName = "session_targets",
    primaryKeys = ["sessionId", "targetId"],
    foreignKeys = [
        ForeignKey(entity = StudySessionEntity::class, parentColumns = ["sessionId"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = StudyTargetEntity::class, parentColumns = ["id"], childColumns = ["targetId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("targetId"), Index(value = ["sessionId", "position"], unique = true)]
)
data class SessionTargetEntity(
    val sessionId: String,
    val targetId: Long,
    val role: String,
    val position: Int,
    val note: String? = null
)

@Entity(
    tableName = "personal_relationships",
    foreignKeys = [
        ForeignKey(entity = StudyTargetEntity::class, parentColumns = ["id"], childColumns = ["sourceTargetId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = StudyTargetEntity::class, parentColumns = ["id"], childColumns = ["targetTargetId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [
        Index("sourceTargetId"),
        Index("targetTargetId"),
        Index(value = ["sourceTargetId", "targetTargetId", "relationshipType"], unique = true)
    ]
)
data class PersonalRelationshipEntity(
    @PrimaryKey val relationshipId: String,
    val sourceTargetId: Long,
    val targetTargetId: Long,
    val relationshipType: String,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "book_aliases",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["bookKey"], childColumns = ["bookKey"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bookKey"), Index(value = ["normalizedAlias"], unique = true)]
)
data class BookAliasEntity(
    @PrimaryKey val aliasId: String,
    val bookKey: String,
    val alias: String,
    val normalizedAlias: String
)
