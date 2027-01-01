package com.johndev.verset.ui.navigation

import android.view.Choreographer
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import java.util.concurrent.ConcurrentLinkedQueue
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.johndev.verset.VersetApp
import com.johndev.verset.data.AppDatabase
import com.johndev.verset.data.BibleLoadState
import com.johndev.verset.data.CrossReferenceLoadState
import com.johndev.verset.data.CrossReferenceLoader
import com.johndev.verset.data.CrossReferencePackPhase
import com.johndev.verset.data.Prefs
import com.johndev.verset.data.StudyBackupManager
import com.johndev.verset.repository.BibleRepository
import com.johndev.verset.repository.StudyRepository
import com.johndev.verset.ui.theme.VersetTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationGraphStressTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun allTabsAndSecondaryRoutesSurviveRepeatedSwitching() {
        fun await(timeoutMs: Long, block: suspend () -> Unit) {
            runBlocking { withTimeout(timeoutMs) { block() } }
        }
        fun <T> awaitValue(timeoutMs: Long = 30_000, block: suspend () -> T): T =
            runBlocking { withTimeout(timeoutMs) { block() } }

        // Navigation changes the back stack before the NavigationBar semantics
        // necessarily publish the matching selected state. Wait for that state
        // explicitly instead of treating an idle Compose frame as synchronization.
        fun assertTabSelected(route: String) {
            composeRule.waitUntil(5_000) {
                runCatching {
                    composeRule.onNodeWithTag("navigation-tab-$route").assertIsSelected()
                }.isSuccess
            }
        }

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as VersetApp
        await(180_000) {
            BibleLoadState.isLoading.first { isLoading -> !isLoading }
        }
        assertEquals("Bundled Scripture must be available for navigation testing", null, BibleLoadState.errorMessage.value)

        // Wait for startup's optional-pack check before forcing each state.
        await(180_000) {
            CrossReferenceLoadState.status.first { status -> status.hasResolved }
        }
        val resourceId = "org.verseweb.crossreferences.kjv"
        val expectedReleaseId = "$resourceId@1235f5c2"
        val previousPackStatus = CrossReferenceLoadState.status.value
        val studyDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        var frameMetricsListener: Window.OnFrameMetricsAvailableListener? = null
        val activeFrameDrivers = mutableListOf<Choreographer.FrameCallback>()
        try {
            // Start from a genuinely absent optional graph while preserving the
            // bundled Bible database. This verifies that core navigation does not
            // depend on cross-reference availability.
            if (awaitValue { app.db.resourceDao().activeRelease(resourceId) } != null) {
                await(30_000) { CrossReferenceLoader.remove(context, app.db) }
            }
            assertEquals(null, awaitValue { app.db.resourceDao().activeRelease(resourceId) })
            CrossReferenceLoadState.available(
                "Navigation test: optional cross-reference pack is absent.",
                hasResolved = true
            )

            val repository = BibleRepository(app.db)
            // Reproduce the former cross-section key collision: Genesis appears
            // both in Recently Read and in the Old Testament list. Seed once before
            // composition, then again after Explore has subscribed to the Room flow;
            // this makes the UI regression fixture exercise an actual invalidation.
            runBlocking {
                repository.recordChapterView(bookIndex = 0, book = "Genesis", chapter = 1)
            }
            await(5_000) {
                repository.historyFlow().first { history ->
                    history.any { it.bookIndex == 0 && it.book == "Genesis" && it.chapter == 1 }
                }
            }
            val studyRepository = StudyRepository(studyDatabase)
            val prefs = Prefs(context)
            val restorationTester = StateRestorationTester(composeRule)
            restorationTester.setContent {
                VersetTheme {
                    VersetNavGraph(
                        repository = repository,
                        studyRepository = studyRepository,
                        prefs = prefs,
                        backupManager = StudyBackupManager(studyDatabase),
                        onDarkModeChange = { _, _ -> }
                    )
                }
            }
            composeRule.waitForIdle()
            fun exerciseNavigationCycle() {
                composeRule.onNodeWithTag("navigation-tab-explore").performClick()
                composeRule.waitForIdle()
                assertTabSelected("explore")
                // Explore is now composed and its historyFlow collector is active.
                // Insert a fresh event after subscription, then wait for Room's
                // observable query to emit before inspecting the lazy-list content.
                runBlocking {
                    repository.recordChapterView(bookIndex = 0, book = "Genesis", chapter = 1)
                }
                await(5_000) {
                    repository.historyFlow().first { history ->
                        history.any { it.bookIndex == 0 && it.book == "Genesis" && it.chapter == 1 }
                    }
                }
                composeRule.waitForIdle()
                // The optional-pack card and Verse of the Day precede history.
                // Scroll the lazy list to the history section before asserting its row.
                composeRule.onNodeWithTag("explore-lazy-list").performScrollToNode(hasText("Recently Read"))
                composeRule.onNodeWithText("Recently Read").assertExists()
                composeRule.onNodeWithTag("explore-lazy-list").performScrollToNode(hasText("Genesis 1"))
                composeRule.onNodeWithText("Genesis 1").assertExists()

                composeRule.onNodeWithTag("navigation-tab-reader").performClick()
                composeRule.waitForIdle()
                assertTabSelected("reader")

                composeRule.onNodeWithTag("navigation-tab-library").performClick()
                composeRule.waitForIdle()
                assertTabSelected("library")

                composeRule.onNodeWithTag("navigation-tab-my_study").performClick()
                composeRule.waitForIdle()
                assertTabSelected("my_study")

                composeRule.onNodeWithContentDescription("Search Scripture").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithContentDescription("Back").performClick()
                composeRule.waitForIdle()
                assertTabSelected("my_study")

                composeRule.onNodeWithContentDescription("Settings").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithContentDescription("Back").performClick()
                composeRule.waitForIdle()
                assertTabSelected("my_study")
            }

            // Exercise the same routes with the pack absent, with a failed status,
            // and with the unresolved state left by an interrupted verification.
            exerciseNavigationCycle()
            // Recreate the Compose saved-state owner while the navigation graph
            // is on a secondary tab. This exercises NavController and saveable
            // destination state restoration independently of ActivityScenario.
            restorationTester.emulateSavedInstanceStateRestore()
            composeRule.waitForIdle()
            assertTabSelected("my_study")
            Log.i(
                "NavigationGraphStressTest",
                "Navigation graph restored its selected destination after saved-state recreation."
            )
            CrossReferenceLoadState.failed("Simulated verification failure for navigation coverage.")
            exerciseNavigationCycle()
            CrossReferenceLoadState.available(
                "Simulated interrupted verification for navigation coverage.",
                hasResolved = false
            )
            exerciseNavigationCycle()

            val activeRelease = awaitValue { app.db.resourceDao().activeRelease(resourceId) }
            if (activeRelease?.releaseId != expectedReleaseId || !activeRelease.isVerified) {
                val fixture = File(context.cacheDir, "crossreferences-navigation-fixture.tsv")
                try {
                    InstrumentationRegistry.getInstrumentation().context.assets
                        .open("kjv_crossreferences.tsv").use { input ->
                            fixture.outputStream().buffered().use { output -> input.copyTo(output) }
                        }
                    await(180_000) { CrossReferenceLoader.installFromFile(context, app.db, fixture) }
                } finally {
                    fixture.delete()
                }
            }
            assertEquals(expectedReleaseId, awaitValue { app.db.resourceDao().activeRelease(resourceId)?.releaseId })

            // Retain the original IN-subquery and explicit join as baselines. The
            // primary-key candidate is now the production verifier query; the
            // benchmark below checks exact row and digest parity for all strategies.
            val edgeQueryPlans = listOf(
                "baseline-IN-subquery" to """
                    SELECT relationshipId, sourceNodeKey, targetNodeKey,
                           relationshipType, directionality, provenanceRecordId
                    FROM relationship_edges
                    WHERE sourceNodeKey IN (
                        SELECT nodeKey FROM resource_nodes WHERE resourceReleaseId = ?
                    )
                    ORDER BY relationshipId
                """.trimIndent(),
                "candidate-source-join" to """
                    SELECT e.relationshipId, e.sourceNodeKey, e.targetNodeKey,
                           e.relationshipType, e.directionality, e.provenanceRecordId
                    FROM relationship_edges AS e
                    INNER JOIN resource_nodes AS n ON n.nodeKey = e.sourceNodeKey
                    WHERE n.resourceReleaseId = ?
                    ORDER BY e.relationshipId
                """.trimIndent(),
                "candidate-primary-key-scan" to """
                    SELECT e.relationshipId, e.sourceNodeKey, e.targetNodeKey,
                           e.relationshipType, e.directionality, e.provenanceRecordId
                    FROM relationship_edges AS e INDEXED BY sqlite_autoindex_relationship_edges_1
                    WHERE EXISTS (
                        SELECT 1 FROM resource_nodes AS n
                        WHERE n.nodeKey = e.sourceNodeKey AND n.resourceReleaseId = ?
                    )
                    ORDER BY e.relationshipId
                """.trimIndent()
            )
            for ((label, sql) in edgeQueryPlans) {
                app.db.openHelper.readableDatabase
                    .query("EXPLAIN QUERY PLAN $sql", arrayOf(expectedReleaseId))
                    .use { cursor ->
                        while (cursor.moveToNext()) {
                            Log.i(
                                "NavigationGraphStressTest",
                                "Edge query plan ($label): ${cursor.getString(3)}"
                            )
                        }
                    }
            }

            // Benchmark equivalent edge scans against the same persisted graph.
            // Hash every selected column in canonical relationshipId order; accept
            // timing only when row count and content digest are identical.
            // Reversing order in round two reduces, but cannot eliminate, cache bias.
            val edgeBenchmarkQueries = edgeQueryPlans.associate { it.first to it.second }
            data class EdgeBenchmarkResult(val rowCount: Int, val digest: String, val elapsedMs: Long)
            fun benchmarkEdgeQuery(label: String, sql: String): EdgeBenchmarkResult {
                val digest = java.security.MessageDigest.getInstance("SHA-256")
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
                var rowCount = 0
                val startedAt = SystemClock.elapsedRealtime()
                app.db.openHelper.readableDatabase.query(sql, arrayOf(expectedReleaseId)).use { cursor ->
                    while (cursor.moveToNext()) {
                        add("EDGE")
                        for (column in 0 until cursor.columnCount) add(cursor.getString(column))
                        rowCount++
                    }
                }
                val elapsedMs = SystemClock.elapsedRealtime() - startedAt
                val result = EdgeBenchmarkResult(
                    rowCount = rowCount,
                    digest = digest.digest().joinToString("") { byte -> "%02x".format(byte) },
                    elapsedMs = elapsedMs
                )
                Log.i(
                    "NavigationGraphStressTest",
                    "Edge query benchmark ($label): rows=$rowCount, elapsedMs=$elapsedMs, sha256=" + result.digest + "."
                )
                return result
            }
            var expectedEdgeResult: EdgeBenchmarkResult? = null
            val benchmarkOrders = listOf(
                listOf("baseline-IN-subquery", "candidate-primary-key-scan", "candidate-source-join"),
                listOf("candidate-source-join", "candidate-primary-key-scan", "baseline-IN-subquery")
            )
            for ((round, order) in benchmarkOrders.withIndex()) {
                for (label in order) {
                    val result = benchmarkEdgeQuery(label, edgeBenchmarkQueries.getValue(label))
                    if (expectedEdgeResult == null) {
                        expectedEdgeResult = result
                    } else {
                        assertEquals("Every edge query must return the same number of rows", expectedEdgeResult!!.rowCount, result.rowCount)
                        assertEquals("Every edge query must preserve exact canonical edge content and order", expectedEdgeResult!!.digest, result.digest)
                    }
                }
                Log.i("NavigationGraphStressTest", "Completed equivalent edge-query benchmark round " + (round + 1) + ".")
            }

            // Re-run the actual full persisted-content and provenance verification
            // while Compose navigation is exercised. This closes the old test gap:
            // the previous stress test explicitly suppressed the expensive scan.
            CrossReferenceLoadState.available(
                "Navigation stress test is starting a full graph verification.",
                hasResolved = false
            )
            CrossReferenceLoader.refreshInBackground(context, app.db)
            await(5_000) {
                CrossReferenceLoadState.status.first { status ->
                    status.phase == CrossReferencePackPhase.VERIFYING
                }
            }
            val verificationStartedAt = SystemClock.elapsedRealtime()
            fun logMemorySample(label: String) {
                val runtime = Runtime.getRuntime()
                val memoryInfo = Debug.MemoryInfo()
                Debug.getMemoryInfo(memoryInfo)
                val javaHeapUsedBytes = runtime.totalMemory() - runtime.freeMemory()
                Log.i(
                    "NavigationGraphStressTest",
                    "Memory sample ($label): processPss=${memoryInfo.totalPss}KiB, " +
                        "javaHeapUsed=${javaHeapUsedBytes}B, " +
                        "javaHeapCommitted=${runtime.totalMemory()}B, " +
                        "nativeHeapAllocated=${Debug.getNativeHeapAllocatedSize()}B."
                )
            }
            logMemorySample("verification start")
            // FrameMetrics timestamps use the System.nanoTime() time base.
            // Keep window boundaries in that same clock domain; elapsedRealtimeNanos()
            // is a different clock and can misclassify frames after device sleep.
            data class FrameSample(val intendedVsyncNs: Long, val durationNs: Long)
            val frameSamples = ConcurrentLinkedQueue<FrameSample>()
            frameMetricsListener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
                frameSamples.add(
                    FrameSample(
                        intendedVsyncNs = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP),
                        durationNs = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
                    )
                )
            }
            val frameMetricsHandler = Handler(Looper.getMainLooper())
            composeRule.activity.window.addOnFrameMetricsAvailableListener(
                requireNotNull(frameMetricsListener),
                frameMetricsHandler
            )
            fun logFrameMetrics(label: String, startedAtNs: Long, finishedAtNs: Long) {
                val durations = frameSamples.asSequence()
                    .filter { it.intendedVsyncNs in startedAtNs..finishedAtNs && it.durationNs > 0L }
                    .map { it.durationNs }
                    .sorted()
                    .toList()
                if (durations.isEmpty()) {
                    Log.w("NavigationGraphStressTest", "Frame metrics ($label): no callbacks collected.")
                    return
                }
                val p50Ms = durations[durations.size / 2] / 1_000_000.0
                val p95Ms = durations[(durations.size * 95 + 99) / 100 - 1] / 1_000_000.0
                val maxMs = durations.last() / 1_000_000.0
                val over16Ms = durations.count { it > 16_666_667L }
                val over32Ms = durations.count { it > 32_000_000L }
                Log.i(
                    "NavigationGraphStressTest",
                    "Frame metrics ($label): frames=${durations.size}, " +
                        "p50=${"%.2f".format(java.util.Locale.US, p50Ms)}ms, " +
                        "p95=${"%.2f".format(java.util.Locale.US, p95Ms)}ms, " +
                        "max=${"%.2f".format(java.util.Locale.US, maxMs)}ms, " +
                        "over16.67ms=$over16Ms, over32ms=$over32Ms."
                )
            }
            fun startFrameDriver(): Choreographer.FrameCallback {
                lateinit var callback: Choreographer.FrameCallback
                composeRule.runOnUiThread {
                    val choreographer = Choreographer.getInstance()
                    callback = object : Choreographer.FrameCallback {
                        override fun doFrame(frameTimeNanos: Long) {
                            composeRule.activity.window.decorView.invalidate()
                            choreographer.postFrameCallback(this)
                        }
                    }
                    choreographer.postFrameCallback(callback)
                }
                activeFrameDrivers += callback
                return callback
            }
            fun stopFrameDriver(callback: Choreographer.FrameCallback) {
                composeRule.runOnUiThread {
                    Choreographer.getInstance().removeFrameCallback(callback)
                }
                activeFrameDrivers.remove(callback)
                composeRule.waitForIdle()
            }
            fun captureFrameDriverBaseline(label: String) {
                val callback = startFrameDriver()
                val startedAtNs = System.nanoTime()
                SystemClock.sleep(2_000L)
                // Stop the driver before synchronizing the Compose test idler. This
                // keeps the synthetic baseline from perturbing navigation itself.
                stopFrameDriver(callback)
                logFrameMetrics(label, startedAtNs, System.nanoTime())
            }
            val navigationCycleTimingsMs = ArrayList<Long>(24)
            // An idle window has no frames to measure. Capture a short, controlled
            // redraw baseline, then measure navigation's naturally rendered frames
            // with no synthetic invalidation running in the background.
            captureFrameDriverBaseline(
                "2-second forced-redraw baseline during graph verification (no navigation)"
            )
            val verificationNavigationStartedAtNs = System.nanoTime()
            repeat(24) { cycle ->
                val cycleStartedAt = SystemClock.elapsedRealtime()
                exerciseNavigationCycle()
                assertEquals(
                    "The full graph scan must remain active throughout navigation cycle ${cycle + 1}",
                    CrossReferencePackPhase.VERIFYING,
                    CrossReferenceLoadState.status.value.phase
                )
                navigationCycleTimingsMs += SystemClock.elapsedRealtime() - cycleStartedAt
                if ((cycle + 1) % 6 == 0) {
                    logMemorySample("after ${cycle + 1} cycles")
                }
            }
            val navigationElapsedMs = SystemClock.elapsedRealtime() - verificationStartedAt
            val sortedCycleTimingsMs = navigationCycleTimingsMs.sorted()
            val medianCycleMs = (
                sortedCycleTimingsMs[sortedCycleTimingsMs.size / 2 - 1] +
                    sortedCycleTimingsMs[sortedCycleTimingsMs.size / 2]
                ) / 2
            val p95CycleMs = sortedCycleTimingsMs[
                (sortedCycleTimingsMs.size * 95 + 99) / 100 - 1
            ]
            val maxCycleMs = sortedCycleTimingsMs.last()
            Log.i(
                "NavigationGraphStressTest",
                "Cycle timing across 24 cycles: median=${medianCycleMs}ms, p95=${p95CycleMs}ms, max=${maxCycleMs}ms."
            )
            assertEquals(
                "Verification should remain active after the route stress sequence",
                CrossReferencePackPhase.VERIFYING,
                CrossReferenceLoadState.status.value.phase
            )
            Log.i(
                "NavigationGraphStressTest",
                "Completed 24 tab/secondary-route cycles in ${navigationElapsedMs}ms while full graph verification remained active."
            )
            composeRule.waitForIdle()
            logFrameMetrics(
                "24 navigation cycles during full graph verification",
                verificationNavigationStartedAtNs,
                System.nanoTime()
            )
            await(180_000) {
                CrossReferenceLoadState.status.first { status -> status.hasResolved }
            }
            assertEquals(
                "The concurrent full graph verification must complete successfully",
                CrossReferencePackPhase.INSTALLED,
                CrossReferenceLoadState.status.value.phase
            )
            // Compare navigation allocations after the expensive verifier has stopped.
            // This separates transient verification pressure from allocations retained
            // by repeated Compose route creation and disposal.
            logMemorySample("verification complete")
            // Repeat the controlled frame-driver baseline after verification,
            // then compare it with navigation under the same rendering stimulus.
            captureFrameDriverBaseline(
                "2-second forced-redraw baseline after graph verification (no navigation)"
            )
            val postVerificationStartedAt = SystemClock.elapsedRealtime()
            val postVerificationNavigationStartedAtNs = System.nanoTime()
            repeat(24) { cycle ->
                exerciseNavigationCycle()
                assertEquals(
                    "Navigation must remain stable after verification cycle ${cycle + 1}",
                    CrossReferencePackPhase.INSTALLED,
                    CrossReferenceLoadState.status.value.phase
                )
                if ((cycle + 1) % 6 == 0) {
                    logMemorySample("post-verification after ${cycle + 1} cycles")
                }
            }
            Log.i(
                "NavigationGraphStressTest",
                "Completed 24 additional tab/secondary-route cycles after verification in " +
                    "${SystemClock.elapsedRealtime() - postVerificationStartedAt}ms."
            )
            composeRule.waitForIdle()
            logFrameMetrics(
                "24 navigation cycles after graph verification",
                postVerificationNavigationStartedAtNs,
                System.nanoTime()
            )
            composeRule.activity.window.removeOnFrameMetricsAvailableListener(requireNotNull(frameMetricsListener))
            frameMetricsListener = null
        } finally {
            if (activeFrameDrivers.isNotEmpty()) {
                composeRule.runOnUiThread {
                    activeFrameDrivers.forEach(Choreographer.getInstance()::removeFrameCallback)
                }
                activeFrameDrivers.clear()
            }
            frameMetricsListener?.let { listener ->
                composeRule.activity.window.removeOnFrameMetricsAvailableListener(listener)
            }
            when (previousPackStatus.phase) {
                CrossReferencePackPhase.INSTALLED ->
                    CrossReferenceLoadState.installed(previousPackStatus.totalRows)
                CrossReferencePackPhase.FAILED ->
                    CrossReferenceLoadState.failed(previousPackStatus.message ?: "Previous verification failed.")
                else ->
                    CrossReferenceLoadState.available(
                        previousPackStatus.message,
                        hasResolved = previousPackStatus.hasResolved
                    )
            }
            studyDatabase.close()
            }
    }
}
