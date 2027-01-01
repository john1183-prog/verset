package com.johndev.verset.data

import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.johndev.verset.VersetApp
import com.johndev.verset.repository.BibleRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import java.util.concurrent.atomic.AtomicLong

class CrossReferencePackTest {
    @Test
    fun payloadUrlPolicyRejectsRedirectDestinationsAndNonHttpsOrigins() {
        assertTrue(
            isApprovedCrossReferencePayloadUrl(
                URL("https://raw.githubusercontent.com/CrossReferences-org/bible-cross-references/pinned/data.tsv")
            )
        )
        assertTrue(
            isApprovedCrossReferencePayloadUrl(
                URL("https://raw.githubusercontent.com:443/CrossReferences-org/bible-cross-references/pinned/data.tsv")
            )
        )
        assertFalse(isApprovedCrossReferencePayloadUrl(URL("http://raw.githubusercontent.com/data.tsv")))
        assertFalse(isApprovedCrossReferencePayloadUrl(URL("https://github.com/data.tsv")))
        assertFalse(isApprovedCrossReferencePayloadUrl(URL("https://raw.githubusercontent.com.evil.example/data.tsv")))
        assertFalse(isApprovedCrossReferencePayloadUrl(URL("https://user@raw.githubusercontent.com/data.tsv")))
        assertFalse(isApprovedCrossReferencePayloadUrl(URL("https://raw.githubusercontent.com:8443/data.tsv")))
    }

    @Test
    fun payloadCopyRejectsOversizedAndTruncatedResponses() {
        val oversizedOutput = ByteArrayOutputStream()
        val oversizedFailure = runCatching {
            copyCrossReferencePayloadWithinSize(
                ByteArrayInputStream(byteArrayOf(1, 2, 3)),
                oversizedOutput,
                expectedBytes = 2
            )
        }.exceptionOrNull()
        assertNotNull("An oversized response must be rejected", oversizedFailure)
        assertEquals("Oversized bytes must not be written", 0, oversizedOutput.size())

        val truncatedOutput = ByteArrayOutputStream()
        val truncatedFailure = runCatching {
            copyCrossReferencePayloadWithinSize(
                ByteArrayInputStream(byteArrayOf(1, 2)),
                truncatedOutput,
                expectedBytes = 3
            )
        }.exceptionOrNull()
        assertNotNull("A truncated response must be rejected", truncatedFailure)
        assertEquals("Received bytes may be staged but the file is rejected", 2, truncatedOutput.size())
    }

    @Test
    fun pinnedPackInstallsWithCompleteProvenanceAndResolvableTargets() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val testContext = instrumentation.context
        val app = instrumentation.targetContext.applicationContext as VersetApp
        val context = instrumentation.targetContext.applicationContext

        withTimeout(180_000) {
            BibleLoadState.isLoading.first { isLoading -> !isLoading }
        }
        assertEquals(null, BibleLoadState.errorMessage.value)
        // Let the automatic process-start verification settle before this test
        // installs a fixture. Otherwise the startup job and fixture import can
        // contend for the same install mutex and make the scheduling assertion racy.
        withTimeout(180_000) {
            CrossReferenceLoadState.status.first { status -> status.hasResolved }
        }

        val payloadFile = File(context.cacheDir, "crossreferences-instrumentation-fixture.tsv")
        testContext.assets.open("kjv_crossreferences.tsv").use { input ->
            payloadFile.outputStream().buffered().use { output ->
                input.copyTo(output)
            }
        }

