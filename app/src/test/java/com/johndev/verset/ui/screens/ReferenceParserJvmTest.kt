package com.johndev.verset.ui.screens

import com.johndev.verset.data.BookMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/**
 * Fast host-side coverage for the pure reference parser. The instrumentation
 * counterpart remains in androidTest for device-level regression coverage.
 */
class ReferenceParserJvmTest {
    private val books = listOf(
        BookMeta(0, "Genesis", "OT", 50),
        BookMeta(17, "Job", "OT", 42),
        BookMeta(18, "Psalms", "OT", 150),
        BookMeta(22, "Song of Solomon", "OT", 8),
        BookMeta(42, "John", "NT", 21),
        BookMeta(49, "Philippians", "NT", 4),
        BookMeta(61, "1 John", "NT", 5),
        BookMeta(65, "Revelation", "NT", 22)
    )

    @Test
    fun parsesExactAndUniquePrefixReferences() {
        val exact = requireNotNull(parseReference("John 3:16", books))
        assertEquals("John", exact.book.name)
        assertEquals(3, exact.chapter)
        assertEquals(16, exact.verse)

        val prefix = requireNotNull(parseReference("gen 1", books))
        assertEquals("Genesis", prefix.book.name)
        assertEquals(1, prefix.chapter)
        assertNull(prefix.verse)
    }

    @Test
    fun parsesMultiWordAndNumberedBookNames() {
        assertEquals("Song of Solomon", requireNotNull(parseReference("Song of Solomon 2:1", books)).book.name)
        assertEquals("1 John", requireNotNull(parseReference("1 John 4", books)).book.name)
    }

    @Test
    fun rejectsAmbiguousBookPrefixesInsteadOfChoosingArbitrarily() {
        assertNull(parseReference("jo", books))
        assertNull(parseReference("j 3", books))
    }

    @Test
    fun rejectsOutOfRangeChaptersAndNonPositiveVerses() {
        assertNull(parseReference("Genesis 0", books))
        assertNull(parseReference("Genesis 51", books))
        assertNull(parseReference("John 22", books))
        assertNull(parseReference("John 3:0", books))
    }

    @Test
    fun bookMatchingIsIndependentOfDefaultLocale() {
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            val result = requireNotNull(parseReference("PHI 1:1", books))
            assertEquals("Philippians", result.book.name)
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun exactBookNameDefaultsToChapterOne() {
        val result = requireNotNull(parseReference("Revelation", books))
        assertEquals(1, result.chapter)
        assertNull(result.verse)
    }
}
