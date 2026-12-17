package com.johndev.verset.data

/** UI projection of the normalized tags table. */
data class Tag(
    val id: Long = 0,
    val name: String = "",
    val colorHex: String = "#4A6FA5",
    val createdAt: Long = System.currentTimeMillis(),
    val stableId: String = ""
)

/**
 * Compatibility projection used by the current reader, library, widget and
 * exporters. A row represents a tag assignment joined to its study target and
 * latest note. Notes are stored independently in the v2 schema.
 */
data class VerseTagEntry(
    val id: Long = 0,
    val verseId: Long = 0,
    val book: String = "",
    val chapter: Int = 0,
    val verse: Int = 0,
    val verseText: String = "",
    val tagId: Long = 0,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val remoteId: String? = null,
    val dirty: Boolean = true
)

/** Table markers used to make the daily-verse flow react to source and note changes. */
data class DailyVerseInvalidation(
    val assignmentId: Long?,
    val targetId: Long?,
    val tagId: Long?,
    val noteId: String?,
    val noteTargetId: String?
)

/** A completed daily-verse query; a null entry means no eligible tagged passage exists. */
data class DailyVerseSelection(val entry: VerseTagEntry?)
