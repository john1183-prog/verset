package com.johndev.verset.data

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseMigrationTest {
    @Test
    fun migrationOneToTwoAddsNullableContentDigestAndPreservesExistingRelease() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE resources (
                            resourceId TEXT NOT NULL PRIMARY KEY,
                            resourceType TEXT NOT NULL,
                            name TEXT NOT NULL,
                            sourceUrl TEXT,
                            licenseId TEXT,
                            licenseUrl TEXT,
                            attribution TEXT
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        CREATE TABLE resource_releases (
                            releaseId TEXT NOT NULL PRIMARY KEY,
                            resourceId TEXT NOT NULL,
                            version TEXT NOT NULL,
                            sourceRevision TEXT,
                            payloadSha256 TEXT,
                            installedAt INTEGER NOT NULL,
                            isVerified INTEGER NOT NULL,
                            isActive INTEGER NOT NULL,
                            FOREIGN KEY(resourceId) REFERENCES resources(resourceId)
                                ON UPDATE NO ACTION ON DELETE RESTRICT
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "CREATE INDEX index_resource_releases_resourceId ON resource_releases(resourceId)"
                    )
                    db.execSQL(
                        "CREATE UNIQUE INDEX index_resource_releases_resourceId_version " +
                            "ON resource_releases(resourceId, version)"
                    )
                    db.execSQL(
                        "INSERT INTO resources(resourceId, resourceType, name) " +
                            "VALUES ('test-resource', 'bible', 'Migration test')"
                    )
                    db.execSQL(
                        """
                        INSERT INTO resource_releases(
                            releaseId, resourceId, version, sourceRevision, payloadSha256,
                            installedAt, isVerified, isActive
                        ) VALUES (
                            'test-release', 'test-resource', '1', 'source-revision',
                            '0123456789abcdef', 1234, 1, 1
                        )
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    error("The test database must begin at schema version 1")
                }
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)

        try {
            val database = helper.writableDatabase
            val columns = mutableMapOf<String, Pair<String, Int>>()
            database.query("PRAGMA table_info(resource_releases)").use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                val typeIndex = cursor.getColumnIndexOrThrow("type")
                val notNullIndex = cursor.getColumnIndexOrThrow("notnull")
                while (cursor.moveToNext()) {
                    columns[cursor.getString(nameIndex)] =
                        cursor.getString(typeIndex) to cursor.getInt(notNullIndex)
                }
            }
            assertFalse("The version-1 schema must not already contain the new column", columns.containsKey("contentSha256"))

            AppDatabase.MIGRATION_1_2.migrate(database)

            assertEquals("TEXT" to 0, columnsAfterMigration(database)["contentSha256"])
            assertEquals(
                "Existing release metadata must survive the migration",
                "source-revision",
                database.query(
                    "SELECT sourceRevision FROM resource_releases WHERE releaseId = 'test-release'"
                ).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    cursor.getString(0)
                }
            )
            assertEquals(
                "Existing payload checksum must survive the migration",
                "0123456789abcdef",
                database.query(
                    "SELECT payloadSha256 FROM resource_releases WHERE releaseId = 'test-release'"
                ).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    cursor.getString(0)
                }
            )
            assertNull(
                "The newly added digest must be nullable for pre-existing rows",
                database.query(
                    "SELECT contentSha256 FROM resource_releases WHERE releaseId = 'test-release'"
                ).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    cursor.getString(0)
                }
            )
            assertEquals(
                "Existing resource-release indexes must remain present",
                2,
                database.query("PRAGMA index_list(resource_releases)").use { cursor ->
                    var count = 0
                    while (cursor.moveToNext()) count++
                    count
                }
            )
        } finally {
            helper.close()
        }
    }

    private fun columnsAfterMigration(database: SupportSQLiteDatabase): Map<String, Pair<String, Int>> {
        val columns = mutableMapOf<String, Pair<String, Int>>()
        database.query("PRAGMA table_info(resource_releases)").use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            val typeIndex = cursor.getColumnIndexOrThrow("type")
            val notNullIndex = cursor.getColumnIndexOrThrow("notnull")
            while (cursor.moveToNext()) {
                columns[cursor.getString(nameIndex)] =
                    cursor.getString(typeIndex) to cursor.getInt(notNullIndex)
            }
        }
        return columns
    }
}
