package com.johndev.verset.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import android.util.JsonWriter
import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

/**
 * Versioned, offline backup of user-authored study data.
 *
 * Scripture and verified resource packs are deliberately excluded. Restoring replaces
 * the personal-study dataset as one SQLite transaction; a malformed backup cannot
 * leave a partially restored library.
 */
class StudyBackupManager(private val database: AppDatabase) {
    data class Summary(val tableCounts: Map<String, Int>) {
        val totalRecords: Int get() = tableCounts.values.sum()
    }

    fun exportTo(output: OutputStream): Summary {
        val sqlite = database.openHelper.writableDatabase
        val counts = linkedMapOf<String, Int>()
        val writer = JsonWriter(OutputStreamWriter(LimitedOutputStream(output), StandardCharsets.UTF_8))

        // A single SQLite transaction keeps all exported tables from representing
        // different moments if another part of the app changes study data mid-export.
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
        val bytes = readBounded(input)
        require(bytes.isNotEmpty() && bytes.size <= MAX_BACKUP_BYTES) {
            "Backup is empty or exceeds the supported 20 MB limit."
        }
        val root = JSONObject(String(bytes, StandardCharsets.UTF_8))
        require(root.optString("format") == FORMAT) { "This is not a VerseWeb study backup." }
        require(root.optInt("version", -1) == VERSION) { "This backup version is not supported." }
        val tables = root.optJSONObject("tables")
            ?: error("Backup is missing its study data.")
        require(tables.length() == EXPORT_ORDER.size &&
            EXPORT_ORDER.all(tables::has)) {
            "Backup is incomplete or contains an unsupported table set."
        }

        val sqlite = database.openHelper.writableDatabase
        val prepared = linkedMapOf<String, List<ContentValues>>()
        val counts = linkedMapOf<String, Int>()

        // Validate every table, column and row before touching existing user data.
        for (table in EXPORT_ORDER) {
            val tableJson = tables.getJSONObject(table)
            val schema = tableSchema(sqlite, table)
            val expectedColumns = schema.map { it.name }
            val schemaByName = schema.associateBy { it.name }
            val suppliedColumns = tableJson.getJSONArray("columns").toStringList()
            require(suppliedColumns == expectedColumns) {
                "The $table schema does not match this app version."
            }
            val rows = tableJson.getJSONArray("rows")
            require(rows.length() <= MAX_ROWS_PER_TABLE) {
                "The $table table exceeds the backup safety limit."
            }
            val values = ArrayList<ContentValues>(rows.length())
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                require(row.length() == expectedColumns.size &&
                    expectedColumns.all(row::has)) {
                    "A record in $table has missing or unexpected fields."
                }
                val content = ContentValues()
                for (column in expectedColumns) {
                    val value = row.get(column)
                    validateJsonValue(table, schemaByName.getValue(column), value)
                    putJsonValue(content, column, value)
                }
                values += content
            }
            prepared[table] = values
            counts[table] = values.size
        }

        sqlite.beginTransaction()
        try {
            for (table in DELETE_ORDER) {
                sqlite.execSQL("DELETE FROM ${quote(table)}")
            }
            for (table in EXPORT_ORDER) {
                for (row in prepared.getValue(table)) {
                    val inserted = sqlite.insert(table, SQLiteDatabase.CONFLICT_ABORT, row)
                    check(inserted != -1L) { "Could not restore a record in $table." }
                }
            }
            sqlite.query("PRAGMA foreign_key_check").use { cursor ->
                check(!cursor.moveToFirst()) {
                    "The backup contains invalid study-data references."
                }
            }
            sqlite.setTransactionSuccessful()
        } finally {
            sqlite.endTransaction()
        }
        return Summary(counts)
    }

    private fun readBounded(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= MAX_BACKUP_BYTES) {
                "Backup is larger than the supported 20 MB limit."
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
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
                    declaredType = cursor.getString(typeIndex).uppercase(),
                    notNull = cursor.getInt(notNullIndex) != 0,
                    primaryKeyPosition = cursor.getInt(primaryKeyIndex)
                )
            }
        }
        check(columns.isNotEmpty()) { "Required study table $table is unavailable." }
        return columns
    }

    /** Reject SQLite's permissive coercions before any existing study rows are deleted. */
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
            "NUMERIC" -> (value is Int || value is Long) ||
                (value is Double && value.isFinite()) || value is String
            else -> false
        }
        require(valid) {
            "Backup contains a value with the wrong type for $table.${column.name}."
        }
        if (value is JSONObject) {
            val encoded = value.getString(BLOB_MARKER)
            val decoded = try {
                Base64.decode(encoded, Base64.DEFAULT)
            } catch (_: IllegalArgumentException) {
                throw IllegalArgumentException("Backup contains invalid binary data.")
            }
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
            value is JSONObject && value.has(BLOB_MARKER) -> {
                val encoded = value.getString(BLOB_MARKER)
                val decoded = Base64.decode(encoded, Base64.DEFAULT)
                require(Base64.encodeToString(decoded, Base64.NO_WRAP) == encoded) {
                    "Backup contains invalid binary data."
                }
                values.put(key, decoded)
            }
            value is String -> values.put(key, value)
            value is Boolean -> values.put(key, if (value) 1 else 0)
            value is Int -> values.put(key, value)
            value is Long -> values.put(key, value)
            value is Double -> {
                require(value.isFinite()) { "Backup contains a non-finite number." }
                values.put(key, value)
            }
            value is Number -> values.put(key, value.toLong())
            else -> error("Backup contains an unsupported value.")
        }
    }

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).map { getString(it) }

    private fun quote(identifier: String): String {
        require(identifier.matches(Regex("[a-z_]+"))) { "Invalid SQLite identifier." }
        return "`$identifier`"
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

        // Parents precede dependants on restore.
        private val EXPORT_ORDER = listOf(
            "study_targets", "study_notes", "tags", "study_collections", "study_sessions",
            "note_targets", "tag_assignments", "bookmarks", "highlights", "collection_items",
            "reading_events", "session_targets", "personal_relationships",
            "study_workspace_states", "reading_positions"
        )
        // Dependants are cleared before their parents.
        private val DELETE_ORDER = EXPORT_ORDER.asReversed()
    }
}
