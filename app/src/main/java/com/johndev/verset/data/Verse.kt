package com.johndev.verset.data

/**
 * Reader/search projection, not a database entity.
 *
 * [id] is retained only as a temporary KJV UI selection key for the existing
 * reader. Persistent study records use [passageKey], which is namespaced by
 * edition and reference scheme.
 */
data class Verse(
    val id: Long,
    val bookIndex: Int,
    val book: String,
    val chapter: Int,
    val verse: Int,
    val text: String,
    val passageKey: String = ""
)

data class PassageAnchorIdProjection(
    val stableKey: String,
    val id: Long
)

data class BookMeta(
    val bookIndex: Int,
    val name: String,
    val testament: String,
    val chapterCount: Int
)

/** UI projection of the reading-event history. */
data class ReadingHistoryEntry(
    val bookIndex: Int,
    val book: String,
    val chapter: Int,
    val viewedAt: Long
)

/**
 * Transitional KJV reader key. Never use this numeric formula as a cross-edition
 * or persistent Scripture identity.
 */
fun verseId(bookIndex: Int, chapter: Int, verse: Int): Long =
    bookIndex.toLong() * 1_000_000L + chapter.toLong() * 1_000L + verse.toLong()

fun decodeKjvUiVerseId(id: Long): Triple<Int, Int, Int> {
    val bookIndex = (id / 1_000_000L).toInt()
    val chapter = ((id / 1_000L) % 1_000L).toInt()
    val verse = (id % 1_000L).toInt()
    return Triple(bookIndex, chapter, verse)
}
