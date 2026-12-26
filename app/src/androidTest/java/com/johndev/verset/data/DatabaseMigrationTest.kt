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
            val columns = columnsAfterMigration(database)
            assertFalse(
                "The version-1 schema must not already contain the new column",
                columns.containsKey("contentSha256")
            )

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
            val indexNames = mutableSetOf<String>()
            database.query("PRAGMA index_list(resource_releases)").use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) indexNames += cursor.getString(nameIndex)
            }
            assertTrue(indexNames.contains("index_resource_releases_resourceId"))
            assertTrue(indexNames.contains("index_resource_releases_resourceId_version"))
        } finally {
            helper.close()
        }
    }


    @Test
    fun migrationTwoToThreeDropsOnlyRedundantIndexesAndPreservesRows() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE resource_releases (releaseId TEXT NOT NULL PRIMARY KEY, resourceId TEXT NOT NULL, version TEXT NOT NULL)")
                    db.execSQL("CREATE UNIQUE INDEX index_resource_releases_resourceId_version ON resource_releases(resourceId, version)")
                    db.execSQL("CREATE INDEX index_resource_releases_resourceId ON resource_releases(resourceId)")
                    db.execSQL("INSERT INTO resource_releases VALUES ('release-1', 'resource-1', '1')")

                    db.execSQL("CREATE TABLE text_units (id INTEGER NOT NULL PRIMARY KEY, resourceReleaseId TEXT NOT NULL, unitType TEXT NOT NULL, sequence INTEGER NOT NULL)")
                    db.execSQL("CREATE INDEX index_text_units_resourceReleaseId_unitType_sequence ON text_units(resourceReleaseId, unitType, sequence)")
                    db.execSQL("CREATE INDEX index_text_units_resourceReleaseId ON text_units(resourceReleaseId)")
                    db.execSQL("INSERT INTO text_units VALUES (1, 'release-1', 'verse', 1)")

                    db.execSQL("CREATE TABLE surface_terms (resourceReleaseId TEXT NOT NULL, token TEXT NOT NULL, tokenLength INTEGER NOT NULL, initial TEXT NOT NULL, PRIMARY KEY(resourceReleaseId, token))")
                    db.execSQL("CREATE INDEX index_surface_terms_resourceReleaseId ON surface_terms(resourceReleaseId)")
                    db.execSQL("CREATE INDEX index_surface_terms_resourceReleaseId_tokenLength ON surface_terms(resourceReleaseId, tokenLength)")
                    db.execSQL("CREATE INDEX index_surface_terms_resourceReleaseId_initial ON surface_terms(resourceReleaseId, initial)")
                    db.execSQL("INSERT INTO surface_terms VALUES ('release-1', 'grace', 5, 'g')")

                    db.execSQL("CREATE TABLE resource_nodes (nodeKey TEXT NOT NULL PRIMARY KEY, resourceReleaseId TEXT NOT NULL, sourceKey TEXT NOT NULL)")
                    db.execSQL("CREATE UNIQUE INDEX index_resource_nodes_resourceReleaseId_sourceKey ON resource_nodes(resourceReleaseId, sourceKey)")
                    db.execSQL("CREATE INDEX index_resource_nodes_resourceReleaseId ON resource_nodes(resourceReleaseId)")
                    db.execSQL("INSERT INTO resource_nodes VALUES ('node-1', 'release-1', 'source-1')")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    error("The test database must begin at schema version 2")
                }
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)

        try {
            val database = helper.writableDatabase
            AppDatabase.MIGRATION_2_3.migrate(database)

            val rows = listOf(
                "SELECT releaseId FROM resource_releases" to "release-1",
                "SELECT id FROM text_units" to "1",
                "SELECT token FROM surface_terms" to "grace",
                "SELECT nodeKey FROM resource_nodes" to "node-1"
            )
            rows.forEach { (sql, expected) ->
                assertEquals("Migration must preserve existing rows", expected, database.query(sql).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    cursor.getString(0)
                })
            }

            val removedIndexes = listOf(
                "index_resource_releases_resourceId",
                "index_text_units_resourceReleaseId",
                "index_surface_terms_resourceReleaseId",
                "index_resource_nodes_resourceReleaseId"
            )
            removedIndexes.forEach { index ->
                assertFalse(
                    "Redundant index $index must be removed",
                    database.query(
                        "SELECT 1 FROM sqlite_master WHERE type='index' AND name=?",
                        arrayOf(index)
                    ).use { it.moveToFirst() }
                )
            }

            val requiredIndexes = mapOf(
                "resource_releases" to setOf("index_resource_releases_resourceId_version"),
                "text_units" to setOf("index_text_units_resourceReleaseId_unitType_sequence"),
                "surface_terms" to setOf(
                    "sqlite_autoindex_surface_terms_1",
                    "index_surface_terms_resourceReleaseId_tokenLength",
                    "index_surface_terms_resourceReleaseId_initial"
                ),
                "resource_nodes" to setOf("index_resource_nodes_resourceReleaseId_sourceKey")
            )
            requiredIndexes.forEach { (table, expected) ->
                val actual = mutableSetOf<String>()
                database.query("PRAGMA index_list($table)").use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) actual += cursor.getString(nameIndex)
                }
                assertTrue("Required indexes for $table must remain: $actual", actual.containsAll(expected))
            }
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
