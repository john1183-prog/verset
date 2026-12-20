package com.johndev.verset.export

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(AndroidJUnit4::class)
class ImageCardExporterTest {

    @Test
    fun safExportWritesValidPngWithoutClosingCallerStream() {
        val output = object : ByteArrayOutputStream() {
            var closedByExporter = false

            override fun close() {
                closedByExporter = true
                super.close()
            }
        }

        val exported = ImageCardExporter.exportTo(
            output = output,
            items = listOf(
                VerseCardItem(
                    reference = "John 3:16",
                    verseText = "For God so loved the world."
                )
            ),
            note = "Remember the context.",
            tagLabel = "Promises",
            theme = CardTheme.PARCHMENT,
            font = ImageFont.SERIF,
            align = ImageAlign.CENTER
        )

        assertTrue("A non-empty verse card should export", exported)
        assertFalse("The exporter must not close a caller-owned stream", output.closedByExporter)
        val bytes = output.toByteArray()
        assertTrue("PNG output should not be empty", bytes.size > 1_000)
        assertEquals(0x89, bytes[0].toInt() and 0xff)
        assertEquals('P'.code, bytes[1].toInt().toChar().code)
        val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) {
            "The exported PNG should decode"
        }
        assertEquals(1080, bitmap.width)
        assertEquals(1350, bitmap.height)
        bitmap.recycle()
    }

    @Test
    fun cacheShareExportReturnsReadableScopedContentUri() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val uri = ImageCardExporter.exportToCache(
            context = context,
            items = listOf(VerseCardItem("John 3:16", "For God so loved the world.")),
            note = "",
            tagLabel = "Shared",
            theme = CardTheme.NAVY_GOLD
        )

        assertEquals("content", uri.scheme)
        try {
            val bytes = requireNotNull(context.contentResolver.openInputStream(uri)).use { it.readBytes() }
            val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) {
                "The shared content URI must expose a valid PNG."
            }
            assertEquals(1080, bitmap.width)
            assertEquals(1350, bitmap.height)
            bitmap.recycle()
        } finally {
            File(context.cacheDir, "shared-images").deleteRecursively()
        }
    }

    @Test
    fun suggestedFileNameCannotContainPathComponents() {
        assertEquals(
            "verseweb_Private_Tag.png",
            ImageCardExporter.suggestedFileName("../../Private Tag/?.")
        )
        assertEquals(
            "verseweb_verse_card.png",
            ImageCardExporter.suggestedFileName("///")
        )
    }
}
