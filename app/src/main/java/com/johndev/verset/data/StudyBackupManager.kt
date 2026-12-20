package com.johndev.verset.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONObject
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Versioned, offline backup of user-authored study data.
 *
 * Scripture and verified resource packs are deliberately excluded. Restore first
 * streams and validates into an independent, disk-backed SQLite database. The live
 * study tables are replaced only after staging succeeds, in one transaction.
 */
class StudyBackupManager(private val database: AppDatabase) {
    data class Summary(val tableCounts: Map<String, Int>) {
        val totalRecords: Int get() = tableCounts.values.sum()
    }

    fun exportTo(output: OutputStream): Summary {
        val sqlite = database.openHelper.writableDatabase
        val counts = linkedMapOf<String, Int>()
        val writer = JsonWriter(OutputStreamWriter(LimitedOutputStream(output), StandardCharsets.UTF_8))

        sqlite.beginTransaction()
        try {
            writer.beginObject()
                .name("format").value(FORMAT)
                .name("version").value(VERSION)
                .name("createdAt").value(System.currentTimeMillis())
                .name("tables").beginObject()

            for (table in EXPORT_ORDER) {
                val columns = tableSchema(sqlite, table).map { it.name }
                var rowCount = 0
                writer.name(table).beginObject()
                writer.name("columns").beginArray()
                columns.forEach(writer::value)
                writer.endArray()
                writer.name("rows").beginArray()

                sqlite.query("SELECT * FROM ${quote(table)}").use { cursor ->
                    while (cursor.moveToNext()) {
                        rowCount++
                        require(rowCount <= MAX_ROWS_PER_TABLE) {
                            "The $table table exceeds the backup safety limit."
                        }
                        writer.beginObject()
                        columns.forEachIndexed { index, column ->
                            writer.name(column)
                            writeCursorValue(writer, cursor, index)
                        }
                        writer.endObject()
                    }
                }
                writer.endArray().endObject()
                counts[table] = rowCount
            }

            writer.endObject().endObject()
            writer.flush()
            sqlite.setTransactionSuccessful()
        } finally {
            sqlite.endTransaction()
        }
        return Summary(counts)
    }

    fun restoreFrom(input: InputStream): Summary {
        val liveDb = database.openHelper.writableDatabase
        val schemas = EXPORT_ORDER.associateWith { tableSchema(liveDb, it) }
        val stageFile = createStageFile(liveDb)
        var stageDb: SQLiteDatabase? = null

        try {
            stageDb = SQLiteDatabase.openOrCreateDatabase(stageFile, null)
            createStageTables(stageDb, schemas)

            val counts = linkedMapOf<String, Int>()
            stageDb.beginTransaction()
            try {
                streamAndStage(input, schemas, stageDb, counts)
                stageDb.setTransactionSuccessful()
            } finally {
                stageDb.endTransaction()
            }

            // The input is now fully parsed, type-checked, row-limited and staged.
            // Only this short replacement phase can modify the user's live records.
            liveDb.beginTransaction()
            try {
                for (table in DELETE_ORDER) {
                    liveDb.execSQL("DELETE FROM ${quote(table)}")
                }
                for (table in EXPORT_ORDER) {
                    val columns = schemas.getValue(table).map { it.name }
                    stageDb.rawQuery("SELECT * FROM ${quote(stageTable(table))}", null).use { cursor ->
                        while (cursor.moveToNext()) {
                            val values = cursor.toContentValues(columns)
                            val inserted = liveDb.insert(
                                table,
                                SQLiteDatabase.CONFLICT_ABORT,
                                values
                            )
                            check(inserted != -1L) {
                                "Could not restore a record in $table."
                            }
                        }
                    }
                }
                liveDb.query("PRAGMA foreign_key_check").use { cursor ->
                    check(!cursor.moveToFirst()) {
                        "The backup contains invalid study-data references."
                    }
                }
                liveDb.setTransactionSuccessful()
            } finally {
                liveDb.endTransaction()
            }
            return Summary(counts)
        } finally {
            try {
                stageDb?.close()
            } finally {
                deleteStageFiles(stageFile)
            }
        }
    }

    /**
     * The staging file is placed beside the live database when possible, keeping it
     * on the app's private storage volume. In-memory Room tests use the app temp dir.
     */
    private fun createStageFile(liveDb: SupportSQLiteDatabase): File {
        val livePath = liveDb.path
        val parent = if (!livePath.isNullOrBlank() && livePath != ":memory:") {
            File(livePath).absoluteFile.parentFile
        } else {
            null
        } ?: File(System.getProperty("java.io.tmpdir") ?: ".").absoluteFile

        val directory = File(parent, "verseweb-restore-staging")
        check(directory.isDirectory || directory.mkdirs()) {
            "Could not create private restore staging storage."
        }
        return File.createTempFile("restore-", ".sqlite", directory)
    }

