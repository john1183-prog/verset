package com.johndev.verset.export

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.johndev.verset.data.VerseTagEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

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
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertTrue("The exported PNG should decode", bitmap != null)
        assertEquals(1080, requireNotNull(bitmap).width)
        assertEquals(1350, requireNotNull(bitmap).height)
        bitmap.recycle()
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
