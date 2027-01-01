package com.johndev.verset.data

import com.johndev.verset.BuildConfig

import android.content.Context
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean


/**
 * Copies a payload without ever writing more than its manifest-declared size.
 * The exact-size check also rejects truncated responses before a staged file is accepted.
 */
internal fun copyCrossReferencePayloadWithinSize(
    input: InputStream,
    output: OutputStream,
    expectedBytes: Long
): Long {
    require(expectedBytes >= 0) { "The expected payload size cannot be negative." }
    var copiedBytes = 0L
    val buffer = ByteArray(32 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (count == 0) continue
        require(copiedBytes <= expectedBytes - count.toLong()) {
            "The cross-reference download exceeded its expected size."
        }
        output.write(buffer, 0, count)
        copiedBytes += count
    }
    require(copiedBytes == expectedBytes) {
        "The cross-reference download was incomplete."
    }
    return copiedBytes
}

/** Restricts resource downloads to the pinned GitHub raw-content origin. */
internal fun isApprovedCrossReferencePayloadUrl(url: URL): Boolean =
    url.protocol.equals("https", ignoreCase = true) &&
        url.host.equals("raw.githubusercontent.com", ignoreCase = true) &&
        (url.port == -1 || url.port == 443) &&
        url.userInfo == null

enum class CrossReferencePackPhase {
    AVAILABLE,
    DOWNLOADING,
    VERIFYING,
    INSTALLING,
    REMOVING,
    INSTALLED,
    FAILED
}

data class CrossReferencePackStatus(
    val phase: CrossReferencePackPhase = CrossReferencePackPhase.AVAILABLE,
    val processedRows: Int = 0,
    val totalRows: Int = 63_677,
    val message: String? = null,
    val hasResolved: Boolean = false
) {
    val isBusy: Boolean
        get() = phase == CrossReferencePackPhase.DOWNLOADING ||
            phase == CrossReferencePackPhase.VERIFYING ||
            phase == CrossReferencePackPhase.INSTALLING ||
            phase == CrossReferencePackPhase.REMOVING
}

object CrossReferenceLoadState {
    private val _status = MutableStateFlow(CrossReferencePackStatus())
    val status: StateFlow<CrossReferencePackStatus> = _status.asStateFlow()

    internal fun available(message: String? = null, hasResolved: Boolean = true) {
        _status.value = CrossReferencePackStatus(
            message = message,
            hasResolved = hasResolved
        )
    }

    internal fun downloading() {
        _status.value = CrossReferencePackStatus(
            phase = CrossReferencePackPhase.DOWNLOADING,
            message = "Downloading the pinned cross-reference dataset."
        )
    }

    internal fun verifying(message: String = "Checking the resource checksums and stored content.") {
        _status.value = CrossReferencePackStatus(
            phase = CrossReferencePackPhase.VERIFYING,
            message = message
        )
    }

    internal fun installing(processedRows: Int, totalRows: Int) {
        _status.value = CrossReferencePackStatus(
            phase = CrossReferencePackPhase.INSTALLING,
            processedRows = processedRows,
            totalRows = totalRows,
            message = "Installing source records and passage relationships."
        )
    }

    internal fun removing() {
        _status.value = CrossReferencePackStatus(
            phase = CrossReferencePackPhase.REMOVING,
            message = "Removing the installed cross-reference pack."
        )
    }

    internal fun installed(totalRows: Int) {
        _status.value = CrossReferencePackStatus(
            phase = CrossReferencePackPhase.INSTALLED,
            processedRows = totalRows,
            totalRows = totalRows,
            message = "Installed and integrity-checked.",
            hasResolved = true
        )
    }

    internal fun failed(message: String) {
        _status.value = CrossReferencePackStatus(
            phase = CrossReferencePackPhase.FAILED,
            message = message.take(240),
            hasResolved = true
        )
    }
}

/**
 * Installs a pinned, source-authored KJV cross-reference resource.
 *
 * The payload is downloaded only after an explicit user action. It is checked
 * against both SHA-256 and its upstream Git blob SHA before database writes.
 * Rows are committed in bounded batches into an inactive release. The release
 * becomes visible only after all references, counts and foreign keys pass.
 */
object CrossReferenceLoader {
    private const val TAG = "VerseWebCrossReferences"
    private const val MANIFEST_ASSET =
        "resource_packs/kjv_crossreferences_manifest.json"
    private const val KJV_EDITION = BibleResourceIds.KJV_EDITION
    private const val BATCH_SIZE = 1_000
    private const val SOURCE_ID = "org.crossreferences.bible-cross-references"
    private const val PROVENANCE_SUFFIX = ":provenance"

    private val installMutex = Mutex()
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshScheduled = AtomicBoolean(false)
    private val targetReferencePattern = Regex("""^(.+?)\s+(\d+):(.+)$""")
    private val verseRangePattern = Regex("""^(\d+)(?:-(\d+))?$""")

    private data class VerifiedPayload(
        val sha256: String,
        val byteCount: Long
    )

    private data class ParsedTargetReference(
        val bookOrder: Int,
        val chapter: Int,
        val firstVerse: Int,
        val normalizedVerseSpec: String,
        val expandedVerseCount: Int
    )

