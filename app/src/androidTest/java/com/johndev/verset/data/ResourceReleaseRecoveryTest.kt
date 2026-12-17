package com.johndev.verset.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ResourceReleaseRecoveryTest {
    @Test
    fun failedInstallCleanupPreservesVerifiedRelease() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val resourceId = "test.resource.cleanup"
            val dao = database.resourceDao()
            dao.insertResource(
                ResourceEntity(
                    resourceId = resourceId,
                    resourceType = "cross_reference",
                    name = "Cleanup test resource"
                )
            )
            dao.insertRelease(
                ResourceReleaseEntity(
                    releaseId = "test.release.failed",
                    resourceId = resourceId,
                    version = "failed",
                    installedAt = 1L,
                    isVerified = false,
                    isActive = false
                )
            )
            dao.insertRelease(
                ResourceReleaseEntity(
                    releaseId = "test.release.known-good",
                    resourceId = resourceId,
                    version = "known-good",
                    installedAt = 2L,
                    isVerified = true,
                    isActive = true
                )
            )

            CrossReferenceLoader.discardUnverifiedRelease(database, "test.release.failed")

            assertNull(dao.releaseById("test.release.failed"))
            assertNotNull(dao.releaseById("test.release.known-good"))
        } finally {
            database.close()
        }
    }

    @Test
    fun retryCannotReplaceVerifiedReleaseAfterIntegrityFailure() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val resourceId = "test.resource.retry"
            val releaseId = "test.release.verified-retry"
            val dao = database.resourceDao()
            dao.insertResource(
                ResourceEntity(
                    resourceId = resourceId,
                    resourceType = "cross_reference",
                    name = "Verified retry test resource"
                )
            )
            dao.insertRelease(
                ResourceReleaseEntity(
                    releaseId = releaseId,
                    resourceId = resourceId,
                    version = "verified",
                    installedAt = 1L,
                    isVerified = true,
                    isActive = true
                )
            )

            var rejected = false
            try {
                CrossReferenceLoader.requireReplaceableStagingRelease(
                    dao.releaseById(releaseId)
                )
            } catch (_: IllegalStateException) {
                rejected = true
            }

            assertTrue(rejected)
            assertNotNull(dao.releaseById(releaseId))
        } finally {
            database.close()
        }
    }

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
            database.provenanceDao().insertSource(
                ProvenanceSourceEntity(
                    sourceId = "test.recovery.source",
                    sourceKey = "test-recovery-source",
                    name = "Recovery test source"
                )
            )
            database.provenanceDao().insertRecord(
                ProvenanceRecordEntity(
                    provenanceRecordId = "test.recovery.provenance",
                    sourceId = "test.recovery.source",
                    resourceReleaseId = "test.release.incomplete",
                    sourceRecordLocator = "test-row",
                    provenanceClass = "test"
                )
            )
            database.resourceGraphDao().insertNodes(
                listOf(
                    ResourceNodeEntity(
                        nodeKey = "test.recovery.node.source",
                        resourceReleaseId = "test.release.incomplete",
                        nodeType = "phrase_anchor",
                        sourceKey = "source",
                        displayLabel = "source"
                    ),
                    ResourceNodeEntity(
                        nodeKey = "test.recovery.node.target",
                        resourceReleaseId = "test.release.incomplete",
                        nodeType = "passage_reference",
                        sourceKey = "target",
                        displayLabel = "target"
                    )
                )
            )
            database.resourceGraphDao().insertEdges(
                listOf(
                    RelationshipEdgeEntity(
                        relationshipId = "test.recovery.edge",
                        sourceNodeKey = "test.recovery.node.source",
                        targetNodeKey = "test.recovery.node.target",
                        relationshipType = "cross_reference",
                        directionality = "directed",
                        provenanceRecordId = "test.recovery.provenance"
                    )
                )
            )

            CrossReferenceLoader.refresh(context, database)
            assertNull(dao.releaseById("test.release.incomplete"))
            assertNotNull(dao.releaseById("test.release.verified"))
            assertEquals(0, database.resourceGraphDao().nodeCountForRelease("test.release.incomplete"))
            assertEquals(0, database.resourceGraphDao().edgeCountForRelease("test.release.incomplete"))
            assertEquals(0, database.provenanceDao().recordCountForRelease("test.release.incomplete"))
        } finally {
            database.close()
        }
    }
}
