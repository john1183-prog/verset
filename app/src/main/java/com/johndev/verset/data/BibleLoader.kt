package com.johndev.verset.data

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import android.util.Log
import com.johndev.verset.StartupDiagnostics
import androidx.room.withTransaction
import org.json.JSONArray
import java.io.InputStreamReader
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Locale

/** Streams the bundled KJV into a verified, immutable resource release. */
object BibleLoader {
    private const val TAG = "VersetBibleLoader"
    private const val RESOURCE_ID = BibleResourceIds.KJV_RESOURCE
    private const val EDITION_ID = BibleResourceIds.KJV_EDITION
    private const val SCHEME_ID = BibleResourceIds.KJV_REFERENCE_SCHEME
    private const val CANON_ID = BibleResourceIds.KJV_CANON_PROFILE
    private const val SOURCE_REVISION = "a9aa4e55afbb3e095f57e4b14cd1f22c5ee8d7c9"
    private const val SOURCE_COMMIT_URL = "https://github.com/aruljohn/Bible-kjv/tree/a9aa4e55afbb3e095f57e4b14cd1f22c5ee8d7c9"
    private const val SOURCE_LICENSE_URL = "https://github.com/aruljohn/Bible-kjv/blob/a9aa4e55afbb3e095f57e4b14cd1f22c5ee8d7c9/LICENSE"
    private const val BATCH_SIZE = 300
    private const val EXPECTED_KJV_VERSES = 31_102
    private const val EXPECTED_KJV_CHAPTERS = 1_189
    private val WORD_REGEX = Regex("[\\p{L}\\p{N}]+")

    private val bookKeys = listOf(
        "GEN","EXO","LEV","NUM","DEU","JOS","JDG","RUT","1SA","2SA","1KI","2KI",
        "1CH","2CH","EZR","NEH","EST","JOB","PSA","PRO","ECC","SNG","ISA","JER",
        "LAM","EZK","DAN","HOS","JOL","AMO","OBA","JON","MIC","NAM","HAB","ZEP",
        "HAG","ZEC","MAL","MAT","MRK","LUK","JHN","ACT","ROM","1CO","2CO","GAL",
        "EPH","PHP","COL","1TH","2TH","1TI","2TI","TIT","PHM","HEB","JAS","1PE",
        "2PE","1JN","2JN","3JN","JUD","REV"
    )

    private data class SourceVerse(val bookIndex: Int, val chapter: Int, val verse: Int, val text: String)

