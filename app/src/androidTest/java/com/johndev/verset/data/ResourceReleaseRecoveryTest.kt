package com.johndev.verset.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class ResourceReleaseRecoveryTest {
    @Test
    fun cleanupRemovesOnlyUnverifiedStagingReleases() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val manifest = context.assets.open("resource_packs/kjv_crossreferences_manifest.json")
                .bufferedReader()
                .use { JSONObject(it.readText()) }
            val dao = database.resourceDao()
            val resourceId = manifest.getString("resourceId")
            dao.insertResource(
                ResourceEntity(
                    resourceId = resourceId,
                    resourceType = "cross_reference",
                    name = "Recovery test resource"
                )
            )
            dao.insertRelease(
                ResourceReleaseEntity(
                    releaseId = "test.release.incomplete",
                    resourceId = resourceId,
                    version = "incomplete",
                    installedAt = 1L,
                    isVerified = false,
                    isActive = false
                )
            )
            dao.insertRelease(
                ResourceReleaseEntity(
                    releaseId = "test.release.verified",
                    resourceId = resourceId,
                    version = "verified",
                    installedAt = 2L,
                    isVerified = true,
                    isActive = true
                )
            )

            CrossReferenceLoader.refresh(context, database)
            assertNull(dao.releaseById("test.release.incomplete"))
            assertNotNull(dao.releaseById("test.release.verified"))
        } finally {
            database.close()
        }
    }
}
