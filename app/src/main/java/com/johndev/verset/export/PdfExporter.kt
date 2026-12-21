package com.johndev.verset.export

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import com.johndev.verset.data.Tag
import com.johndev.verset.data.VerseTagEntry
import java.io.OutputStream

/** A named color scheme for exported verse PDFs, matching the image-card themes. */
enum class PdfTheme(
    val displayName: String,
    val background: String,
    val accent: String,
    val bodyText: String,
    val noteText: String
) {
    NAVY_GOLD("Navy & Gold", "#1B2A4A", "#C9A24B", "#FFFFFF", "#D8D8D8"),
    PARCHMENT("Parchment", "#F4E9CD", "#8B4A2C", "#3A2E1E", "#6B5B45"),
    CHARCOAL_ROSE("Charcoal & Rose", "#1E1E24", "#C97C7C", "#F2F2F2", "#B8B0B0"),
    FOREST("Forest", "#1E3A2E", "#8FBF7F", "#F4F4F0", "#C4D4C0")
}

/**
 * Writes a tag's verse and note list to the caller-selected destination.
 *
 * The caller owns [output]. Storage Access Framework is used by the UI, avoiding
 * legacy broad-storage permissions and keeping the destination under user control.
 */
object PdfExporter {

    private const val PAGE_WIDTH = 612
    private const val PAGE_HEIGHT = 792
    private const val MARGIN = 56f
    private const val ACCENT_BAR_WIDTH = 10f

    fun suggestedFileName(title: String): String =
        "verseweb_${sanitizeFileName(title)}.pdf"

    fun export(
        output: OutputStream,
        title: String,
        entries: List<Pair<VerseTagEntry, Tag>>,
        theme: PdfTheme = PdfTheme.NAVY_GOLD
    ) {
        val bgColor = Color.parseColor(theme.background)
        val accentColor = Color.parseColor(theme.accent)
        val bodyColor = Color.parseColor(theme.bodyText)
        val noteColor = Color.parseColor(theme.noteText)

        val bgPaint = Paint().apply { color = bgColor }
        val accentBarPaint = Paint().apply { color = accentColor }
        val titlePaint = Paint().apply {
            textSize = 22f
            isFakeBoldText = true
            color = bodyColor
            isAntiAlias = true
        }
        val refPaint = Paint().apply {
            textSize = 13f
            isFakeBoldText = true
            color = accentColor
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            textSize = 12f
            color = bodyColor
            isAntiAlias = true
        }
        val notePaint = Paint().apply {
            textSize = 11f
            color = noteColor
            isAntiAlias = true
        }

        val document = PdfDocument()
        try {
            var pageNumber = 1

            fun startPage(): PdfDocument.Page {
                val page = document.startPage(
                    PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                )
                page.canvas.drawRect(
                    0f, 0f, PAGE_WIDTH.toFloat(), PAGE_HEIGHT.toFloat(), bgPaint
                )
                page.canvas.drawRect(
                    0f, 0f, ACCENT_BAR_WIDTH, PAGE_HEIGHT.toFloat(), accentBarPaint
                )
                return page
            }

            var page = startPage()
            var canvas = page.canvas
            var y = MARGIN
            val maxTextWidth = PAGE_WIDTH - 2 * MARGIN

            fun ensureLineSpace(lineHeight: Float) {
                if (y + lineHeight > PAGE_HEIGHT - MARGIN) {
                    document.finishPage(page)
                    pageNumber++
                    page = startPage()
                    canvas = page.canvas
                    y = MARGIN
                }
            }

            // This helper deliberately captures the current page canvas and y position.
            // A page break therefore switches subsequent lines to the new page instead
            // of continuing to draw onto a page that has already been finished.
            fun drawWrappedText(text: String, paint: Paint, lineHeight: Float) {
                var line = StringBuilder()

                fun flushLine() {
                    if (line.isEmpty()) return
                    ensureLineSpace(lineHeight)
                    canvas.drawText(line.toString(), MARGIN, y, paint)
                    y += lineHeight
                    line = StringBuilder()
                }

                for (token in text.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
                    var remaining = token
                    while (paint.measureText(remaining) > maxTextWidth) {
                        val count = paint.breakText(remaining, true, maxTextWidth, null)
                        if (count <= 0) break
                        if (line.isNotEmpty()) flushLine()
                        line.append(remaining.substring(0, count))
                        flushLine()
                        remaining = remaining.substring(count)
                    }

                    if (remaining.isEmpty()) continue
                    val candidate = if (line.isEmpty()) remaining else "$line $remaining"
                    if (line.isNotEmpty() && paint.measureText(candidate) > maxTextWidth) {
                        flushLine()
                    }
                    if (line.isNotEmpty()) line.append(' ')
                    line.append(remaining)
                }
                flushLine()
            }

            drawWrappedText(title, titlePaint, 28f)
            y += 8f

            for ((entry, tag) in entries) {
                drawWrappedText(
                    "${entry.book} ${entry.chapter}:${entry.verse}  [${tag.name}]",
                    refPaint,
                    16f
                )
                drawWrappedText(entry.verseText, bodyPaint, 16f)
                if (entry.note.isNotBlank()) {
                    y += 4f
                    drawWrappedText("Note: ${entry.note}", notePaint, 14f)
                }
                y += 20f
            }

            document.finishPage(page)
            document.writeTo(output)
        } finally {
            document.close()
        }
    }

    /**
     * Free-text tag names are included in the suggested SAF filename. Strip path
     * separators, traversal markers and unsupported characters before returning it.
     */
    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9 _-]"), "")
            .replace(" ", "_")
            .trim('_', '.', ' ')
            .ifBlank { "export" }
            .take(80)
}