    suspend fun loadIfNeeded(context: Context, db: AppDatabase) {
        BibleLoadState.setLoading(true)
        val loadStartedAt = android.os.SystemClock.elapsedRealtime()
        try {
            val assetHashStartedAt = android.os.SystemClock.elapsedRealtime()
            val expectedVerseHash = sha256Asset(context, "kjv_verses.json")
            val expectedBooksHash = sha256Asset(context, "kjv_books.json")
            val releaseHash = sha256Text(
                "kjv_verses.json:$expectedVerseHash\nkjv_books.json:$expectedBooksHash"
            )
            val releaseId = "verset.kjv.bundle." + releaseHash.take(24)
            Log.i(TAG, "phase=asset-hashing durationMs=${android.os.SystemClock.elapsedRealtime() - assetHashStartedAt}")

            val databaseProbeStartedAt = android.os.SystemClock.elapsedRealtime()
            val activeRelease = db.resourceDao().activeRelease(RESOURCE_ID)
            Log.i(TAG, "phase=database-open-and-release-lookup durationMs=${android.os.SystemClock.elapsedRealtime() - databaseProbeStartedAt}")
            if (activeRelease?.releaseId == releaseId && isReleaseContentComplete(db, releaseId, releaseHash)) {
                Log.i(TAG, "startup-path=verified-warm durationMs=${android.os.SystemClock.elapsedRealtime() - loadStartedAt}")
                StartupDiagnostics.markOnce("bible-load-finished")
                return
            }
            if (activeRelease?.releaseId == releaseId) {
                // A matching hash does not excuse damaged local rows. Remove the
                // incomplete release so the transaction below can rebuild it.
                db.withTransaction { db.resourceDao().deleteRelease(releaseId) }
            }

            // Reuse an already verified release only after checking its complete corpus.
            val existingRelease = db.resourceDao().releaseById(releaseId)
            if (existingRelease != null) {
                if (existingRelease.isVerified && isReleaseContentComplete(db, releaseId, releaseHash)) {
                    db.withTransaction {
                        db.resourceDao().deactivateReleases(RESOURCE_ID)
                        db.resourceDao().updateRelease(existingRelease.copy(isActive = true))
                    }
                    Log.i(TAG, "startup-path=verified-existing-release durationMs=${android.os.SystemClock.elapsedRealtime() - loadStartedAt}")
                    StartupDiagnostics.markOnce("bible-load-finished")
                    return
                }
                db.withTransaction { db.resourceDao().deleteRelease(releaseId) }
            }

            val importStartedAt = android.os.SystemClock.elapsedRealtime()
            val booksArray = JSONArray(
                context.assets.open("kjv_books.json").bufferedReader().use { it.readText() }
            )
            require(booksArray.length() == bookKeys.size) { "Expected 66 KJV books, got ${booksArray.length()}" }

            val books = ArrayList<BookEntity>(booksArray.length())
            val canonBooks = ArrayList<CanonProfileBookEntity>(booksArray.length())
            val aliases = ArrayList<BookAliasEntity>(booksArray.length() * 2)
            for (i in 0 until booksArray.length()) {
                val item = booksArray.getJSONObject(i)
                val index = item.getInt("index")
                require(index == i && index in bookKeys.indices) { "Invalid KJV book index: $index" }
                val name = item.getString("name")
                val key = bookKeys[index]
                books += BookEntity(key, name, item.getString("testament"), item.getInt("chapters"))
                canonBooks += CanonProfileBookEntity(CANON_ID, key, index)
                aliases += BookAliasEntity("$key:name", key, name, normalize(name))
                val short = shortNames[index]
                if (short != null) aliases += BookAliasEntity("$key:short", key, short, normalize(short))
            }

            db.withTransaction {
                val resource = ResourceEntity(
                    resourceId = RESOURCE_ID,
                    resourceType = "bible",
                    name = "Bundled King James Version dataset",
                    sourceUrl = SOURCE_COMMIT_URL,
                    licenseId = "MIT",
                    licenseUrl = SOURCE_LICENSE_URL,
                    attribution = "Structured JSON dataset from Arul John at $SOURCE_REVISION; MIT notice retained. Rights in the underlying Authorized Version remain territory-dependent."
                )
                db.resourceDao().insertResource(resource)
                db.resourceDao().updateResource(resource)
                db.resourceDao().insertRelease(
                    ResourceReleaseEntity(
                        releaseId = releaseId,
                        resourceId = RESOURCE_ID,
                        version = "bundle-sha256-$releaseHash",
                        sourceRevision = SOURCE_REVISION,
                        payloadSha256 = releaseHash,
                        installedAt = System.currentTimeMillis()
                    )
                )
                db.referenceSchemeDao().insert(
                    ReferenceSchemeEntity(
                        SCHEME_ID,
                        "Bundled KJV native verse labels",
                        "Native verse labels verified against all 66 upstream book files at source commit $SOURCE_REVISION."
                    )
                )
                db.bookDao().insertCanonProfile(
                    CanonProfileEntity(CANON_ID, "Protestant 66-book order", "verset-kjv-bundle-1")
                )
                db.bookDao().insertBooks(books)
                db.bookDao().insertCanonBooks(canonBooks)
                db.bookDao().insertAliases(aliases)
                db.editionDao().insert(
                    BibleEditionEntity(
                        EDITION_ID, RESOURCE_ID,
                        "King James Version (bundled dataset)", "KJV", "en",
                        SCHEME_ID, CANON_ID, null
                    )
                )
                val provenanceSource = ProvenanceSourceEntity(
                    sourceId = BibleResourceIds.KJV_PROVENANCE_SOURCE,
                    sourceKey = "aruljohn-bible-kjv@$SOURCE_REVISION",
                    name = "Arul John KJV JSON dataset",
                    publisher = "Arul John",
                    sourceUrl = SOURCE_COMMIT_URL,
                    licenseId = "MIT",
                    attribution = "Copyright (c) 2019 Arul John. MIT License notice is packaged with the app."
                )
                db.provenanceDao().insertSource(provenanceSource)
                db.provenanceDao().updateSource(provenanceSource)
                db.provenanceDao().insertRecord(
                    ProvenanceRecordEntity(
                        provenanceRecordId = "$releaseId:asset",
                        sourceId = BibleResourceIds.KJV_PROVENANCE_SOURCE,
                        resourceReleaseId = releaseId,
                        sourceRecordLocator = "commit:$SOURCE_REVISION (Books.json and 66 per-book JSON files)",
                        provenanceClass = "upstream_source_dataset_derivation",
                        derivationMethod = "flatten-book-chapter-verse-json",
                        derivationVersion = "1",
                        limitations = "All 31,102 bundled verse records were compared exactly with the pinned source. Underlying Authorized Version distribution rights remain territory-dependent."
                    )
                )

                val parserDigest = MessageDigest.getInstance("SHA-256")
                val sourceContentDigest = MessageDigest.getInstance("SHA-256")
                val digestStream = DigestInputStream(context.assets.open("kjv_verses.json"), parserDigest)
                val anchors = ArrayList<PassageAnchorEntity>(BATCH_SIZE)
                val records = ArrayList<SourceVerse>(BATCH_SIZE)
                var sequence = 0

                suspend fun flushBatch() {
                    if (records.isEmpty()) return
                    db.verseDao().insertPassageAnchors(anchors)
                    val idsByKey = db.verseDao()
                        .passageIdsByStableKeys(anchors.map { it.stableKey })
                        .associate { it.stableKey to it.id }
                    check(idsByKey.size == records.size) { "Passage anchor lookup count mismatch" }

                    // Stable passage keys identify the same canonical anchor across
                    // resource releases. Refresh all canonical metadata on reuse so
                    // a damaged anchor cannot poison every subsequent reinstall.
                    val resolvedAnchors = anchors.map { anchor ->
                        anchor.copy(
                            id = idsByKey[anchor.stableKey]
                                ?: error("Missing passage anchor after insert: ${anchor.stableKey}")
                        )
                    }
                    db.verseDao().updatePassageAnchors(resolvedAnchors)

                    val textUnits = ArrayList<TextUnitEntity>(records.size)
                    records.forEach { row ->
                        val bookKey = bookKeys[row.bookIndex]
                        val stableKey = "$EDITION_ID:$SCHEME_ID:$bookKey:${row.chapter}:${row.verse}"
                        val anchorId = idsByKey[stableKey]
                            ?: error("Missing passage anchor after insert: $stableKey")
                        textUnits += TextUnitEntity(
                            stableUnitKey = "$releaseId:$stableKey",
                            resourceReleaseId = releaseId,
                            passageAnchorId = anchorId,
                            unitType = "verse",
                            text = row.text,
                            sequence = sequence++
                        )
                    }
                    db.verseDao().insertTextUnits(textUnits)

                    // Maintain a bounded, indexed vocabulary for typo suggestions.
                    // Only the current batch is materialized, never the full corpus.
                    val terms = records.asSequence()
                        .flatMap { row -> WORD_REGEX.findAll(row.text) }
                        .map { it.value.lowercase(Locale.ROOT) }
                        .filter { it.length >= 2 }
                        .distinct()
                        .map { token ->
                            SurfaceTermEntity(
                                resourceReleaseId = releaseId,
                                token = token,
                                tokenLength = token.length,
                                initial = token.first().toString()
                            )
                        }
                        .toList()
                    if (terms.isNotEmpty()) db.surfaceTermDao().insertTerms(terms)

                    anchors.clear()
                    records.clear()
                }

                JsonReader(InputStreamReader(digestStream, Charsets.UTF_8)).use { reader ->
                    reader.beginArray()
                    while (reader.hasNext()) {
                        reader.beginObject()
                        var bookIndex = -1
                        var book = ""
                        var chapter = -1
                        var verse = -1
                        var text = ""
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "bookIndex" -> bookIndex = reader.nextInt()
                                "book" -> book = reader.nextString()
                                "chapter" -> chapter = reader.nextInt()
                                "verse" -> verse = reader.nextInt()
                                "text" -> text = reader.nextString()
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                        require(bookIndex in books.indices) { "Invalid bookIndex $bookIndex" }
                        require(books[bookIndex].name == book) { "KJV book/index mismatch at $bookIndex: $book" }
                        require(chapter > 0 && verse > 0 && text.isNotBlank()) { "Invalid KJV verse near row $sequence" }

                        val key = bookKeys[bookIndex]
                        val stableKey = "$EDITION_ID:$SCHEME_ID:$key:$chapter:$verse"
                        updateDigestField(sourceContentDigest, stableKey)
                        updateDigestField(sourceContentDigest, text)
                        anchors += PassageAnchorEntity(
                            stableKey = stableKey,
                            editionId = EDITION_ID,
                            referenceSchemeId = SCHEME_ID,
                            bookKey = key,
                            bookOrder = bookIndex,
                            chapterLabel = chapter.toString(),
                            startVerseLabel = verse.toString()
                        )
                        records += SourceVerse(bookIndex, chapter, verse, text)
                        if (records.size >= BATCH_SIZE) flushBatch()
                    }
                    reader.endArray()
                    check(reader.peek() == JsonToken.END_DOCUMENT) {
                        "Unexpected trailing content in bundled KJV JSON"
                    }
                }
                flushBatch()

                val actualHash = parserDigest.digest().toHex()
                check(actualHash == expectedVerseHash) { "KJV asset changed while importing" }
                check(sequence == EXPECTED_KJV_VERSES) {
                    "KJV source must contain $EXPECTED_KJV_VERSES verses; found $sequence"
                }
                val importedCount = db.verseDao().countForRelease(releaseId)
                check(importedCount == EXPECTED_KJV_VERSES) {
                    "KJV import count mismatch: expected $EXPECTED_KJV_VERSES, found $importedCount"
                }
                val importedChapters = db.verseDao().chapterCount(EDITION_ID)
                check(importedChapters == EXPECTED_KJV_CHAPTERS) {
                    "KJV chapter count mismatch: expected $EXPECTED_KJV_CHAPTERS, found $importedChapters"
                }
                check(db.verseDao().malformedChapterCount(EDITION_ID) == 0) {
                    "KJV chapters must have contiguous verse numbering starting at 1"
                }
                check(db.verseDao().malformedBookChapterCount(EDITION_ID, CANON_ID) == 0) {
                    "KJV book chapter ranges do not match canon metadata"
                }

                // Compare the source sequence with what SQLite actually stored.
                // This catches missing, reordered, mis-linked and altered text rows
                // before a release can become visible to readers.
                val sourceContentHash = sourceContentDigest.digest().toHex()
                val storedContentHash = contentSha256ForRelease(db, releaseId)
                    ?: error("Stored KJV rows failed structural integrity verification")
                check(storedContentHash == sourceContentHash) {
                    "Stored KJV content does not match the imported source sequence"
                }

                db.resourceDao().deactivateReleases(RESOURCE_ID)
                db.resourceDao().updateRelease(
                    ResourceReleaseEntity(
                        releaseId = releaseId,
                        resourceId = RESOURCE_ID,
                        version = "bundle-sha256-$releaseHash",
                        sourceRevision = SOURCE_REVISION,
                        payloadSha256 = releaseHash,
                        contentSha256 = sourceContentHash,
                        installedAt = System.currentTimeMillis(),
                        isVerified = true,
                        isActive = true
                    )
                )
            }
            Log.i(TAG, "startup-path=cold-or-repair importAndVerifyMs=${android.os.SystemClock.elapsedRealtime() - importStartedAt} totalMs=${android.os.SystemClock.elapsedRealtime() - loadStartedAt}")
            StartupDiagnostics.markOnce("bible-load-finished")
        } catch (error: Exception) {
            BibleLoadState.setError(error.message ?: "Unknown Bible installation error")
            Log.e(TAG, "Bundled KJV installation failed", error)
            throw error
        } finally {
            BibleLoadState.setLoading(false)
        }
    }

