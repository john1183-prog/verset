package com.johndev.verset.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LegacyDatabaseCleanupTest {
    @Test
    fun removesOldRoomDatabaseWithoutTouchingTheNewDatabase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext.createDeviceProtectedStorageContext()
        val legacy = context.openOrCreateDatabase("verset.db", 0, null)
        legacy.execSQL("CREATE TABLE IF NOT EXISTS legacy_marker (value TEXT NOT NULL)")
        legacy.execSQL("INSERT INTO legacy_marker(value) VALUES ('obsolete')")
        legacy.close()

        val current = context.openOrCreateDatabase("verset-v2.db", 0, null)
        current.execSQL("CREATE TABLE IF NOT EXISTS v2_marker (value TEXT NOT NULL)")
        current.close()

        assertTrue(context.getDatabasePath("verset.db").exists())
        assertTrue(context.getDatabasePath("verset-v2.db").exists())

        LegacyDatabaseCleanup.deleteLegacyDatabase(context)

        assertFalse(context.getDatabasePath("verset.db").exists())
        assertTrue(context.getDatabasePath("verset-v2.db").exists())
        context.deleteDatabase("verset-v2.db")
    }
}