    suspend fun refresh(context: Context, db: AppDatabase) = withContext(Dispatchers.IO) {
        installMutex.withLock {
            CrossReferenceLoadState.verifying("Verifying the installed offline resource.")
            try {
                val manifest = readManifest(context)
                val resourceId = manifest.getString("resourceId")
                val releaseId = manifest.getString("releaseId")
                val source = manifest.getJSONObject("source")
                val expectedSha256 = source.getString("dataFileSha256")
                val coverage = manifest.getJSONObject("coverage")
                val expectedNodes = manifest.getJSONObject("transformation").getInt("totalNodes")
                val expectedEdges = manifest.getJSONObject("transformation").getInt("totalEdges")

                // A process may die after staging a release and committing some batches.
                // Serialize recovery with install/remove, then discard only unverified
                // releases. Previously verified releases remain available for rollback.
                db.withTransaction {
                    db.resourceDao().deleteUnverifiedReleases(resourceId)
                }
                val active = db.resourceDao().activeRelease(resourceId)

                if (
                    active != null && active.releaseId == releaseId &&
                    active.isVerified &&
                    active.payloadSha256 == expectedSha256
                ) {
                    val graph = db.resourceGraphDao()
                    val storedGraphDigest = active.contentSha256
                    val actualGraphDigest = graphContentSha256ForRelease(db, releaseId)
                    val valid = storedGraphDigest != null &&
                        storedGraphDigest.matches(Regex("^[0-9a-f]{64}$")) &&
                        storedGraphDigest == actualGraphDigest &&
                        graph.nodeCountForRelease(releaseId) == expectedNodes &&
                        graph.edgeCountForRelease(releaseId) == expectedEdges &&
                        graph.invalidEdgeCountForRelease(releaseId) == 0 &&
                        db.provenanceDao().recordCountForRelease(releaseId) == 1
                    if (valid) {
                        CrossReferenceLoadState.installed(coverage.getInt("rawSourceRecords"))
                    } else {
                        CrossReferenceLoadState.failed(
                            "The installed cross-reference data failed its integrity checks. Reinstall it."
                        )
                    }
                } else {
                    val message = if (active != null) {
                        "An earlier release remains installed. The current release is available as an update."
                    } else {
                        null
                    }
                    CrossReferenceLoadState.available(message)
                }
            } catch (cancelled: CancellationException) {
                CrossReferenceLoadState.available(
                    "Verification was interrupted. It will be retried on the next app start.",
                    hasResolved = false
                )
                throw cancelled
            } catch (failure: Exception) {
                CrossReferenceLoadState.failed(
                    failure.message ?: "The installed cross-reference resource could not be verified."
                )
                throw failure
            }
        }
    }

    /**
     * Runs optional-pack verification independently of a screen's lifecycle.
     * Dismissing Reader or navigating away from Explore must not cancel a
     * multi-minute integrity scan and force the next screen to start over.
     * Concurrent screen requests are coalesced into one process-scoped job.
     */
    fun refreshInBackground(
        context: Context,
        db: AppDatabase,
        delayMillis: Long = 0L
    ) {
        require(delayMillis >= 0L) { "The verification delay cannot be negative." }
        val status = CrossReferenceLoadState.status.value
        if (status.phase != CrossReferencePackPhase.AVAILABLE || status.hasResolved) return
        if (!refreshScheduled.compareAndSet(false, true)) return

        // Publish the busy state before queueing or delaying the job. Otherwise
        // Explore can briefly offer installation while verification already owns
        // the process-wide refresh slot.
        CrossReferenceLoadState.verifying(
            if (delayMillis > 0L) {
                "Integrity verification is scheduled in the background."
            } else {
                "Verifying the installed offline resource."
            }
        )

        val appContext = context.applicationContext
        applicationScope.launch {
            try {
                if (delayMillis > 0L) delay(delayMillis)
                refresh(appContext, db)
            } catch (cancelled: CancellationException) {
                CrossReferenceLoadState.available(
                    "Verification was interrupted. It will be retried on the next app start.",
                    hasResolved = false
                )
                throw cancelled
            } catch (error: Exception) {
                Log.e(TAG, "Background cross-reference verification failed", error)
            } finally {
                refreshScheduled.set(false)
            }
        }
    }

    suspend fun install(context: Context, db: AppDatabase) = withContext(Dispatchers.IO) {
        installMutex.withLock {
            val manifest = readManifest(context)
            val resourceId = manifest.getString("resourceId")
            val releaseId = manifest.getString("releaseId")
            val source = manifest.getJSONObject("source")
            val coverage = manifest.getJSONObject("coverage")
            val expectedSha256 = source.getString("dataFileSha256")
            val expectedNodes = manifest.getJSONObject("transformation").getInt("totalNodes")
            val expectedEdges = manifest.getJSONObject("transformation").getInt("totalEdges")
            val active = db.resourceDao().activeRelease(resourceId)

            if (
                active != null && active.releaseId == releaseId &&
                active.isVerified &&
                active.payloadSha256 == expectedSha256 &&
                active.contentSha256 != null &&
                active.contentSha256 == graphContentSha256ForRelease(db, releaseId) &&
                db.resourceGraphDao().nodeCountForRelease(releaseId) == expectedNodes &&
                db.resourceGraphDao().edgeCountForRelease(releaseId) == expectedEdges &&
                db.resourceGraphDao().invalidEdgeCountForRelease(releaseId) == 0 &&
                db.provenanceDao().recordCountForRelease(releaseId) == 1
            ) {
                CrossReferenceLoadState.installed(coverage.getInt("rawSourceRecords"))
                return@withLock
            }

            val stagedFile = try {
                downloadPayload(context, source)
            } catch (cancelled: CancellationException) {
                CrossReferenceLoadState.available(
                    "Download was cancelled. Scripture reading is unaffected."
                )
                throw cancelled
            } catch (error: Exception) {
                CrossReferenceLoadState.failed(
                    error.message ?: "Could not download the cross-reference resource."
                )
                throw error
            }
            try {
                installVerifiedFile(db, stagedFile, manifest)
            } finally {
                stagedFile.delete()
            }
        }
    }

    /**
     * Starts installation in a process-scoped coroutine so navigating away from
     * Explore does not cancel a user-requested resource installation.
     */
    fun installInBackground(context: Context, db: AppDatabase) {
        val appContext = context.applicationContext
        applicationScope.launch {
            try {
                install(appContext, db)
            } catch (_: CancellationException) {
                // Process shutdown or explicit cancellation leaves the staged release inactive.
            } catch (error: Exception) {
                Log.e(TAG, "Background cross-reference installation failed", error)
            }
        }
    }