    private suspend fun isReleaseContentComplete(
        db: AppDatabase,
        releaseId: String,
        expectedPayloadSha256: String
    ): Boolean {
        val release = db.resourceDao().releaseById(releaseId) ?: return false
        val expectedContentHash = release.contentSha256 ?: return false
        val hashStartedAt = android.os.SystemClock.elapsedRealtime()
        val actualContentHash = contentSha256ForRelease(db, releaseId) ?: return false
        Log.i(TAG, "phase=persisted-kjv-content-hash durationMs=${android.os.SystemClock.elapsedRealtime() - hashStartedAt}")
        val validationStartedAt = android.os.SystemClock.elapsedRealtime()
        val complete = release.isVerified &&
            release.resourceId == RESOURCE_ID &&
            release.releaseId == "verset.kjv.bundle.${expectedPayloadSha256.take(24)}" &&
            release.version == "bundle-sha256-$expectedPayloadSha256" &&
            release.sourceRevision == SOURCE_REVISION &&
            release.payloadSha256 == expectedPayloadSha256 &&
            expectedPayloadSha256.matches(Regex("^[0-9a-f]{64}$")) &&
            expectedContentHash.matches(Regex("^[0-9a-f]{64}$")) &&
            actualContentHash == expectedContentHash &&
            db.resourceDao().textUnitCount(releaseId) == EXPECTED_KJV_VERSES &&
            db.verseDao().chapterCount(EDITION_ID) == EXPECTED_KJV_CHAPTERS &&
            db.verseDao().malformedChapterCount(EDITION_ID) == 0 &&
            db.verseDao().malformedBookChapterCount(EDITION_ID, CANON_ID) == 0
        Log.i(TAG, "phase=release-metadata-and-structure-checks durationMs=${android.os.SystemClock.elapsedRealtime() - validationStartedAt} complete=$complete")
        return complete
    }

