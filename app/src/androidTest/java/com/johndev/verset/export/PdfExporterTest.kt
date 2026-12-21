package com.johndev.verset.export

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.johndev.verset.data.Tag
import com.johndev.verset.data.VerseTagEntry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(AndroidJUnit4::class)
class PdfExporterTest {

    @Test
    fun longVerseAndNoteRenderAcrossPagesWithoutClosingCallerStream() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val output = object : ByteArrayOutputStream() {
            var closedByExporter = false

            override fun close() {
                closedByExporter = true
                super.close()
            }
        }
        val entry = VerseTagEntry(
            book = "Psalms",
            chapter = 119,
            verse = 1,
            verseText = "Scripture text ".repeat(700),
            note = "Personal study note ".repeat(700)
        )

        PdfExporter.export(
            output = output,
            title = "Long export regression",
            entries = listOf(entry to Tag(name = "Long study")),
            theme = PdfTheme.PARCHMENT
        )

        assertFalse("The exporter must not close a caller-owned output stream", output.closedByExporter)
        val bytes = output.toByteArray()
        assertTrue("A PDF document should be written", bytes.size > 1_000)
        assertEquals("%PDF-", String(bytes.copyOfRange(0, 5), Charsets.US_ASCII))

        val file = File(context.cacheDir, "pdf-pagination-regression.pdf")
        try {
            file.writeBytes(bytes)
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    assertTrue(
                        "Long verse and note content must continue onto subsequent pages",
                        renderer.pageCount > 1
                    )
                }
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun suggestedFileNameCannotContainPathComponents() {
        assertEquals(
            "verseweb_Private_Tag.pdf",
            PdfExporter.suggestedFileName("../../Private Tag/?.")
        )
        assertEquals(
            "verseweb_export.pdf",
            PdfExporter.suggestedFileName("///")
        )
    }
}
