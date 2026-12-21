package com.johndev.verset.ui.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.johndev.verset.data.BookMeta
import java.util.Locale

data class ReferenceMatch(val book: BookMeta, val chapter: Int, val verse: Int?)

/**
 * Parses free-typed search input as a Bible reference so the search bar can jump
 * straight to a book/chapter/verse instead of only full-text matching.
 *
 * Handles: "John 3:16", "John 3", "Genesis", "gen 1" (partial book name prefix),
 * "1 John 4", "Song of Solomon 2:1". Partial book names are accepted only when
 * the prefix identifies exactly one book. Ambiguous input never silently opens
 * an arbitrary book.
 */
fun parseReference(query: String, books: List<BookMeta>): ReferenceMatch? {
    val trimmed = query.trim()
    if (trimmed.length < 2) return null

    val trailingNumbers = Regex("^(.*?)\\s+(\\d{1,3})(?::(\\d{1,3}))?$").find(trimmed)
    val bookPart: String
    var chapter: Int? = null
    var verse: Int? = null

    if (trailingNumbers != null) {
        bookPart = trailingNumbers.groupValues[1].trim()
        chapter = trailingNumbers.groupValues[2].toIntOrNull()
        verse = trailingNumbers.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull()
    } else {
        bookPart = trimmed
    }
    if (bookPart.length < 2) return null

    val bookPartLower = bookPart.lowercase(Locale.ROOT)
    val exactBook = books.firstOrNull { it.name.lowercase(Locale.ROOT) == bookPartLower }
    val book = exactBook ?: books
        .filter { it.name.lowercase(Locale.ROOT).startsWith(bookPartLower) }
        .singleOrNull()
        ?: return null

    val resolvedChapter = chapter ?: 1
    if (resolvedChapter !in 1..book.chapterCount) return null
    if (verse != null && verse <= 0) return null

    return ReferenceMatch(book, resolvedChapter, verse)
}

/**
 * Builds an AnnotatedString with each word of [query] bolded and colored where it
 * occurs in [text] (case-insensitive). Defined here so both ReaderScreen and
 * SearchPanel can use it without duplication.
 */
internal fun highlightMatches(text: String, query: String, highlightColor: Color): AnnotatedString {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (words.isEmpty()) return AnnotatedString(text)

    val ranges = mutableListOf<IntRange>()
    val lowerText = text.lowercase(Locale.ROOT)
    for (word in words) {
        val lowerWord = word.lowercase(Locale.ROOT)
        if (lowerWord.isEmpty()) continue
        var start = 0
        while (true) {
            val idx = lowerText.indexOf(lowerWord, start)
            if (idx == -1) break
            ranges.add(idx until idx + lowerWord.length)
            start = idx + lowerWord.length
        }
    }
    val merged = ranges.sortedBy { it.first }.fold(mutableListOf<IntRange>()) { acc, r ->
        val last = acc.lastOrNull()
        if (last != null && r.first <= last.last + 1) {
            acc[acc.size - 1] = last.first..maxOf(last.last, r.last)
        } else acc.add(r)
        acc
    }

    return buildAnnotatedString {
        var cursor = 0
        for (range in merged) {
            if (range.first > cursor) append(text.substring(cursor, range.first))
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = highlightColor, background = highlightColor.copy(alpha = 0.15f))) {
                append(text.substring(range.first, range.last + 1))
            }
            cursor = range.last + 1
        }
        if (cursor < text.length) append(text.substring(cursor))
    }
}