    private fun deleteStageFiles(file: File) {
        file.delete()
        File(file.path + "-journal").delete()
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
    }

    private fun createStageTables(
        stageDb: SQLiteDatabase,
        schemas: Map<String, List<ColumnSchema>>
    ) {
        for (table in EXPORT_ORDER) {
            val definitions = schemas.getValue(table).joinToString(",") { column ->
                // Staging deliberately has no constraints. The live Room schema remains
                // authoritative and enforces all constraints during the final insert.
                "${quote(column.name)} ${column.declaredType}"
            }
            stageDb.execSQL("CREATE TABLE ${quote(stageTable(table))} ($definitions)")
        }
    }

    private fun streamAndStage(
        input: InputStream,
        schemas: Map<String, List<ColumnSchema>>,
        stageDb: SQLiteDatabase,
        counts: MutableMap<String, Int>
    ) {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val reader = JsonReader(InputStreamReader(NonClosingInputStream(BoundedInputStream(input)), decoder))
        reader.isLenient = false

        try {
            reader.beginObject()
            expectName(reader, "format")
            require(reader.nextString() == FORMAT) {
                "This is not a VerseWeb study backup."
            }
            expectName(reader, "version")
            require(nextJsonLong(reader) == VERSION.toLong()) {
                "This backup version is not supported."
            }
            expectName(reader, "createdAt")
            require(nextJsonLong(reader) > 0L) { "Backup timestamp is invalid." }
            expectName(reader, "tables")
            reader.beginObject()

            for (table in EXPORT_ORDER) {
                expectName(reader, table)
                val columns = schemas.getValue(table)
                val count = readAndStageTable(reader, table, columns, stageDb)
                counts[table] = count
            }

            require(!reader.hasNext()) {
                "Backup contains an unsupported or duplicate table."
            }
            reader.endObject()
            reader.endObject()
            require(reader.peek() == JsonToken.END_DOCUMENT) {
                "Backup contains trailing data."
            }

        } finally {
            // Close parser/decoder wrappers on every path without taking ownership
            // of the caller's stream (NonClosingInputStream enforces that contract).
            reader.close()
        }
    }

    private fun readAndStageTable(
        reader: JsonReader,
        table: String,
        schema: List<ColumnSchema>,
        stageDb: SQLiteDatabase
    ): Int {
        val expectedColumns = schema.map { it.name }
        val schemaByName = schema.associateBy { it.name }
        reader.beginObject()

        expectName(reader, "columns")
        reader.beginArray()
        val suppliedColumns = mutableListOf<String>()
        while (reader.hasNext()) suppliedColumns += reader.nextString()
        reader.endArray()
        require(suppliedColumns == expectedColumns) {
            "The $table schema does not match this app version."
        }

        expectName(reader, "rows")
        reader.beginArray()
        var rowCount = 0
        while (reader.hasNext()) {
            rowCount++
            require(rowCount <= MAX_ROWS_PER_TABLE) {
                "The $table table exceeds the backup safety limit."
            }
            val values = readRow(reader, table, expectedColumns, schemaByName)
            val inserted = stageDb.insertWithOnConflict(
                stageTable(table),
                null,
                values,
                SQLiteDatabase.CONFLICT_ABORT
            )
            check(inserted != -1L) { "Could not stage a record in $table." }
        }
        reader.endArray()
        reader.endObject()
        return rowCount
    }

