package com.johndev.verset.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.johndev.verset.VersetApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PassageAnchorRecoveryTest {
    @Test
    fun corruptedCanonicalAnchorMetadataIsRepairedDuringBootstrap() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation()
            .targetContext.applicationContext as VersetApp
        withTimeout(180_000) {
            BibleLoadState.isLoading.first { isLoading -> !isLoading }
        }
        assertNull("Initial Bible bootstrap must succeed", BibleLoadState.errorMessage.value)

        val database = app.db
        val activeRelease = requireNotNull(
            database.resourceDao().activeRelease(BibleResourceIds.KJV_RESOURCE)
        )
        val genesis = requireNotNull(database.verseDao().byReference(0, 1, 1))
        val passageKey = genesis.passageKey

        database.openHelper.writableDatabase.execSQL(
            "UPDATE passage_anchors SET bookOrder = 1 WHERE stableKey = ?",
            arrayOf(passageKey)
        )
        assertEquals(
            "The test must corrupt the canonical anchor metadata",
            1,
            scalar(
                database,
                "SELECT bookOrder FROM passage_anchors WHERE stableKey = ?",
                passageKey
            )
        )

        BibleLoader.loadIfNeeded(app, database)

        val repairedOrder = scalar(
            database,
            "SELECT bookOrder FROM passage_anchors WHERE stableKey = ?",
            passageKey
        )
        assertEquals("Bootstrap must restore the canonical book order", 0, repairedOrder)
        assertEquals(
            "The original release must be fully reinstalled",
            31_102,
            database.verseDao().countForRelease(activeRelease.releaseId)
        )
        assertTrue(
            "Genesis 1:1 must resolve again after anchor repair",
            requireNotNull(database.verseDao().byReference(0, 1, 1))
                .text.startsWith("In the beginning")
        )
        assertNotNull(
            "A verified KJV release must be active after recovery",
            database.resourceDao().activeRelease(BibleResourceIds.KJV_RESOURCE)
        )
        assertTrue(
            "Recovery must leave no foreign-key violations",
            database.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use {
                !it.moveToFirst()
            }
        )
    }

    private fun scalar(database: AppDatabase, sql: String, value: String): Int =
        database.openHelper.readableDatabase.query(sql, arrayOf(value)).use { cursor ->
            check(cursor.moveToFirst())
            cursor.getInt(0)
        }
}