        try {
            // Sample process memory during the import. These are emulator observations,
            // not substitutes for measurements on a physical budget Android device.
            val runtime = Runtime.getRuntime()
            val peakJavaHeapBytes = AtomicLong(runtime.totalMemory() - runtime.freeMemory())
            val peakPssKb = AtomicLong(Debug.getPss().toLong())
            val memorySampler = CoroutineScope(Dispatchers.Default).launch {
                while (isActive) {
                    val javaHeapBytes = runtime.totalMemory() - runtime.freeMemory()
                    peakJavaHeapBytes.updateAndGet { previous -> maxOf(previous, javaHeapBytes) }
                    peakPssKb.updateAndGet { previous -> maxOf(previous, Debug.getPss().toLong()) }
                    delay(50)
                }
            }
            val startedAt = SystemClock.elapsedRealtime()
            try {
                withTimeout(600_000) {
                    CrossReferenceLoader.installFromFile(context, app.db, payloadFile)
                }
            } finally {
                memorySampler.cancelAndJoin()
            }
            val elapsedMs = SystemClock.elapsedRealtime() - startedAt

            val resourceId = "org.verseweb.crossreferences.kjv"
            val releaseId = "$resourceId@1235f5c2"
            val release = app.db.resourceDao().activeRelease(resourceId)
            assertNotNull("The cross-reference release should be active after installation", release)
            assertEquals(releaseId, requireNotNull(release).releaseId)
            assertTrue(requireNotNull(release).isVerified)
            assertTrue(requireNotNull(release).isActive)
            assertEquals(
                "a967a8de779d80ce40dcc78d99119711c0eed994affce27fda58a189b8e28b16",
                requireNotNull(release).payloadSha256
            )

            val graphDao = app.db.resourceGraphDao()
            fun logMemoryCheckpoint(label: String) {
                val memoryInfo = Debug.MemoryInfo()
                Debug.getMemoryInfo(memoryInfo)
                Log.i(
                    "CrossReferencePackTest",
                    "Memory checkpoint=$label, processPss=${memoryInfo.totalPss}KiB, " +
                        "nativePss=${memoryInfo.nativePss}KiB, " +
                        "nativePrivateDirty=${memoryInfo.nativePrivateDirty}KiB, " +
                        "nativeHeapAllocated=${Debug.getNativeHeapAllocatedSize()}B, " +
                        "nativeHeapFree=${Debug.getNativeHeapFreeSize()}B, " +
                        "nativeHeapSize=${Debug.getNativeHeapSize()}B."
                )
            }
            val tempStoreMode = app.db.openHelper.readableDatabase.query("PRAGMA temp_store").use {
                it.moveToFirst()
                it.getInt(0)
            }
            val sqliteCacheSize = app.db.openHelper.readableDatabase.query("PRAGMA cache_size").use {
                it.moveToFirst()
                it.getInt(0)
            }
            Log.i(
                "CrossReferencePackTest",
                "SQLite memory settings: temp_store=$tempStoreMode, cache_size=$sqliteCacheSize."
            )
            logMemoryCheckpoint("after import before Explore query diagnostics")
            assertEquals(139_241, graphDao.nodeCountForRelease(releaseId))
            assertEquals(305_891, graphDao.edgeCountForRelease(releaseId))
            assertEquals(0, graphDao.invalidEdgeCountForRelease(releaseId))
            assertEquals(1, app.db.provenanceDao().recordCountForRelease(releaseId))


            val pageCount = app.db.openHelper.writableDatabase.query("PRAGMA page_count").use {
                it.moveToFirst()
                it.getLong(0)
            }
            val pageSize = app.db.openHelper.writableDatabase.query("PRAGMA page_size").use {
                it.moveToFirst()
                it.getLong(0)
            }
            Log.i(
                "CrossReferencePackTest",
                "Import took ${elapsedMs}ms; peak sampled Java heap=${peakJavaHeapBytes.get()} bytes; " +
                    "peak sampled process PSS=${peakPssKb.get()} KiB; graph nodes=139241; edges=305891; " +
                    "database pages=${pageCount}; pageSize=${pageSize}; " +
                    "databaseBytes=${pageCount * pageSize}. Emulator-only measurement."
            )

            // Capture SQLite's actual plan and per-object storage before considering
            // production schema or pagination changes. dbstat is optional on Android builds.
            val exploreSql = """
                SELECT
                    edge.relationshipId AS relationshipId,
                    sourceAnchor.bookOrder AS sourceBookIndex,
                    CAST(sourceAnchor.chapterLabel AS INTEGER) AS sourceChapter,
                    CAST(sourceAnchor.startVerseLabel AS INTEGER) AS sourceVerse,
                    source.displayLabel AS sourcePhrase,
                    source.sourceKey AS sourceRecordKey,
                    targetAnchor.bookOrder AS targetBookIndex,
                    CAST(targetAnchor.chapterLabel AS INTEGER) AS targetChapter,
                    CAST(targetAnchor.startVerseLabel AS INTEGER) AS targetVerse,
                    target.displayLabel AS targetReference,
                    edge.relationshipType AS relationshipType,
                    provenanceSource.name AS sourceName,
                    provenanceSource.sourceUrl AS sourceUrl,
                    provenanceSource.licenseId AS licenseId,
                    provenanceSource.attribution AS attribution,
                    resourceRelease.sourceRevision AS sourceRevision,
                    provenance.provenanceClass AS provenanceClass,
                    provenance.derivationMethod AS derivationMethod,
                    provenance.limitations AS limitations,
                    provenance.sourceRecordLocator AS sourceRecordLocator
                FROM relationship_edges edge
                INNER JOIN resource_nodes source ON source.nodeKey = edge.sourceNodeKey
                INNER JOIN resource_nodes target ON target.nodeKey = edge.targetNodeKey
                INNER JOIN passage_anchors sourceAnchor ON sourceAnchor.id = source.passageAnchorId
                INNER JOIN passage_anchors targetAnchor ON targetAnchor.id = target.passageAnchorId
                INNER JOIN provenance_records provenance ON provenance.provenanceRecordId = edge.provenanceRecordId
                INNER JOIN provenance_sources provenanceSource ON provenanceSource.sourceId = provenance.sourceId
                INNER JOIN resource_releases resourceRelease ON resourceRelease.releaseId = source.resourceReleaseId
                WHERE source.nodeType = 'phrase_anchor'
                  AND edge.relationshipType = 'cross_reference'
                  AND resourceRelease.isActive = 1
                  AND resourceRelease.isVerified = 1
                ORDER BY sourceAnchor.bookOrder, CAST(sourceAnchor.chapterLabel AS INTEGER),
                         CAST(sourceAnchor.startVerseLabel AS INTEGER), source.sourceKey, target.sourceKey
                LIMIT 51 OFFSET 0
            """.trimIndent()
            app.db.openHelper.readableDatabase.query(
                "EXPLAIN QUERY PLAN $exploreSql",
                emptyArray()
            ).use { cursor ->
                val steps = buildList {
                    while (cursor.moveToNext()) add(cursor.getString(3))
                }
                Log.i("CrossReferencePackTest", "Explore query plan: ${steps.joinToString(" | ")}")
            }
            try {
                app.db.openHelper.readableDatabase.query(
                    "SELECT name, SUM(pgsize) AS bytes FROM dbstat GROUP BY name ORDER BY bytes DESC LIMIT 20",
                    emptyArray()
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        Log.i(
                            "CrossReferencePackTest",
                            "Database storage object=${cursor.getString(0)}, bytes=${cursor.getLong(1)}."
                        )
                    }
                }
            } catch (unsupported: Exception) {
                Log.i("CrossReferencePackTest", "SQLite dbstat unavailable: ${unsupported.message}")
            }