    private fun readRow(
        reader: JsonReader,
        table: String,
        expectedColumns: List<String>,
        schemaByName: Map<String, ColumnSchema>
    ): ContentValues {
        val values = ContentValues(expectedColumns.size)
        val seen = HashSet<String>(expectedColumns.size)
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            require(seen.add(name)) {
                "A record in $table contains a duplicate field."
            }
            val column = schemaByName[name]
                ?: error("A record in $table contains an unexpected field.")
            val value = readJsonValue(reader)
            validateJsonValue(table, column, value)
            putJsonValue(values, name, value)
        }
        reader.endObject()
        require(seen.size == expectedColumns.size && seen.containsAll(expectedColumns)) {
            "A record in $table has missing fields."
        }
        return values
    }

    private fun readJsonValue(reader: JsonReader): Any = when (reader.peek()) {
        JsonToken.STRING -> reader.nextString()
        JsonToken.NUMBER -> {
            val number = reader.nextString()
            if (number.any { it == '.' || it == 'e' || it == 'E' }) {
                number.toDoubleOrNull()?.takeIf(Double::isFinite)
                    ?: error("Backup contains an invalid number.")
            } else {
                number.toLongOrNull()
                    ?: error("Backup contains an invalid integer.")
            }
        }
        JsonToken.NULL -> {
            reader.nextNull()
            JSONObject.NULL
        }
        JsonToken.BEGIN_OBJECT -> {
            reader.beginObject()
            val marker = reader.nextName()
            require(marker == BLOB_MARKER) { "Backup contains an unsupported object value." }
            val encoded = reader.nextString()
            require(!reader.hasNext()) { "Backup contains an unsupported object value." }
            reader.endObject()
            JSONObject().put(BLOB_MARKER, encoded)
        }
        else -> error("Backup contains an unsupported JSON value.")
    }

    private fun nextJsonLong(reader: JsonReader): Long {
        require(reader.peek() == JsonToken.NUMBER) {
            "Backup contains a value with the wrong JSON type."
        }
        val raw = reader.nextString()
        require(raw.matches(Regex("-?(0|[1-9][0-9]*)"))) {
            "Backup contains an invalid integer."
        }
        return raw.toLongOrNull() ?: error("Backup contains an out-of-range integer.")
    }

    private fun expectName(reader: JsonReader, expected: String) {
        require(reader.hasNext() && reader.nextName() == expected) {
            "Backup is missing or reorders required field $expected."
        }
    }

    private fun Cursor.toContentValues(columns: List<String>): ContentValues {
        val values = ContentValues(columns.size)
        columns.forEachIndexed { index, column ->
            when (getType(index)) {
                Cursor.FIELD_TYPE_NULL -> values.putNull(column)
                Cursor.FIELD_TYPE_INTEGER -> values.put(column, getLong(index))
                Cursor.FIELD_TYPE_FLOAT -> values.put(column, getDouble(index))
                Cursor.FIELD_TYPE_STRING -> values.put(column, getString(index))
                Cursor.FIELD_TYPE_BLOB -> values.put(column, getBlob(index))
                else -> error("Staging database contains an unsupported SQLite value.")
            }
        }
        return values
    }

    private data class ColumnSchema(
        val name: String,
        val declaredType: String,
        val notNull: Boolean,
        val primaryKeyPosition: Int
    )

    private fun tableSchema(db: SupportSQLiteDatabase, table: String): List<ColumnSchema> {
        require(table in EXPORT_ORDER) { "Unsupported backup table." }
        val columns = mutableListOf<ColumnSchema>()
        db.query("PRAGMA table_info(${quote(table)})").use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            val typeIndex = cursor.getColumnIndexOrThrow("type")
            val notNullIndex = cursor.getColumnIndexOrThrow("notnull")
            val primaryKeyIndex = cursor.getColumnIndexOrThrow("pk")
            while (cursor.moveToNext()) {
                columns += ColumnSchema(
                    name = cursor.getString(nameIndex),
                    declaredType = (cursor.getString(typeIndex) ?: "").uppercase(),
                    notNull = cursor.getInt(notNullIndex) != 0,
                    primaryKeyPosition = cursor.getInt(primaryKeyIndex)
                )
            }
        }
        check(columns.isNotEmpty()) { "Required study table $table is unavailable." }
        return columns
    }

    private fun validateJsonValue(table: String, column: ColumnSchema, value: Any) {
        if (value === JSONObject.NULL) {
            require(!column.notNull && column.primaryKeyPosition == 0) {
                "Backup contains NULL for required field $table.${column.name}."
            }
            return
        }

        val valid = when (sqliteAffinity(column.declaredType)) {
            "INTEGER" -> value is Int || value is Long
            "REAL" -> (value is Int || value is Long || value is Double) &&
                (value !is Double || value.isFinite())
            "TEXT" -> value is String
            "BLOB" -> value is JSONObject && value.length() == 1 &&
                value.has(BLOB_MARKER) && value.opt(BLOB_MARKER) is String
            "NUMERIC" -> value is Int || value is Long ||
                (value is Double && value.isFinite()) || value is String
            else -> false
        }
        require(valid) {
            "Backup contains a value with the wrong type for $table.${column.name}."
        }

        if (value is JSONObject) {
            val encoded = value.getString(BLOB_MARKER)
            val decoded = decodeCanonicalBase64(encoded)
            require(Base64.encodeToString(decoded, Base64.NO_WRAP) == encoded) {
                "Backup contains invalid binary data."
            }
        }
    }

    private fun sqliteAffinity(declaredType: String): String = when {
        "INT" in declaredType -> "INTEGER"
        listOf("CHAR", "CLOB", "TEXT").any(declaredType::contains) -> "TEXT"
        declaredType.isEmpty() || "BLOB" in declaredType -> "BLOB"
        listOf("REAL", "FLOA", "DOUB").any(declaredType::contains) -> "REAL"
        else -> "NUMERIC"
    }

    private fun decodeCanonicalBase64(encoded: String): ByteArray {
        val decoded = try {
            Base64.decode(encoded, Base64.DEFAULT)
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Backup contains invalid binary data.")
        }
        require(Base64.encodeToString(decoded, Base64.NO_WRAP) == encoded) {
            "Backup contains invalid binary data."
        }
        return decoded
    }

    private fun writeCursorValue(writer: JsonWriter, cursor: Cursor, index: Int) {
        when (cursor.getType(index)) {
            Cursor.FIELD_TYPE_NULL -> writer.nullValue()
            Cursor.FIELD_TYPE_INTEGER -> writer.value(cursor.getLong(index))
            Cursor.FIELD_TYPE_FLOAT -> writer.value(cursor.getDouble(index))
            Cursor.FIELD_TYPE_STRING -> writer.value(cursor.getString(index))
            Cursor.FIELD_TYPE_BLOB -> writer.beginObject()
                .name(BLOB_MARKER)
                .value(Base64.encodeToString(cursor.getBlob(index), Base64.NO_WRAP))
                .endObject()
            else -> error("Unsupported SQLite value in backup.")
        }
    }

    private fun putJsonValue(values: ContentValues, key: String, value: Any) {
        when {
            value === JSONObject.NULL -> values.putNull(key)
            value is JSONObject && value.has(BLOB_MARKER) ->
                values.put(key, decodeCanonicalBase64(value.getString(BLOB_MARKER)))
            value is String -> values.put(key, value)
            value is Int -> values.put(key, value)
            value is Long -> values.put(key, value)
            value is Double -> {
                require(value.isFinite()) { "Backup contains a non-finite number." }
                values.put(key, value)
            }
            else -> error("Backup contains an unsupported value.")
        }
    }

    private fun stageTable(table: String) = "stage_$table"

    private fun quote(identifier: String): String {
        require(identifier.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) {
            "Invalid SQLite identifier."
        }
        return "`$identifier`"
    }

    private class BoundedInputStream(input: InputStream) : FilterInputStream(input) {
        private var bytesRead = 0L

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) account(1)
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val count = super.read(buffer, offset, length)
            if (count > 0) account(count)
            return count
        }

        // FilterInputStream.skip() delegates directly to the wrapped stream and
        // would otherwise bypass the byte limit. Route skips through bounded reads.
        override fun skip(byteCount: Long): Long {
            if (byteCount <= 0L) return 0L
            val buffer = ByteArray(minOf(8 * 1024L, byteCount).toInt())
            var skipped = 0L
            while (skipped < byteCount) {
                val count = read(buffer, 0, minOf(buffer.size.toLong(), byteCount - skipped).toInt())
                if (count < 0) break
                skipped += count
            }
            return skipped
        }

        private fun account(count: Int) {
            bytesRead += count
            if (bytesRead > MAX_BACKUP_BYTES) {
                throw IOException("Backup is larger than the supported 20 MB limit.")
            }
        }
    }

    private class NonClosingInputStream(input: InputStream) : FilterInputStream(input) {
        override fun close() = Unit
    }

    private inner class LimitedOutputStream(private val delegate: OutputStream) : OutputStream() {
        private var written = 0

        override fun write(value: Int) {
            ensureCapacity(1)
            delegate.write(value)
            written++
        }

        override fun write(buffer: ByteArray, offset: Int, length: Int) {
            ensureCapacity(length)
            delegate.write(buffer, offset, length)
            written += length
        }

        private fun ensureCapacity(additional: Int) {
            require(additional >= 0 && written.toLong() + additional <= MAX_BACKUP_BYTES) {
                "Backup is larger than the supported 20 MB limit."
            }
        }

        override fun flush() = delegate.flush()
    }

    companion object {
        private const val FORMAT = "verseweb-study-backup"
        private const val VERSION = 1
        private const val MAX_BACKUP_BYTES = 20 * 1024 * 1024
        private const val MAX_ROWS_PER_TABLE = 100_000
        private const val BLOB_MARKER = "__verseweb_blob_base64"

        private val EXPORT_ORDER = listOf(
            "study_targets", "study_notes", "tags", "study_collections", "study_sessions",
            "note_targets", "tag_assignments", "bookmarks", "highlights", "collection_items",
            "reading_events", "session_targets", "personal_relationships",
            "study_workspace_states", "reading_positions"
        )
        private val DELETE_ORDER = EXPORT_ORDER.asReversed()
    }
}