    /**
     * Hashes the actual persisted corpus in sequence order without materializing
     * all 31,102 verses in memory. A release is invalid if its rows are missing,
     * reordered, linked to the wrong passage, or have changed text.
     */
    private fun contentSha256ForRelease(db: AppDatabase, releaseId: String): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        val cursor = db.openHelper.readableDatabase.query(
            """
            SELECT tu.sequence, tu.stableUnitKey, tu.text, pa.stableKey, tu.unitType,
                   pa.editionId, pa.referenceSchemeId, pa.bookKey, pa.bookOrder,
                   pa.chapterLabel, pa.startVerseLabel
            FROM text_units tu
            INNER JOIN passage_anchors pa ON pa.id = tu.passageAnchorId
            WHERE tu.resourceReleaseId = ?
            ORDER BY tu.sequence ASC
            """.trimIndent(),
            arrayOf(releaseId)
        )
        cursor.use {
            var expectedSequence = 0
            while (it.moveToNext()) {
                val sequence = it.getInt(0)
                val stableUnitKey = it.getString(1)
                val text = it.getString(2)
                val passageStableKey = it.getString(3)
                val unitType = it.getString(4)
                val editionId = it.getString(5)
                val referenceSchemeId = it.getString(6)
                val bookKey = it.getString(7)
                val bookOrder = it.getInt(8)
                val chapter = it.getString(9).toIntOrNull() ?: return null
                val verse = it.getString(10).toIntOrNull() ?: return null
                if (sequence != expectedSequence || unitType != "verse") return null
                if (editionId != EDITION_ID || referenceSchemeId != SCHEME_ID) return null
                val expectedBookOrder = bookKeys.indexOf(bookKey)
                if (expectedBookOrder < 0 || bookOrder != expectedBookOrder) return null
                if (chapter <= 0 || verse <= 0) return null
                val expectedPassageKey =
                    "$EDITION_ID:$SCHEME_ID:$bookKey:$chapter:$verse"
                if (passageStableKey != expectedPassageKey) return null
                if (stableUnitKey != "$releaseId:$passageStableKey") return null
                updateDigestField(digest, passageStableKey)
                updateDigestField(digest, text)
                expectedSequence++
            }
            if (expectedSequence != EXPECTED_KJV_VERSES) return null
        }
        return digest.digest().toHex()
    }

    private fun updateDigestField(digest: MessageDigest, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        digest.update(
            byteArrayOf(
                (bytes.size ushr 24).toByte(),
                (bytes.size ushr 16).toByte(),
                (bytes.size ushr 8).toByte(),
                bytes.size.toByte()
            )
        )
        digest.update(bytes)
    }

    private fun sha256Text(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .toHex()

    private fun sha256Asset(context: Context, name: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        context.assets.open(name).use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }

    private fun normalize(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    private val shortNames = listOf(
        "Gen","Ex","Lev","Num","Deut","Josh","Judg","Ruth","1 Sam","2 Sam","1 Kgs","2 Kgs",
        "1 Chr","2 Chr","Ezra","Neh","Esth","Job","Ps","Prov","Eccl","Song","Isa","Jer",
        "Lam","Ezek","Dan","Hos","Joel","Amos","Obad","Jonah","Mic","Nah","Hab","Zeph",
        "Hag","Zech","Mal","Matt","Mark","Luke","John","Acts","Rom","1 Cor","2 Cor","Gal",
        "Eph","Phil","Col","1 Thess","2 Thess","1 Tim","2 Tim","Titus","Philem","Heb","Jas",
        "1 Pet","2 Pet","1 John","2 John","3 John","Jude","Rev"
    )
}