    suspend fun remove(context: Context, db: AppDatabase) = withContext(Dispatchers.IO) {
        installMutex.withLock {
            CrossReferenceLoadState.removing()
            try {
                val manifest = readManifest(context)
                val resourceId = manifest.getString("resourceId")
                db.withTransaction {                    db.resourceDao().deactivateReleases(resourceId)
                    val releases = db.resourceDao().releasesByResource(resourceId)
                    for (release in releases) {
                        db.resourceDao().deleteRelease(release.releaseId)
                        check(db.resourceGraphDao().nodeCountForRelease(release.releaseId) == 0) {
                            "Graph nodes remain after pack removal."
                        }
                        check(db.resourceGraphDao().edgeCountForRelease(release.releaseId) == 0) {
                            "Graph edges remain after pack removal."
                        }
                        check(db.provenanceDao().recordCountForRelease(release.releaseId) == 0) {
                            "Provenance records remain after pack removal."
                        }
                    }
                    db.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
                        check(!cursor.moveToFirst()) {
                            "Pack removal left a database foreign-key violation."
                        }
                    }
                }
                CrossReferenceLoadState.available("The offline cross-reference pack was removed. Scripture and personal study are unchanged.")
            } catch (cancelled: CancellationException) {
                CrossReferenceLoadState.available("Pack removal was cancelled.")
                throw cancelled
            } catch (failure: Exception) {
                CrossReferenceLoadState.failed(
                    failure.message ?: "The cross-reference pack could not be removed."
                )
                throw failure
            }
        }
    }

    fun removeInBackground(context: Context, db: AppDatabase) {
        val appContext = context.applicationContext
        applicationScope.launch {
            try {
                remove(appContext, db)
            } catch (_: CancellationException) {
                // Process shutdown leaves the database transaction rolled back.
            } catch (error: Exception) {
                Log.e(TAG, "Background cross-reference removal failed", error)
            }
        }
    }

    /** Test seam: exercises the same hash checks and importer without emulator network access. */
    internal suspend fun installFromFile(context: Context, db: AppDatabase, sourceFile: File) =
        withContext(Dispatchers.IO) {
            installMutex.withLock {
                val manifest = readManifest(context)
                installVerifiedFile(db, sourceFile, manifest)
            }
        }

    private suspend fun installVerifiedFile(
        db: AppDatabase,
        sourceFile: File,
        manifest: JSONObject
    ) {
        try {
            CrossReferenceLoadState.verifying()
            val source = manifest.getJSONObject("source")
            val verifiedPayload = verifyPayload(sourceFile, source)
            val resourceId = manifest.getString("resourceId")
            val releaseId = manifest.getString("releaseId")
            val version = source.getString("commit").take(8)
            val coverage = manifest.getJSONObject("coverage")
            val transformation = manifest.getJSONObject("transformation")
            val expectedRows = coverage.getInt("rawSourceRecords")
            val expectedUniqueRows = coverage.getInt("uniqueSourceRecords")
            val expectedSourceVerses = coverage.getInt("uniqueSourceVerses")
            val expectedTargetGroups = coverage.getInt("uniqueTargetReferenceGroups")
            val expectedEdges = coverage.getInt("directedEdgesAfterDeduplication")
            val expectedExpandedVerses =
                coverage.getInt("expandedTargetVerseReferencesAfterDeduplication")
            val expectedDuplicateRows =
                transformation.getInt("exactDuplicateSourceRowsRemoved")
            val expectedDuplicateTargets =
                transformation.getInt("duplicateTargetGroupsWithinSourceRowRemoved")
            val expectedNodes = transformation.getInt("totalNodes")

            val books = db.bookDao().booksForCanonOnce()
            val bookIndexByName = books.associate { it.name to it.bookIndex }
            require(books.size == 66) { "The bundled KJV canon is not ready." }

            val bookIndexByAbbreviation = HashMap<String, Int>(66)
            val bookMap = manifest.getJSONArray("bookMap")
            for (index in 0 until bookMap.length()) {
                val item = bookMap.getJSONObject(index)
                val abbreviation = item.getString("abbreviation")
                val bookName = item.getString("name")
                val bookIndex = bookIndexByName[bookName]
                    ?: error("The cross-reference source contains an unknown KJV book: $bookName")
                require(bookIndexByAbbreviation.put(abbreviation, bookIndex) == null) {
                    "Duplicate source book abbreviation: $abbreviation"
                }
            }
            require(bookIndexByAbbreviation.size == 66) {
                "The cross-reference book map must contain all 66 KJV books."
            }

            // Stream anchors straight into the packed lookup map. Room's List-returning
            // projection created 31k temporary DTOs that lived alongside this map.
            // Size for the final 31,102 entries at a 0.75 load factor. This avoids
            // allocating a second bucket table and rehashing halfway through import.
            val anchorIds = HashMap<Long, Long>(41_500)
            db.openHelper.readableDatabase.query(
                """
                SELECT id, bookOrder, chapterLabel, startVerseLabel
                FROM passage_anchors
                WHERE editionId = ?
                """.trimIndent(),
                arrayOf(KJV_EDITION)
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val bookOrder = cursor.getInt(1)
                    val chapter = cursor.getString(2).toIntOrNull()
                        ?: error("Invalid chapter label in a KJV passage anchor.")
                    val verse = cursor.getString(3).toIntOrNull()
                        ?: error("Invalid verse label in a KJV passage anchor.")
                    val key = passageAnchorKey(bookOrder, chapter, verse)
                    require(anchorIds.put(key, cursor.getLong(0)) == null) {
                        "Duplicate KJV passage anchor: $key"
                    }
                }
            }
            require(anchorIds.size == 31_102) {
                "The complete bundled KJV must be installed before cross-references."
            }

            val resource = ResourceEntity(
                resourceId = resourceId,
                resourceType = manifest.getString("resourceType"),
                name = manifest.getString("name"),
                sourceUrl = source.getString("repository"),
                licenseId = manifest.getJSONObject("license").getString("id"),
                licenseUrl = manifest.getJSONObject("license").getString("url"),
                attribution = manifest.getJSONObject("license").getString("attribution")
            )
            val provenanceSource = ProvenanceSourceEntity(
                sourceId = SOURCE_ID,
                sourceKey = "crossreferences-org:bible-cross-references",
                name = "CrossReferences.org Bible Cross-References",
                publisher = "CrossReferences.org",
                sourceUrl = source.getString("repository"),
                licenseId = manifest.getJSONObject("license").getString("id"),
                attribution = manifest.getJSONObject("license").getString("attribution")
            )
            val provenanceRecordId = "$releaseId$PROVENANCE_SUFFIX"
            val limitationsArray = manifest.getJSONArray("limitations")
            val limitations = (0 until limitationsArray.length()).joinToString("\n") {
                limitationsArray.getString(it)
            }
            val provenanceRecord = ProvenanceRecordEntity(
                provenanceRecordId = provenanceRecordId,
                sourceId = SOURCE_ID,
                resourceReleaseId = releaseId,
                sourceRecordLocator = source.getString("repository") + "/blob/" +
                    source.getString("commit") + "/" + source.getString("dataFile"),
                provenanceClass = "source_authored_cross_reference",
                derivationMethod = transformation.getString("method"),
                derivationVersion = source.getString("commit"),
                limitations = limitations
            )
            val stagingRelease = ResourceReleaseEntity(
                releaseId = releaseId,
                resourceId = resourceId,
                version = version,
                sourceRevision = source.getString("commit"),
                payloadSha256 = verifiedPayload.sha256,
                installedAt = System.currentTimeMillis(),
                isVerified = false,
                isActive = false
            )

            db.withTransaction {
                val existingRelease = db.resourceDao().releaseById(releaseId)
                requireReplaceableStagingRelease(existingRelease)
                if (existingRelease != null) {
                    db.resourceDao().deleteRelease(releaseId)
                }
                db.resourceDao().insertResource(resource)
                db.resourceDao().updateResource(resource)
                db.resourceDao().insertRelease(stagingRelease)
                db.provenanceDao().insertSource(provenanceSource)
                db.provenanceDao().updateSource(provenanceSource)
                db.provenanceDao().insertRecord(provenanceRecord)
            }

            CrossReferenceLoadState.installing(0, expectedRows)
            // The pinned source has one exact duplicate, adjacent to its first occurrence.
            // The manifest's raw/unique/duplicate counts below fail closed if a future
            // payload introduces non-adjacent duplicates; no global line set is needed.
            var previousSourceRow: String? = null
            // Match the final cardinality without a mid-import resize at the default load factor.
            val seenSourceVerses = HashSet<Long>(41_500)
            // Source rows are processed serially. Reuse this set rather than allocating
            // roughly 63k short-lived HashSet instances during a full pack import.
            val seenTargetsInRow = HashSet<String>()
            val nodeBatch = ArrayList<ResourceNodeEntity>(BATCH_SIZE + 64)
            val targetNodeBatch = ArrayList<ResourceNodeEntity>(BATCH_SIZE + 64)
            // Keep only the current write batch in memory. The database's unique
            // indexes deduplicate target nodes already committed by earlier batches.
            val pendingTargetNodeKeys = HashSet<String>(BATCH_SIZE + 64)
            val edgeBatch = ArrayList<RelationshipEdgeEntity>(BATCH_SIZE + 64)

            var processedRows = 0
            var uniqueRows = 0
            var edgeCount = 0
            var expandedVerseCount = 0
            var duplicateTargetGroups = 0

            suspend fun flushBatch() {
                if (nodeBatch.isEmpty() && targetNodeBatch.isEmpty() && edgeBatch.isEmpty()) return
                db.withTransaction {
                    if (nodeBatch.isNotEmpty()) {
                        db.resourceGraphDao().insertNodes(nodeBatch.toList())
                    }
                    if (targetNodeBatch.isNotEmpty()) {
                        db.resourceGraphDao().insertNodesIgnoringDuplicates(targetNodeBatch.toList())
                    }
                    if (edgeBatch.isNotEmpty()) {
                        db.resourceGraphDao().insertEdges(edgeBatch.toList())
                    }
                }
                nodeBatch.clear()
                targetNodeBatch.clear()
                pendingTargetNodeKeys.clear()
                edgeBatch.clear()
            }

            sourceFile.bufferedReader(Charsets.UTF_8).use { reader: BufferedReader ->
                val header = reader.readLine()
                require(header == "book\tchapter\tverse\tanchor\treferences") {
                    "Unexpected cross-reference TSV header."
                }
                var lineNumber = 1
                while (true) {
                    val line = reader.readLine() ?: break
                    lineNumber++
                    // Scan the five TSV fields directly. split() allocates a list
                    // and its backing storage for every one of the 63k source rows.
                    val firstTab = line.indexOf('\t')
                    val secondTab = line.indexOf('\t', firstTab + 1)
                    val thirdTab = line.indexOf('\t', secondTab + 1)
                    val fourthTab = line.indexOf('\t', thirdTab + 1)
                    require(
                        firstTab > 0 && secondTab > firstTab + 1 &&
                            thirdTab > secondTab + 1 && fourthTab > thirdTab &&
                            line.indexOf('\t', fourthTab + 1) == -1
                    ) {
                        "Cross-reference record $lineNumber has an invalid field count."
                    }
                    val abbreviation = line.substring(0, firstTab)
                    val chapter = line.substring(firstTab + 1, secondTab).toIntOrNull()
                        ?: error("Invalid source chapter on cross-reference record $lineNumber.")
                    val verse = line.substring(secondTab + 1, thirdTab).toIntOrNull()
                        ?: error("Invalid source verse on cross-reference record $lineNumber.")
                    val anchorPhrase = line.substring(thirdTab + 1, fourthTab).trim()
                    val references = line.substring(fourthTab + 1)
                    require(anchorPhrase.isNotEmpty() && references.isNotBlank()) {
                        "Empty phrase or target list on cross-reference record $lineNumber."
                    }

                    val sourceBookOrder = bookIndexByAbbreviation[abbreviation]
                        ?: error("Unknown source book abbreviation on record $lineNumber.")
                    val sourcePassageKey = passageAnchorKey(sourceBookOrder, chapter, verse)
                    val sourceAnchorId = anchorIds[sourcePassageKey]
                        ?: error("Source passage does not exist in the bundled KJV: $abbreviation $chapter:$verse")
                    seenSourceVerses.add(sourceAnchorId)

                    if (line != previousSourceRow) {
                        previousSourceRow = line
                        uniqueRows++
                        val sourceNodeKey = "$releaseId:source:$lineNumber"
                        nodeBatch += ResourceNodeEntity(
                            nodeKey = sourceNodeKey,
                            resourceReleaseId = releaseId,
                            nodeType = "phrase_anchor",
                            sourceKey = "tsv-line:$lineNumber",
                            displayLabel = anchorPhrase,
                            passageAnchorId = sourceAnchorId
                        )

                        seenTargetsInRow.clear()
                        // Walk target delimiters in place instead of allocating a
                        // list and its backing array for every source record.
                        var targetStart = 0
                        var targetIndex = 0
                        while (true) {
                            val separator = references.indexOf('|', targetStart)
                            val targetEnd = if (separator < 0) references.length else separator
                            val rawTarget = references.substring(targetStart, targetEnd)
                            val parsed = parseTargetReference(
                                rawTarget,
                                bookIndexByAbbreviation,
                                anchorIds
                            )
                            val targetBookKey = BibleResourceIds.KJV_BOOK_KEYS[parsed.bookOrder]
                            val canonicalTargetKey =
                                "$targetBookKey:${parsed.chapter}:${parsed.normalizedVerseSpec}"
                            val targetNodeKey = "$releaseId:target:$canonicalTargetKey"
                            val targetAnchorId = anchorIds[
                                passageAnchorKey(parsed.bookOrder, parsed.chapter, parsed.firstVerse)
                            ] ?: error("Target passage does not exist in the bundled KJV: $rawTarget")

                            if (pendingTargetNodeKeys.add(targetNodeKey)) {
                                targetNodeBatch += ResourceNodeEntity(
                                    nodeKey = targetNodeKey,
                                    resourceReleaseId = releaseId,
                                    nodeType = "passage_reference",
                                    sourceKey = "target:$canonicalTargetKey",
                                    displayLabel = rawTarget.trim(),
                                    passageAnchorId = targetAnchorId
                                )
                            }

                            if (seenTargetsInRow.add(canonicalTargetKey)) {
                                edgeBatch += RelationshipEdgeEntity(
                                    relationshipId = "$releaseId:edge:$lineNumber:$targetIndex",
                                    sourceNodeKey = sourceNodeKey,
                                    targetNodeKey = targetNodeKey,
                                    relationshipType = "cross_reference",
                                    directionality = "directed",
                                    provenanceRecordId = provenanceRecordId
                                )
                                edgeCount++
                                expandedVerseCount += parsed.expandedVerseCount
                            } else {
                                duplicateTargetGroups++
                            }

                            if (separator < 0) break
                            targetStart = separator + 1
                            targetIndex++
                        }
                    }

                    processedRows++
                    if (nodeBatch.size >= BATCH_SIZE ||
                        targetNodeBatch.size >= BATCH_SIZE ||
                        edgeBatch.size >= BATCH_SIZE
                    ) {
                        flushBatch()
                    }
                    if (processedRows % 250 == 0) {
                        CrossReferenceLoadState.installing(processedRows, expectedRows)
                    }
                }
            }
            flushBatch()

            require(processedRows == expectedRows) {
                "Expected $expectedRows source rows, imported $processedRows."
            }
            require(uniqueRows == expectedUniqueRows) {
                "Expected $expectedUniqueRows unique source rows, imported $uniqueRows."
            }
            require(seenSourceVerses.size == expectedSourceVerses) {
                "Unexpected source passage coverage: ${seenSourceVerses.size}."
            }
            val graphDao = db.resourceGraphDao()
            val actualTargetNodeCount = graphDao.targetNodeCountForRelease(releaseId)
            require(actualTargetNodeCount == expectedTargetGroups) {
                "Expected $expectedTargetGroups target groups, stored $actualTargetNodeCount."
            }
            require(edgeCount == expectedEdges) {
                "Expected $expectedEdges cross-reference edges, imported $edgeCount."
            }
            require(expandedVerseCount == expectedExpandedVerses) {
                "Unexpected expanded target reference count: $expandedVerseCount."
            }
            require(processedRows - uniqueRows == expectedDuplicateRows) {                "Unexpected duplicate source row count."
            }
            require(duplicateTargetGroups == expectedDuplicateTargets) {
                "Unexpected duplicate target group count: $duplicateTargetGroups."
            }

            val actualNodeCount = graphDao.nodeCountForRelease(releaseId)
            val actualEdgeCount = graphDao.edgeCountForRelease(releaseId)
            val invalidEdges = graphDao.invalidEdgeCountForRelease(releaseId)
            val provenanceCount = db.provenanceDao().recordCountForRelease(releaseId)
            require(actualNodeCount == expectedNodes) {
                "Expected $expectedNodes graph nodes, stored $actualNodeCount."
            }
            require(actualEdgeCount == expectedEdges) {
                "Expected $expectedEdges graph edges, stored $actualEdgeCount."
            }
            require(invalidEdges == 0) {
                "The graph contains $invalidEdges cross-release edges."
            }
            require(provenanceCount == 1) {
                "The resource must have exactly one pack-level provenance record."
            }

            db.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
                require(!cursor.moveToFirst()) {
                    "Foreign-key validation failed after cross-reference installation."
                }
            }

            val persistedGraphDigest = graphContentSha256ForRelease(db, releaseId)
                ?: error("The installed cross-reference graph could not be fingerprinted.")
            db.withTransaction {
                db.resourceDao().deactivateReleases(resourceId)
                db.resourceDao().updateRelease(
                    stagingRelease.copy(
                        contentSha256 = persistedGraphDigest,
                        isVerified = true,
                        isActive = true
                    )
                )
            }
            CrossReferenceLoadState.installed(expectedRows)
            Log.i(
                TAG,
                "Installed $actualNodeCount nodes and $actualEdgeCount edges " +
                    "from ${verifiedPayload.byteCount} verified bytes."
            )
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                runCatching {
                    discardUnverifiedRelease(db, manifest.getString("releaseId"))
                }.onFailure { cleanupError ->
                    Log.e(TAG, "Could not clean cancelled cross-reference staging data", cleanupError)
                }
            }
            CrossReferenceLoadState.available("Installation was cancelled. Scripture reading is unaffected.")
            throw cancelled
        } catch (error: Exception) {
            runCatching {
                discardUnverifiedRelease(db, manifest.getString("releaseId"))
            }.onFailure { cleanupError ->
                Log.e(TAG, "Could not clean failed cross-reference staging data", cleanupError)
            }
            CrossReferenceLoadState.failed(
                error.message ?: "Cross-reference installation failed."
            )
            Log.e(TAG, "Cross-reference resource installation failed", error)
            throw error
        }
    }

    /**
     * A retry may replace an abandoned staging release, but must never delete a
     * verified release just because its stored graph failed an integrity check.
     * Removing a verified resource remains an explicit user action.
     */
    internal fun requireReplaceableStagingRelease(existingRelease: ResourceReleaseEntity?) {
        check(existingRelease == null || !existingRelease.isVerified) {
            "A verified release with this identity already exists. Remove the resource before reinstalling it."
        }
    }

    /**
     * Removes only an unverified staging release. A verified release is never
     * discarded by failure cleanup, preserving the last known-good resource.
     */
    internal suspend fun discardUnverifiedRelease(db: AppDatabase, releaseId: String) {
        db.withTransaction {
            val release = db.resourceDao().releaseById(releaseId)
            if (release != null && !release.isVerified) {
                db.resourceDao().deleteRelease(releaseId)
            }
        }
    }

    /**
     * Fingerprints the persisted graph, not merely the downloaded file. Row counts
     * and foreign keys cannot detect valid-looking edits to labels or edge targets.
     * Stable ordering and length-prefixed nullable fields make the digest unambiguous.
     */
    private suspend fun graphContentSha256ForRelease(db: AppDatabase, releaseId: String): String? {
        val coroutineContext = currentCoroutineContext()
        coroutineContext.ensureActive()
        // This synchronous cursor scan can run for tens of seconds on the full
        // graph. Lower only the current worker's priority and always restore it:
        // Dispatchers.IO reuses threads, so leaking priority would hurt unrelated work.
        val threadId = Process.myTid()
        val previousThreadPriority = Process.getThreadPriority(threadId)
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            val digest = MessageDigest.getInstance("SHA-256")
            // Reuse the four-byte length prefix for every field. The previous
            // implementation allocated a new ByteArray for every value, producing
            // millions of tiny allocations while fingerprinting the full graph.
            val lengthPrefix = ByteArray(Int.SIZE_BYTES)
            fun add(value: String?) {
                val bytes = value?.toByteArray(Charsets.UTF_8)
                val length = bytes?.size ?: -1
                lengthPrefix[0] = (length ushr 24).toByte()
                lengthPrefix[1] = (length ushr 16).toByte()
                lengthPrefix[2] = (length ushr 8).toByte()
                lengthPrefix[3] = length.toByte()
                digest.update(lengthPrefix)
                if (bytes != null) digest.update(bytes)
            }
            // Debug-only checkpoints isolate which SQLite cursor scan accounts for
            // transient native-heap/PSS growth. Release builds pay no sampling cost.
            fun logVerificationStage(stage: String, startedAt: Long) {
                if (!BuildConfig.DEBUG) return
                val memoryInfo = Debug.MemoryInfo()
                Debug.getMemoryInfo(memoryInfo)
                Log.i(
                    TAG,
                    "Graph verification stage=$stage, " +
                        "elapsedMs=${SystemClock.elapsedRealtime() - startedAt}, " +
                        "processPss=${memoryInfo.totalPss}KiB, " +
                        "pssBreakdown=dalvik:${memoryInfo.dalvikPss}KiB," +
                        "native:${memoryInfo.nativePss}KiB,other:${memoryInfo.otherPss}KiB, " +
                        "privateDirty=dalvik:${memoryInfo.dalvikPrivateDirty}KiB," +
                        "native:${memoryInfo.nativePrivateDirty}KiB,other:${memoryInfo.otherPrivateDirty}KiB, " +
                        "nativeHeapAllocated=${Debug.getNativeHeapAllocatedSize()}B."
                )
                // If native PSS is anomalously large while the allocator reports a
                // small heap, inspect the largest private-dirty mappings. This is
                // debug-only and deliberately runs only for the anomalous case.
                if (memoryInfo.nativePss > 128 * 1024) {
                    val smaps = File("/proc/self/smaps")
                    Log.i(TAG, "smaps diagnostic triggered: nativePss=${memoryInfo.nativePss}KiB, " +
                        "exists=${smaps.exists()},canRead=${smaps.canRead()}.")
                    logLargestPrivateDirtyMappings()
                }
            }

            var stageStartedAt = SystemClock.elapsedRealtime()
            val nodeCursor = db.openHelper.readableDatabase.query(
                """
                SELECT nodeKey, resourceReleaseId, nodeType, sourceKey, displayLabel,
                       CAST(passageAnchorId AS TEXT)
                FROM resource_nodes
                WHERE resourceReleaseId = ?
                ORDER BY nodeKey
                """.trimIndent(),
                arrayOf(releaseId)
            )
            nodeCursor.use { cursor ->
                var rowsChecked = 0
                while (cursor.moveToNext()) {
                    if ((rowsChecked++ and 0xff) == 0) coroutineContext.ensureActive()
                    add("NODE")
                    for (index in 0 until cursor.columnCount) add(cursor.getString(index))
                }
            }
            logVerificationStage("nodes", stageStartedAt)

            stageStartedAt = SystemClock.elapsedRealtime()
            // Walk the edge primary-key index in canonical relationshipId order.
            // The source-node membership probe is a primary-key lookup. This avoids
            // materializing a temporary ORDER BY B-tree for the 300k-edge graph.
            // The benchmarked query preserves the exact canonical digest sequence.
            val edgeCursor = db.openHelper.readableDatabase.query(
                """
                SELECT e.relationshipId, e.sourceNodeKey, e.targetNodeKey,
                       e.relationshipType, e.directionality, e.provenanceRecordId
                FROM relationship_edges AS e
                    INDEXED BY sqlite_autoindex_relationship_edges_1
                WHERE EXISTS (
                    SELECT 1 FROM resource_nodes AS n
                    WHERE n.nodeKey = e.sourceNodeKey AND n.resourceReleaseId = ?
                )
                ORDER BY e.relationshipId
                """.trimIndent(),
                arrayOf(releaseId)
            )
            edgeCursor.use { cursor ->
                var rowsChecked = 0
                while (cursor.moveToNext()) {
                    if ((rowsChecked++ and 0xff) == 0) coroutineContext.ensureActive()
                    add("EDGE")
                    for (index in 0 until cursor.columnCount) add(cursor.getString(index))
                }
            }
            logVerificationStage("edges", stageStartedAt)

            // Provenance is part of the relationship's meaning.
            stageStartedAt = SystemClock.elapsedRealtime()
            // Protect the source record, derivation notes, limitations, attribution and licence metadata
            // with the same fingerprint as the graph edges that depend on them.
            val provenanceCursor = db.openHelper.readableDatabase.query(
                """
                SELECT provenanceRecordId, sourceId, resourceReleaseId, sourceRecordLocator,
                       provenanceClass, derivationMethod, derivationVersion, limitations
                FROM provenance_records
                WHERE resourceReleaseId = ?
                ORDER BY provenanceRecordId
                """.trimIndent(),
                arrayOf(releaseId)
            )
            provenanceCursor.use { cursor ->
                var rowsChecked = 0
                while (cursor.moveToNext()) {
                    if ((rowsChecked++ and 0xff) == 0) coroutineContext.ensureActive()
                    add("PROVENANCE")
                    for (index in 0 until cursor.columnCount) add(cursor.getString(index))
                }
            }
            logVerificationStage("provenance-records", stageStartedAt)

            stageStartedAt = SystemClock.elapsedRealtime()
            val sourceCursor = db.openHelper.readableDatabase.query(
                """
                SELECT sourceId, sourceKey, name, publisher, sourceUrl, licenseId, attribution
                FROM provenance_sources
                WHERE sourceId IN (
                    SELECT sourceId FROM provenance_records WHERE resourceReleaseId = ?
                )
                ORDER BY sourceId
                """.trimIndent(),
                arrayOf(releaseId)
            )
            sourceCursor.use { cursor ->
                var rowsChecked = 0
                while (cursor.moveToNext()) {
                    if ((rowsChecked++ and 0xff) == 0) coroutineContext.ensureActive()
                    add("SOURCE")
                    for (index in 0 until cursor.columnCount) add(cursor.getString(index))
                }
            }
            logVerificationStage("provenance-sources", stageStartedAt)

            stageStartedAt = SystemClock.elapsedRealtime()
            val resourceCursor = db.openHelper.readableDatabase.query(
                """
                SELECT resourceId, resourceType, name, sourceUrl, licenseId, licenseUrl, attribution
                FROM resources
                WHERE resourceId = (
                    SELECT resourceId FROM resource_releases WHERE releaseId = ?
                )
                """.trimIndent(),
                arrayOf(releaseId)
            )
            resourceCursor.use { cursor ->
                var rowsChecked = 0
                while (cursor.moveToNext()) {
                    if ((rowsChecked++ and 0xff) == 0) coroutineContext.ensureActive()
                    add("RESOURCE")
                    for (index in 0 until cursor.columnCount) add(cursor.getString(index))
                }
            }
            logVerificationStage("resource", stageStartedAt)

            stageStartedAt = SystemClock.elapsedRealtime()
            val releaseCursor = db.openHelper.readableDatabase.query(
                """
                SELECT releaseId, resourceId, version, sourceRevision, payloadSha256
                FROM resource_releases
                WHERE releaseId = ?
                """.trimIndent(),
                arrayOf(releaseId)
            )
            releaseCursor.use { cursor ->
                var rowsChecked = 0
                while (cursor.moveToNext()) {
                    if ((rowsChecked++ and 0xff) == 0) coroutineContext.ensureActive()
                    add("RELEASE")
                    for (index in 0 until cursor.columnCount) add(cursor.getString(index))
                }
            }
            logVerificationStage("release", stageStartedAt)
            return digest.digest().toHex()
        } finally {
            Process.setThreadPriority(previousThreadPriority)
        }
    }

    private suspend fun downloadPayload(context: Context, source: JSONObject): File {
        CrossReferenceLoadState.downloading()
        val expectedBytes = source.getLong("dataFileSizeBytes")
        val url = URL(source.getString("rawDataUrl"))
        require(isApprovedCrossReferencePayloadUrl(url)) {
            "The cross-reference payload URL is not an approved HTTPS source."
        }
        val connection = url.openConnection() as HttpURLConnection
        val destination = File(
            context.cacheDir,
            "verseweb-crossrefs-${source.getString("commit").take(8)}.tsv.part"
        )
        destination.delete()

        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 180_000
            // Do not follow redirects: the pinned host is the only approved network destination.
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "VerseWeb-Android")
            connection.setRequestProperty("Accept-Encoding", "identity")
            require(connection.responseCode == HttpURLConnection.HTTP_OK) {
                "The cross-reference server returned HTTP ${connection.responseCode}."
            }
            val declaredLength = connection.contentLengthLong
            if (declaredLength > 0) {
                require(declaredLength == expectedBytes) {
                    "The downloaded resource has an unexpected content length."
                }
            }

            connection.inputStream.use { input ->
                destination.outputStream().buffered().use { output ->
                    copyCrossReferencePayloadWithinSize(input, output, expectedBytes)
                }
            }
            return destination
        } catch (error: Exception) {
            destination.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun verifyPayload(file: File, source: JSONObject): VerifiedPayload {
        val expectedBytes = source.getLong("dataFileSizeBytes")
        require(file.isFile && file.length() == expectedBytes) {
            "The cross-reference payload has an unexpected size."
        }

        val sha256 = MessageDigest.getInstance("SHA-256")
        val gitBlobSha1 = MessageDigest.getInstance("SHA-1")
        gitBlobSha1.update("blob $expectedBytes\u0000".toByteArray(Charsets.US_ASCII))

        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                sha256.update(buffer, 0, count)
                gitBlobSha1.update(buffer, 0, count)
            }
        }

        val actualSha256 = sha256.digest().toHex()
        val actualGitBlobSha1 = gitBlobSha1.digest().toHex()
        require(actualSha256 == source.getString("dataFileSha256")) {
            "Cross-reference SHA-256 verification failed."
        }
        require(actualGitBlobSha1 == source.getString("dataFileGitBlobSha")) {
            "Cross-reference upstream Git blob verification failed."
        }
        return VerifiedPayload(actualSha256, expectedBytes)
    }

    /** Packs a canonical (book, chapter, verse) tuple without allocating Triple keys. */
    private fun passageAnchorKey(bookOrder: Int, chapter: Int, verse: Int): Long {
        require(bookOrder in 0..0xffff && chapter in 0..0xffff && verse in 0..0xffff) {
            "Passage coordinates exceed the packed anchor-key range."
        }
        return (bookOrder.toLong() shl 32) or
            (chapter.toLong() shl 16) or verse.toLong()
    }

    private fun parseTargetReference(
        reference: String,
        bookIndexByAbbreviation: Map<String, Int>,
        anchorIds: Map<Long, Long>
    ): ParsedTargetReference {
        val match = targetReferencePattern.matchEntire(reference.trim())
            ?: error("Malformed target reference: $reference")
        val bookOrder = bookIndexByAbbreviation[match.groupValues[1]]
            ?: error("Unknown target book in reference: $reference")
        val chapter = match.groupValues[2].toIntOrNull()
            ?: error("Invalid target chapter in reference: $reference")
        require(chapter > 0) { "Invalid target chapter in reference: $reference" }

        var firstVerse: Int? = null
        var expandedCount = 0
        val normalizedParts = ArrayList<String>()
        for (rawPart in match.groupValues[3].split(',')) {
            val part = rawPart.trim()
            val range = verseRangePattern.matchEntire(part)
                ?: error("Malformed target verse range in reference: $reference")
            val start = range.groupValues[1].toIntOrNull()
                ?: error("Invalid target verse in reference: $reference")
            val end = range.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: start
            require(start > 0 && end >= start) {
                "Invalid target verse range in reference: $reference"
            }
            if (firstVerse == null) firstVerse = start
            for (verse in start..end) {
                require(anchorIds.containsKey(passageAnchorKey(bookOrder, chapter, verse))) {
                    "Target verse does not exist in the bundled KJV: $reference"
                }
            }
            expandedCount += end - start + 1
            normalizedParts += if (start == end) start.toString() else "$start-$end"
        }

        return ParsedTargetReference(
            bookOrder = bookOrder,
            chapter = chapter,
            firstVerse = firstVerse ?: error("Target reference has no verses: $reference"),
            normalizedVerseSpec = normalizedParts.joinToString(","),
            expandedVerseCount = expandedCount
        )
    }

    private fun readManifest(context: Context): JSONObject =
        context.assets.open(MANIFEST_ASSET).bufferedReader().use { reader ->
            JSONObject(reader.readText())
        }



    /** Reports the largest private-dirty mappings when debug PSS accounting is anomalous. */
    private fun logLargestPrivateDirtyMappings() {
        if (!BuildConfig.DEBUG) return
        data class Mapping(val header: String, val pssKiB: Int, val privateDirtyKiB: Int, val rssKiB: Int)
        val largest = ArrayList<Mapping>(12)
        var header = "unknown"
        var pss = 0
        var privateDirty = 0
        var rss = 0
        var mappingCount = 0
        fun retainCurrent() {
            if (privateDirty == 0 && pss == 0 && rss == 0) return
            val mapping = Mapping(header, pss, privateDirty, rss)
            if (largest.size < 12) {
                largest += mapping
                largest.sortByDescending { it.privateDirtyKiB }
            } else if (privateDirty > largest.last().privateDirtyKiB) {
                largest[largest.lastIndex] = mapping
                largest.sortByDescending { it.privateDirtyKiB }
            }
        }
        try {
            File("/proc/self/smaps").bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    val firstToken = line.substringBefore(' ')
                    val isMappingHeader = firstToken.contains('-') &&
                        firstToken.all { it == '-' || it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
                    when {
                        isMappingHeader -> {
                            retainCurrent()
                            mappingCount++
                            header = line
                            pss = 0
                            privateDirty = 0
                            rss = 0
                        }
                        line.startsWith("Pss:") -> pss = line.substringAfter(':').trim().substringBefore(' ').toIntOrNull() ?: 0
                        line.startsWith("Private_Dirty:") -> privateDirty = line.substringAfter(':').trim().substringBefore(' ').toIntOrNull() ?: 0
                        line.startsWith("Rss:") -> rss = line.substringAfter(':').trim().substringBefore(' ').toIntOrNull() ?: 0
                    }
                }
                retainCurrent()
            }
            Log.i(TAG, "smaps diagnostic parsed $mappingCount mappings; retained ${largest.size}.")
            largest.forEachIndexed { index, mapping ->
                Log.i(TAG, "Large private-dirty mapping #${index + 1}: " +
                    "privateDirty=${mapping.privateDirtyKiB}KiB,pSS=${mapping.pssKiB}KiB," +
                    "rss=${mapping.rssKiB}KiB,map=${mapping.header}")
            }
        } catch (error: Exception) {
            Log.w(TAG, "Could not inspect process smaps mappings", error)
        }
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }
}