            // Simulate removal of single-column indexes whose leftmost key is
            // already covered by a surviving composite index. Restore them even
            // if a planner assertion fails; this is diagnostic, not a migration.
            val diagnosticDatabase = app.db.openHelper.writableDatabase
            val redundantIndexCandidates = listOf(
                "index_resource_releases_resourceId" to
                    "CREATE INDEX index_resource_releases_resourceId ON resource_releases(resourceId)",
                "index_text_units_resourceReleaseId" to
                    "CREATE INDEX index_text_units_resourceReleaseId ON text_units(resourceReleaseId)",
                "index_surface_terms_resourceReleaseId" to
                    "CREATE INDEX index_surface_terms_resourceReleaseId ON surface_terms(resourceReleaseId)",
                "index_resource_nodes_resourceReleaseId" to
                    "CREATE INDEX index_resource_nodes_resourceReleaseId ON resource_nodes(resourceReleaseId)"
            )
            val candidateStorage = mutableMapOf<String, Long>()
            try {
                diagnosticDatabase.query(
                    "SELECT name, SUM(pgsize) AS bytes FROM dbstat WHERE name IN (" +
                        redundantIndexCandidates.joinToString(",") { "?" } + ") GROUP BY name",
                    redundantIndexCandidates.map { it.first }.toTypedArray()
                ).use { cursor ->
                    while (cursor.moveToNext()) candidateStorage[cursor.getString(0)] = cursor.getLong(1)
                }
            } catch (unsupported: Exception) {
                Log.i("CrossReferencePackTest", "Candidate index dbstat unavailable: ${unsupported.message}")
            }
            val existingCandidateNames = diagnosticDatabase.query(
                "SELECT name FROM sqlite_master WHERE type = ? AND name IN (" +
                    redundantIndexCandidates.joinToString(",") { "?" } + ")",
                arrayOf("index", *redundantIndexCandidates.map { it.first }.toTypedArray())
            ).use { cursor ->
                buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
            val droppedCandidates = mutableListOf<Pair<String, String>>()
            try {
                redundantIndexCandidates.filter { it.first in existingCandidateNames }.forEach { candidate ->
                    diagnosticDatabase.execSQL("DROP INDEX ${candidate.first}")
                    droppedCandidates += candidate
                }
                val candidatePlans = listOf(
                    "resource_releases" to
                        "EXPLAIN QUERY PLAN SELECT releaseId FROM resource_releases WHERE resourceId = ?",
                    "text_units" to
                        "EXPLAIN QUERY PLAN SELECT COUNT(*) FROM text_units WHERE resourceReleaseId = ?",
                    "surface_terms" to
                        "EXPLAIN QUERY PLAN SELECT token FROM surface_terms WHERE resourceReleaseId = ? LIMIT 1",
                    "resource_nodes" to
                        "EXPLAIN QUERY PLAN SELECT COUNT(*) FROM resource_nodes WHERE resourceReleaseId = ?"
                )
                candidatePlans.forEach { (table, sql) ->
                    val plan = diagnosticDatabase.query(sql, arrayOf(releaseId)).use { cursor ->
                        buildList { while (cursor.moveToNext()) add(cursor.getString(3)) }
                    }
                    assertTrue(
                        "Removing the candidate must not force a full scan of $table: ${plan.joinToString()}",
                        plan.none { it.contains("SCAN $table", ignoreCase = true) }
                    )
                    assertTrue(
                        "A surviving index must serve the $table lookup: ${plan.joinToString()}",
                        plan.any { it.contains("USING", ignoreCase = true) }
                    )
                    Log.i("CrossReferencePackTest", "Without candidate, $table plan: ${plan.joinToString(" | ")}")
                }
                assertEquals(139_241, graphDao.nodeCountForRelease(releaseId))
                assertEquals(305_891, graphDao.edgeCountForRelease(releaseId))
                assertEquals(0, graphDao.invalidEdgeCountForRelease(releaseId))
                Log.i(
                    "CrossReferencePackTest",
                    "Candidate single-column index storage bytes: ${candidateStorage.entries.joinToString { it.key + "=" + it.value }}"
                )
            } finally {
                droppedCandidates.forEach { (_, createSql) -> diagnosticDatabase.execSQL(createSql) }
            }


            logMemoryCheckpoint("before first OFFSET pages")
            val firstExplorePage = graphDao.exploreCrossReferencePage(limit = 51, offset = 0)
            logMemoryCheckpoint("after first OFFSET page")
            val secondExplorePage = graphDao.exploreCrossReferencePage(limit = 51, offset = 50)
            logMemoryCheckpoint("after second OFFSET page")
            assertEquals("The Explore query should return one look-ahead row", 51, firstExplorePage.size)
            assertEquals("The next page should begin after the first 50 rows", 51, secondExplorePage.size)
            assertTrue(
                "Adjacent Explore pages must not repeat relationship identities",
                (firstExplorePage.take(50).map { it.relationshipId }.toSet()
                    intersect secondExplorePage.take(50).map { it.relationshipId }.toSet()).isEmpty()
            )

            // Production keyset pagination must preserve exact ordered identities
            // and page boundaries relative to the OFFSET baseline.
            val keysetFirstPage = BibleRepository(app.db).exploreCrossReferencePage(limit = 51)
            assertEquals(
                "First keyset page must match the OFFSET baseline",
                firstExplorePage.map { it.relationshipId },
                keysetFirstPage.map { it.relationshipId }
            )
            val firstPageCursor = firstExplorePage[49]
            val keysetSecondPage = graphDao.exploreCrossReferencePageAfter(
                limit = 51,
                afterBookOrder = firstPageCursor.sourceBookIndex,
                afterChapter = firstPageCursor.sourceChapter,
                afterVerse = firstPageCursor.sourceVerse,
                afterSourceKey = firstPageCursor.sourceRecordKey,
                afterTargetKey = firstPageCursor.targetSortKey,
                afterRelationshipId = firstPageCursor.relationshipId
            )
            assertEquals(
                "Second keyset page must match the OFFSET baseline",
                secondExplorePage.map { it.relationshipId },
                keysetSecondPage.map { it.relationshipId }
            )

            // Keep routine instrumentation memory-bounded. Deep OFFSET pagination
            // was measured separately and caused SQLite's in-memory temporary sorter
            // to grow the emulator process above 1 GiB. The app uses keyset pagination;
            // this test verifies deterministic page boundaries without reproducing that
            // deliberately pathological OFFSET workload in the same process.
            val fromAndWhere = exploreSql.substringAfter("FROM ").substringBefore("ORDER BY")
            val stableOrder = """
                ORDER BY sourceAnchor.bookOrder,
                         CAST(sourceAnchor.chapterLabel AS INTEGER),
                         CAST(sourceAnchor.startVerseLabel AS INTEGER),
                         source.sourceKey,
                         target.sourceKey,
                         edge.relationshipId
            """.trimIndent()
            val stableOffsetPrefix = exploreSql.substringBefore("ORDER BY")
            val database = app.db.openHelper.readableDatabase
            val keysetSql = stableOffsetPrefix + """
                AND (
                    sourceAnchor.bookOrder,
                    CAST(sourceAnchor.chapterLabel AS INTEGER),
                    CAST(sourceAnchor.startVerseLabel AS INTEGER),
                    source.sourceKey,
                    target.sourceKey,
                    edge.relationshipId
                ) > (?, ?, ?, ?, ?, ?)
            """ + stableOrder + " LIMIT 51"
            fun keysetQuery(tuple: List<Any>): List<String> =
                database.query(keysetSql, tuple.toTypedArray()).use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add(cursor.getString(0))
                    }
                }
            fun cursorAt(offset: Int): List<Any> =
                database.query(
                    """
                    SELECT sourceAnchor.bookOrder,
                           CAST(sourceAnchor.chapterLabel AS INTEGER),
                           CAST(sourceAnchor.startVerseLabel AS INTEGER),
                           source.sourceKey,
                           target.sourceKey,
                           edge.relationshipId
                    FROM $fromAndWhere
                    $stableOrder
                    LIMIT 1 OFFSET $offset
                    """.trimIndent(),
                    emptyArray()
                ).use { cursor ->
                    assertTrue("Cursor row at offset $offset must exist", cursor.moveToFirst())
                    listOf(
                        cursor.getInt(0),
                        cursor.getInt(1),
                        cursor.getInt(2),
                        cursor.getString(3),
                        cursor.getString(4),
                        cursor.getString(5)
                    )
                }
            fun explain(sql: String, args: Array<Any?>): List<String> =
                database.query("EXPLAIN QUERY PLAN $sql", args).use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add(cursor.getString(3))
                    }
                }
            Log.i(
                "CrossReferencePackTest",
                "Production keyset query plan: " +
                    explain(keysetSql, cursorAt(49).toTypedArray()).joinToString(" | ")
            )

            // Compare consecutive production DAO pages with the bounded OFFSET
            // baseline. The final relationship ID is the unique tie-breaker.
            val thirdOffsetPage = graphDao.exploreCrossReferencePage(limit = 51, offset = 100)
            val secondPageCursor = secondExplorePage[49]
            val thirdKeysetPage = graphDao.exploreCrossReferencePageAfter(
                limit = 51,
                afterBookOrder = secondPageCursor.sourceBookIndex,
                afterChapter = secondPageCursor.sourceChapter,
                afterVerse = secondPageCursor.sourceVerse,
                afterSourceKey = secondPageCursor.sourceRecordKey,
                afterTargetKey = secondPageCursor.targetSortKey,
                afterRelationshipId = secondPageCursor.relationshipId
            )
            assertEquals(
                "Third keyset page must match the bounded OFFSET baseline",
                thirdOffsetPage.map { it.relationshipId },
                thirdKeysetPage.map { it.relationshipId }
            )
            assertEquals(51, thirdKeysetPage.size)
            logMemoryCheckpoint("after three bounded production Explore pages")

            // Independently exercise the tuple predicate at both page boundaries.
            val totalExploreRows = database.query(
                "SELECT COUNT(*) FROM $fromAndWhere",
                emptyArray()
            ).use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0)
            }
            for (boundaryOffset in listOf(0, 49).filter { it < totalExploreRows }) {
                val expected = database.query(
                    stableOffsetPrefix + stableOrder + " LIMIT 51 OFFSET ${boundaryOffset + 1}",
                    emptyArray()
                ).use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add(cursor.getString(0))
                    }
                }
                assertEquals(
                    "Keyset must match OFFSET after cursor boundary $boundaryOffset",
                    expected,
                    keysetQuery(cursorAt(boundaryOffset))
                )
            }

            val exploreSample = firstExplorePage.first()
            assertTrue(exploreSample.sourceBookIndex in 0..65)
            assertTrue(exploreSample.targetBookIndex in 0..65)
            assertTrue(exploreSample.sourceChapter > 0 && exploreSample.sourceVerse > 0)
            assertTrue(exploreSample.targetChapter > 0 && exploreSample.targetVerse > 0)
            assertEquals("CrossReferences.org Bible Cross-References", exploreSample.sourceName)
            assertEquals("CC-BY-4.0", exploreSample.licenseId)
            assertEquals("source_authored_cross_reference", exploreSample.provenanceClass)
            assertTrue(exploreSample.sourceRevision?.matches(Regex("^[0-9a-f]{40}$")) == true)
            assertTrue(exploreSample.sourceRecordKey.startsWith("tsv-line:"))
            assertTrue(exploreSample.sourceRecordLocator.contains(exploreSample.sourceRevision!!))

            val genesis11 = app.db.verseDao().byReference(
                bookIndex = 0,
                chapter = 1,
                verse = 1
            )
            assertNotNull("Genesis 1:1 should exist before importing its references", genesis11)
            val genesisPassageKey = requireNotNull(genesis11).passageKey
            val references = graphDao.crossReferencesForPassage(genesisPassageKey).first()

            val beginningReference = references.firstOrNull {
                it.anchorPhrase == "beginning" &&
                    it.targetReference == "Prov 8:22-24"
            }
            assertNotNull("Genesis 1:1 should expose its TSK-derived beginning reference", beginningReference)
            val target = requireNotNull(beginningReference)
            assertEquals(19, target.targetBookIndex)
            assertEquals(8, target.targetChapter)
            assertEquals(22, target.targetVerse)
            assertEquals("CrossReferences.org Bible Cross-References", target.sourceName)
            assertEquals("CC-BY-4.0", target.licenseId)
            assertEquals("https://creativecommons.org/licenses/by/4.0/", target.licenseUrl)
            assertTrue(target.attribution?.contains("CrossReferences.org") == true)
            assertEquals("source_authored_cross_reference", target.provenanceClass)
            assertTrue(target.derivationMethod?.contains("phrase") == true)
            assertTrue(target.limitations?.contains("phrase") == true)
            assertEquals("1235f5c20924b122b67569a0bc767dba301d4e8c", target.sourceRevision)
            assertEquals("tsv-line:2", target.sourceKey)
            assertTrue(target.sourceRecordLocator.contains("/blob/1235f5c20924b122b67569a0bc767dba301d4e8c/"))

            app.db.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
                assertTrue("The installed graph must have no foreign-key violations", !cursor.moveToFirst())
            }

            assertEquals(CrossReferencePackPhase.INSTALLED, CrossReferenceLoadState.status.value.phase)
            assertTrue(
                "The persisted graph should have its own content fingerprint",
                requireNotNull(release).contentSha256?.matches(Regex("^[0-9a-f]{64}$")) == true
            )

            // A persisted verified flag is not sufficient for current-process
            // access. Reader-facing repository flows stay empty until refresh
            // validates the complete stored graph and its provenance.
            CrossReferenceLoadState.available(
                "Test current-session verification gate.",
                hasResolved = false
            )
            val gatedRepository = BibleRepository(app.db)
            assertTrue(
                "Reader must not expose persisted graph rows before current-session verification",
                gatedRepository.crossReferencesForPassage(genesisPassageKey).first().isEmpty()
            )

            logMemoryCheckpoint("before background persisted-graph verification")
            val refreshStartedAt = SystemClock.elapsedRealtime()
            CrossReferenceLoader.refreshInBackground(
                context,
                app.db,
                delayMillis = 500L
            )
            assertEquals(
                "A queued verification must publish its busy state immediately",
                CrossReferencePackPhase.VERIFYING,
                CrossReferenceLoadState.status.value.phase
            )
            assertTrue(
                "Reader relationships must remain gated during the verification delay",
                gatedRepository.crossReferencesForPassage(genesisPassageKey).first().isEmpty()
            )
            delay(100L)
            assertEquals(
                "Verification must remain visibly busy until its background scan starts",
                CrossReferencePackPhase.VERIFYING,
                CrossReferenceLoadState.status.value.phase
            )
            val refreshStatus = withTimeout(120_000) {
                CrossReferenceLoadState.status.first { status ->
                    status.phase == CrossReferencePackPhase.INSTALLED ||
                        status.phase == CrossReferencePackPhase.FAILED
                }
            }
            val refreshElapsedMs = SystemClock.elapsedRealtime() - refreshStartedAt
            assertEquals(
                "The process-scoped background verifier should validate an untouched installed graph",
                CrossReferencePackPhase.INSTALLED,
                refreshStatus.phase
            )
            assertTrue(
                "Reader relationships become visible after successful current-session verification",
                gatedRepository.crossReferencesForPassage(genesisPassageKey).first().isNotEmpty()
            )
            Log.i(
                "CrossReferencePackTest",
                "Persisted graph + provenance startup verification took " +
                    refreshElapsedMs + "ms on this emulator."
            )

            // Exercise real coroutine cancellation during the persisted graph scan.
            // The interrupted state must remain unresolved so the next refresh can
            // retry instead of trusting a partially completed verification.
            CrossReferenceLoadState.available(
                "Test interrupted verification recovery.",
                hasResolved = false
            )
            val interruptedRefresh = CoroutineScope(Dispatchers.IO).launch {
                CrossReferenceLoader.refresh(context, app.db)
            }
            withTimeout(5_000) {
                CrossReferenceLoadState.status.first { status ->
                    status.phase == CrossReferencePackPhase.VERIFYING
                }
            }
            delay(1_500L)
            interruptedRefresh.cancelAndJoin()
            val interruptedStatus = CrossReferenceLoadState.status.value
            assertEquals(
                "Cancelling graph verification must return to an unresolved available state",
                CrossReferencePackPhase.AVAILABLE,
                interruptedStatus.phase
            )
            assertFalse(
                "An interrupted integrity scan must never be marked resolved",
                interruptedStatus.hasResolved
            )

            val retryStartedAt = SystemClock.elapsedRealtime()
            CrossReferenceLoader.refresh(context, app.db)
            assertEquals(
                "A fresh verification must recover from the interrupted scan",
                CrossReferencePackPhase.INSTALLED,
                CrossReferenceLoadState.status.value.phase
            )
            Log.i(
                "CrossReferencePackTest",
                "Cancelled persisted verification recovered on retry in " +
                    "${SystemClock.elapsedRealtime() - retryStartedAt}ms."
            )

            // Same row counts and valid foreign keys must not conceal edited graph content.
            val firstNode = app.db.openHelper.readableDatabase.query(
                "SELECT nodeKey, displayLabel FROM resource_nodes " +
                    "WHERE resourceReleaseId = ? ORDER BY nodeKey LIMIT 1",
                arrayOf(releaseId)
            ).use { cursor ->
                assertTrue("Expected at least one graph node", cursor.moveToFirst())
                cursor.getString(0) to cursor.getString(1)
            }
            try {
                app.db.openHelper.writableDatabase.execSQL(
                    "UPDATE resource_nodes SET displayLabel = ? WHERE nodeKey = ?",
                    arrayOf("tampered-label", firstNode.first)
                )
                CrossReferenceLoader.refresh(context, app.db)
                assertEquals(
                    "A modified graph must fail persisted-content verification",
                    CrossReferencePackPhase.FAILED,
                    CrossReferenceLoadState.status.value.phase
                )
            } finally {
                app.db.openHelper.writableDatabase.execSQL(
                    "UPDATE resource_nodes SET displayLabel = ? WHERE nodeKey = ?",
                    arrayOf(firstNode.second, firstNode.first)
                )
            }
            CrossReferenceLoader.refresh(context, app.db)
            assertEquals(
                "Restoring the original graph should restore the verified state",
                CrossReferencePackPhase.INSTALLED,
                CrossReferenceLoadState.status.value.phase
            )

            // Provenance is user-visible evidence, not decorative metadata. Changes
            // to the source's derivation limitations must invalidate the pack too.
            val provenanceRecord = app.db.openHelper.readableDatabase.query(
                "SELECT provenanceRecordId, limitations FROM provenance_records " +
                    "WHERE resourceReleaseId = ?",
                arrayOf(releaseId)
            ).use { cursor ->
                assertTrue("Expected a pack-level provenance record", cursor.moveToFirst())
                cursor.getString(0) to cursor.getString(1)
            }
            try {
                app.db.openHelper.writableDatabase.execSQL(
                    "UPDATE provenance_records SET limitations = ? WHERE provenanceRecordId = ?",
                    arrayOf("tampered provenance", provenanceRecord.first)
                )
                CrossReferenceLoader.refresh(context, app.db)
                assertEquals(
                    "Modified provenance limitations must fail integrity verification",
                    CrossReferencePackPhase.FAILED,
                    CrossReferenceLoadState.status.value.phase
                )
            } finally {
                app.db.openHelper.writableDatabase.execSQL(
                    "UPDATE provenance_records SET limitations = ? WHERE provenanceRecordId = ?",
                    arrayOf(provenanceRecord.second, provenanceRecord.first)
                )
            }
            CrossReferenceLoader.refresh(context, app.db)
            assertEquals(
                "Restoring provenance must restore the verified state",
                CrossReferencePackPhase.INSTALLED,
                CrossReferenceLoadState.status.value.phase
            )

            CrossReferenceLoader.remove(context, app.db)
            assertEquals(
                "A removed pack must return to the available state",
                CrossReferencePackPhase.AVAILABLE,
                CrossReferenceLoadState.status.value.phase
            )
            assertEquals(0, graphDao.nodeCountForRelease(releaseId))
            assertEquals(0, graphDao.edgeCountForRelease(releaseId))
            assertEquals(0, app.db.provenanceDao().recordCountForRelease(releaseId))
            assertEquals(null, app.db.resourceDao().activeRelease(resourceId))
            app.db.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
                assertTrue("Removing the pack must preserve database integrity", !cursor.moveToFirst())
            }
        } finally {
            payloadFile.delete()
        }
    }
}
