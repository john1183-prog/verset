package com.johndev.verset.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkRemove
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.johndev.verset.VersetApp
import com.johndev.verset.data.BookMeta
import com.johndev.verset.data.BibleLoadState
import com.johndev.verset.data.CrossReferenceLoadState
import com.johndev.verset.data.CrossReferenceLoader
import com.johndev.verset.data.CrossReferencePackPhase
import com.johndev.verset.data.ExploreCrossReferenceView
import com.johndev.verset.data.ExploreCrossReferenceCursor
import com.johndev.verset.data.CollectionItemView
import com.johndev.verset.data.ReadingHistoryEntry
import com.johndev.verset.repository.BibleRepository
import com.johndev.verset.repository.StudyRepository
import com.johndev.verset.repository.StudyTargetInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

@Composable
internal fun CrossReferenceNavigationActions(
    sourceBookIndex: Int,
    sourceChapter: Int,
    sourceVerse: Int,
    targetBookIndex: Int,
    targetChapter: Int,
    targetVerse: Int,
    onOpenPassage: (bookIndex: Int, chapter: Int, verse: Int?) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        TextButton(
            onClick = { onOpenPassage(sourceBookIndex, sourceChapter, sourceVerse) },
            modifier = Modifier.align(Alignment.Start)
        ) { Text("Open source passage") }
        TextButton(
            onClick = { onOpenPassage(targetBookIndex, targetChapter, targetVerse) },
            modifier = Modifier.align(Alignment.End)
        ) { Text("Open linked passage") }
    }
}

private fun localCalendarDayKey(): Long =
    Calendar.getInstance().let { calendar ->
        calendar.get(Calendar.YEAR) * 1_000L + calendar.get(Calendar.DAY_OF_YEAR)
    }

@Composable
fun ExploreScreen(
    repository: BibleRepository,
    books: List<BookMeta>,
    onOpenPassage: (bookIndex: Int, chapter: Int, verse: Int?) -> Unit
) {
    val tags by repository.tagsFlow().collectAsState(initial = emptyList())
    val history by repository.historyFlow().collectAsState(initial = emptyList())
    var shuffleSeed by rememberSaveable { mutableStateOf(0) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var confirmRemoveCrossReference by remember { mutableStateOf(false) }
    var clearHistoryError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val app = context.applicationContext as? VersetApp
    val crossReferenceStatus by CrossReferenceLoadState.status.collectAsState()
    val bibleLoading by BibleLoadState.isLoading.collectAsState()
    val bibleError by BibleLoadState.errorMessage.collectAsState()
    val uriHandler = LocalUriHandler.current
    // Retain only the visible page. Cursor history is compact and lets the
    // user move backward without keeping hundreds of thousands of rows in RAM.
    var crossReferenceRows by remember { mutableStateOf<List<ExploreCrossReferenceView>>(emptyList()) }
    // Append cursor checkpoints in amortized O(1) time. Rebuilding the
    // complete history list on every page made a long Explore session O(pages²).
    val crossReferencePageStarts = remember {
        mutableStateListOf<ExploreCrossReferenceCursor?>(null)
    }
    var crossReferencePageIndex by remember { mutableStateOf(0) }
    var crossReferenceHasMore by remember { mutableStateOf(false) }
    var crossReferenceLoading by remember { mutableStateOf(false) }
    var crossReferenceError by remember { mutableStateOf<String?>(null) }

    // The optional graph can occupy hundreds of megabytes after installation.
    // Verify it only when the user enters Explore, never during ordinary app startup.
    // The process-wide status prevents repeating the expensive digest check on
    // every recomposition or return to this screen.
    LaunchedEffect(app) {
        if (
            app != null &&
            crossReferenceStatus.phase == CrossReferencePackPhase.AVAILABLE &&
            !crossReferenceStatus.hasResolved
        ) {
            try {
                CrossReferenceLoader.refresh(context.applicationContext, app.db)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // refresh() publishes a recoverable FAILED state for the resource card.
            }
        }
    }

    fun loadCrossReferencePage(
        cursor: ExploreCrossReferenceCursor?,
        targetPageIndex: Int,
        resetHistory: Boolean = false
    ) {
        if (crossReferenceLoading) return
        scope.launch {
            crossReferenceLoading = true
            crossReferenceError = null
            try {
                val page = repository.exploreCrossReferencePage(limit = 51, after = cursor)
                crossReferenceRows = page.take(50)
                crossReferenceHasMore = page.size > 50
                if (resetHistory) {
                    crossReferencePageStarts.clear()
                    crossReferencePageStarts.add(null)
                    crossReferencePageIndex = 0
                } else {
                    if (targetPageIndex > crossReferencePageIndex) {
                        while (crossReferencePageStarts.size > targetPageIndex) {
                            crossReferencePageStarts.removeAt(crossReferencePageStarts.lastIndex)
                        }
                        crossReferencePageStarts.add(cursor)
                    }
                    crossReferencePageIndex = targetPageIndex
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                crossReferenceError = failure.message ?: "Could not load cross-references."
            } finally {
                crossReferenceLoading = false
            }
        }
    }

    fun cursorAfter(row: ExploreCrossReferenceView) = ExploreCrossReferenceCursor(
        sourceBookIndex = row.sourceBookIndex,
        sourceChapter = row.sourceChapter,
        sourceVerse = row.sourceVerse,
        sourceRecordKey = row.sourceRecordKey,
        targetSortKey = row.targetSortKey,
        relationshipId = row.relationshipId
    )

    LaunchedEffect(crossReferenceStatus.phase) {
        if (crossReferenceStatus.phase == CrossReferencePackPhase.INSTALLED) {
            loadCrossReferencePage(cursor = null, targetPageIndex = 0, resetHistory = true)
        } else {
            crossReferenceRows = emptyList()
            crossReferencePageStarts.clear()
            crossReferencePageStarts.add(null)
            crossReferencePageIndex = 0
            crossReferenceHasMore = false
        }
    }

    // Keep the daily selection aligned with the device's local calendar day.
    // A one-shot delay avoids polling or an always-running rendering loop.
    var todayKey by remember { mutableStateOf(localCalendarDayKey()) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = Calendar.getInstance()
            val nextLocalMidnight = (now.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            delay((nextLocalMidnight.timeInMillis - System.currentTimeMillis()).coerceAtLeast(1L))
            todayKey = localCalendarDayKey()
        }
    }
    val selectionSeed = if (shuffleSeed == 0) todayKey else todayKey * 1_000L + shuffleSeed
    val dailySelectionFlow = remember(repository, selectionSeed) {
        repository.dailyVerseEntryFlow(selectionSeed)
    }
    val dailySelection by dailySelectionFlow.collectAsState(initial = null)
    val picked = dailySelection?.entry
    val pickedTagName = picked?.let { entry -> tags.firstOrNull { it.id == entry.tagId }?.name }
    // Navigation must resolve from the stable descriptive snapshot, never
    // reconstruct a book index from the retired numeric verse-ID convention.
    val pickedBookIndex = picked?.let { entry ->
        books.firstOrNull { it.name.equals(entry.book, ignoreCase = true) }?.bookIndex
    }
    val oldTestamentBooks = remember(books) { books.filter { it.testament == "OT" } }
    val newTestamentBooks = remember(books) { books.filter { it.testament == "NT" } }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp)
    ) {
        item {
            Text(
                "Browse the canon. Open a verse in Read and choose Explore cross-references to follow source-backed links.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp, bottom = 12.dp)
            )
        }

        item {
            Card(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "KJV cross-reference pack",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        "Optional 4.9 MB download. The installed database occupied about 258 MiB in CI measurements; actual storage use varies by device. Includes 63,676 source phrase records and 305,891 directed links, available offline after installation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp, bottom = 10.dp)
                    )
                    if (bibleLoading) {
                        Text(
                            "Preparing the bundled KJV. Installation becomes available when Scripture loading finishes.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else if (bibleError != null) {
                        Text(
                            "The bundled KJV could not be loaded. Cross-references cannot be installed until Scripture loading is repaired.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else when (crossReferenceStatus.phase) {
                        CrossReferencePackPhase.AVAILABLE -> Text(
                            crossReferenceStatus.message ?: "Available to download. Internet is required only for installation.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        CrossReferencePackPhase.DOWNLOADING -> Text(
                            "Downloading and checking the pinned source payload…",
                            style = MaterialTheme.typography.bodySmall
                        )
                        CrossReferencePackPhase.VERIFYING -> Text(
                            crossReferenceStatus.message
                                ?: "Verifying resource checksums and stored content…",
                            style = MaterialTheme.typography.bodySmall
                        )
                        CrossReferencePackPhase.INSTALLING -> Text(
                            "Installing ${crossReferenceStatus.processedRows} of ${crossReferenceStatus.totalRows} source records…",
                            style = MaterialTheme.typography.bodySmall
                        )
                        CrossReferencePackPhase.REMOVING -> Text(
                            "Removing the installed offline pack…",
                            style = MaterialTheme.typography.bodySmall
                        )
                        CrossReferencePackPhase.INSTALLED -> Text(
                            "Installed and integrity-checked. Cross-references are now available offline.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        CrossReferencePackPhase.FAILED -> Text(
                            crossReferenceStatus.message ?: "Installation failed. Scripture reading is unaffected.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (crossReferenceStatus.isBusy) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                        )
                    }
                    if (crossReferenceStatus.phase != CrossReferencePackPhase.INSTALLED) {
                        Button(
                            onClick = {
                                app?.let { application ->
                                    CrossReferenceLoader.installInBackground(context, application.db)
                                }
                            },
                            enabled = app != null && !crossReferenceStatus.isBusy && !bibleLoading && bibleError == null,
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                        ) {
                            Text(
                                if (crossReferenceStatus.phase == CrossReferencePackPhase.FAILED) {
                                    "Retry installation"
                                } else {
                                    "Install offline pack"
                                }
                            )
                        }
                    }
                    if (crossReferenceStatus.phase == CrossReferencePackPhase.INSTALLED) {
                        OutlinedButton(
                            onClick = { confirmRemoveCrossReference = true },
                            enabled = !crossReferenceStatus.isBusy,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        ) {
                            Text("Remove offline pack")
                        }
                    }
                    TextButton(
                        onClick = {
                            uriHandler.openUri(
                                "https://github.com/CrossReferences-org/bible-cross-references"
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Source dataset · CC BY 4.0")
                    }
                }
            }
        }

        if (crossReferenceStatus.phase == CrossReferencePackPhase.INSTALLED) {
            item {
                Text(
                    "Explore verified connections",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(top = 18.dp, bottom = 6.dp)
                )
                Text(
                    "Browse source-authored cross-reference links in canonical Scripture order. Each entry keeps its dataset and derivation details visible.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }
            items(crossReferenceRows, key = { it.relationshipId }) { link ->
                val sourceLineNumber = link.sourceRecordKey.removePrefix("tsv-line:").toIntOrNull()
                Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            "${books.getOrNull(link.sourceBookIndex)?.name ?: "Unknown book"} ${link.sourceChapter}:${link.sourceVerse}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            link.sourcePhrase,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                        Text(
                            "Linked passage: ${books.getOrNull(link.targetBookIndex)?.name ?: link.targetReference} ${link.targetChapter}:${link.targetVerse}",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 5.dp)
                        )
                        Text(
                            "Dataset: ${link.sourceName} · ${link.licenseId ?: "Licence not stated"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 7.dp)
                        )
                        Text(
                            "Source revision: ${link.sourceRevision ?: "Not recorded"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Source record: ${link.sourceRecordKey}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = {
                                val lineAnchor = sourceLineNumber?.let { "#L$it" }.orEmpty()
                                uriHandler.openUri(link.sourceRecordLocator + lineAnchor)
                            }
                        ) {
                            Text(sourceLineNumber?.let { "View exact source record · line $it" } ?: "View source file")
                        }
                        link.derivationMethod?.let {
                            Text(
                                "Derivation: $it",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        link.limitations?.let {
                            Text(
                                "Limitation: $it",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        CrossReferenceNavigationActions(
                            sourceBookIndex = link.sourceBookIndex,
                            sourceChapter = link.sourceChapter,
                            sourceVerse = link.sourceVerse,
                            targetBookIndex = link.targetBookIndex,
                            targetChapter = link.targetChapter,
                            targetVerse = link.targetVerse,
                            onOpenPassage = onOpenPassage
                        )
                    }
                }
            }
            if (crossReferenceRows.isEmpty() && !crossReferenceLoading && crossReferenceError == null) {
                item {
                    Text(
                        "No verified cross-reference links are available in this installed pack.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            crossReferenceError?.let { message ->
                item {
                    Text(message, color = MaterialTheme.colorScheme.error)
                    TextButton(
                        onClick = {
                            loadCrossReferencePage(
                                cursor = crossReferencePageStarts.getOrNull(crossReferencePageIndex),
                                targetPageIndex = crossReferencePageIndex
                            )
                        }
                    ) { Text("Retry") }
                }
            }
            if (crossReferenceLoading) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp)) }
            } else if (crossReferencePageIndex > 0 || crossReferenceHasMore) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (crossReferencePageIndex > 0) {
                            OutlinedButton(
                                onClick = {
                                    val previousIndex = crossReferencePageIndex - 1
                                    loadCrossReferencePage(
                                        cursor = crossReferencePageStarts[previousIndex],
                                        targetPageIndex = previousIndex
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Previous") }
                        }
                        Text(
                            "Page ${crossReferencePageIndex + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (crossReferenceHasMore) {
                            OutlinedButton(
                                onClick = {
                                    val last = crossReferenceRows.lastOrNull()
                                    if (last != null) {
                                        loadCrossReferencePage(
                                            cursor = cursorAfter(last),
                                            targetPageIndex = crossReferencePageIndex + 1
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Next") }
                        }
                    }
                }
            }
        }

        item {
            Text(
                "Verse of the Day",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
        item {
            if (dailySelection == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (picked == null) {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        "No complete tagged Scripture passages yet. Tag a verse in Read and it will appear here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            } else {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp)) {
                        pickedTagName?.let { tagName ->
                            Text(
                                tagName.uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Spacer(Modifier.size(6.dp))
                        }
                        Text(
                            picked.verseText,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                            )
                        )
                        Spacer(Modifier.size(10.dp))
                        Text(
                            "— ${picked.book} ${picked.chapter}:${picked.verse}",
                            style = MaterialTheme.typography.labelLarge
                        )
                        if (picked.note.isNotBlank()) {
                            Spacer(Modifier.size(10.dp))
                            HorizontalDivider()
                            Spacer(Modifier.size(10.dp))
                            Text(picked.note, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        if (picked != null) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        enabled = pickedBookIndex != null,
                        onClick = {
                            pickedBookIndex?.let { onOpenPassage(it, picked.chapter, picked.verse) }
                        }
                    ) {
                        Icon(Icons.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Read in context")
                    }
                    OutlinedButton(onClick = { shuffleSeed++ }) {
                        Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Shuffle")
                    }
                }
            }
        }

        if (history.isNotEmpty()) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Recently Read", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = {
                        clearHistoryError = null
                        confirmClearHistory = true
                    }) { Text("Clear") }
                }
            }
            items(history, key = { it.bookIndex }) { entry ->
                HistoryRow(entry) {
                    onOpenPassage(entry.bookIndex, entry.chapter, null)
                }
            }
        }

        item {
            Text(
                "OLD TESTAMENT",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.padding(top = 18.dp, bottom = 8.dp)
            )
        }
        items(oldTestamentBooks, key = { it.bookIndex }) { book ->
            BookListItem(book) { onOpenPassage(it, 1, null) }
        }
        item {
            Text(
                "NEW TESTAMENT",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.padding(top = 18.dp, bottom = 8.dp)
            )
        }
        items(newTestamentBooks, key = { it.bookIndex }) { book ->
            BookListItem(book) { onOpenPassage(it, 1, null) }
        }
    }

    if (confirmClearHistory) {
        AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text("Clear reading history?") },
            text = {
                Column {
                    Text("This only clears Recently Read history. Your tags, notes, bookmarks, highlights, collections and study sessions are not affected.")
                    clearHistoryError?.let {
                        Text(
                            it,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            try {
                                // Clear is a history-only operation. The repository
                                // removes only targets no personal record still owns.
                                repository.clearHistory()
                                clearHistoryError = null
                                confirmClearHistory = false
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                clearHistoryError = failure.message ?: "Could not clear reading history."
                            }
                        }
                    }
                ) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearHistory = false }) { Text("Cancel") }
            }
        )
    }

    if (confirmRemoveCrossReference) {
        AlertDialog(
            onDismissRequest = { confirmRemoveCrossReference = false },
            title = { Text("Remove offline cross-references?") },
            text = {
                Text("This removes the downloaded cross-reference dataset and its graph records from this device. The bundled Bible, notes, bookmarks, highlights and other personal study data remain unchanged.")
            },
            confirmButton = {
                TextButton(
                    enabled = !crossReferenceStatus.isBusy,
                    onClick = {
                        confirmRemoveCrossReference = false
                        app?.let { application ->
                            CrossReferenceLoader.removeInBackground(context, application.db)
                        }
                    }
                ) { Text("Remove pack") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveCrossReference = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun HistoryRow(entry: ReadingHistoryEntry, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.History,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text("${entry.book} ${entry.chapter}", modifier = Modifier.weight(1f))
        Text(
            DateFormat.getDateInstance(DateFormat.SHORT).format(Date(entry.viewedAt)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
    }
}
@Composable
private fun BookListItem(book: BookMeta, onOpenBook: (Int) -> Unit) {
    androidx.compose.material3.ListItem(
        headlineContent = { Text(book.name) },
        supportingContent = { Text("${book.chapterCount} chapters") },
        modifier = Modifier.clickable { onOpenBook(book.bookIndex) }
    )
}

@Composable
internal fun SearchFailureMessage(
    message: String,
    onRetry: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(20.dp)) {
        Text(message, color = MaterialTheme.colorScheme.error)
        TextButton(
            onClick = onRetry,
            modifier = Modifier.padding(top = 8.dp)
        ) {
            Text("Retry search")
        }
    }
}

@Composable
fun ScriptureSearchScreen(
    repository: BibleRepository,
    onOpenVerse: (bookIndex: Int, chapter: Int, verse: Int?) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val results = remember { mutableStateListOf<com.johndev.verset.data.Verse>() }
    val resultIds = remember { hashSetOf<Long>() }
    var totalCount by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var loadMoreError by remember { mutableStateOf<String?>(null) }
    var searchGeneration by remember { mutableStateOf(0) }
    var retrySearch by remember { mutableStateOf(0) }
    val books by repository.booksFlow().collectAsState(initial = emptyList())
    val referenceMatch = remember(query, books) { parseReference(query, books) }
    val canOpenReference = referenceMatch != null && (
        query.trim().any { it.isDigit() } ||
            books.any { it.name.equals(query.trim(), ignoreCase = true) }
        )
    val scope = rememberCoroutineScope()

    LaunchedEffect(query, retrySearch) {
        val generation = searchGeneration + 1
        searchGeneration = generation
        val normalized = query.trim()
        if (normalized.length < 2) {
            results.clear()
            resultIds.clear()
            totalCount = 0
            loading = false
            loadingMore = false
            error = null
            loadMoreError = null
            return@LaunchedEffect
        }

        results.clear()
        resultIds.clear()
        totalCount = 0
        loading = true
        loadingMore = false
        error = null
        loadMoreError = null
        delay(250)
        try {
            val result = repository.searchVerses(normalized, limit = 100, offset = 0)
            if (generation != searchGeneration) return@LaunchedEffect
            results.addAll(result.verses)
            resultIds.addAll(result.verses.map { it.id })
            totalCount = result.totalCount
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (generation == searchGeneration) {
                results.clear()
                resultIds.clear()
                totalCount = 0
                error = failure.message ?: "Search failed."
            }
        } finally {
            if (generation == searchGeneration) loading = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            singleLine = true,
            label = { Text("Search the Bible") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) }
        )

        if (canOpenReference) {
            val match = requireNotNull(referenceMatch)
            androidx.compose.material3.ListItem(
                headlineContent = {
                    Text(
                        if (match.verse == null) "${match.book.name} ${match.chapter}"
                        else "${match.book.name} ${match.chapter}:${match.verse}"
                    )
                },
                supportingContent = { Text("Open this Bible reference") },
                leadingContent = { Icon(Icons.Filled.MenuBook, contentDescription = null) },
                modifier = Modifier.clickable {
                    onOpenVerse(match.book.bookIndex, match.chapter, match.verse)
                }
            )
        }

        when {
            query.trim().length < 2 -> Text(
                "Search for a word, phrase or reference.",
                modifier = Modifier.padding(20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            loading -> Text("Searching…", modifier = Modifier.padding(20.dp))
            error != null -> SearchFailureMessage(
                message = error!!,
                onRetry = { retrySearch++ }
            )
            results.isEmpty() -> Text(
                if (canOpenReference) "Open the reference above, or search for words."
                else "No matching passages.",
                modifier = Modifier.padding(20.dp)
            )
            else -> {
                Text(
                    if (totalCount > results.size) "${results.size} of $totalCount matches" else "$totalCount matches",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )
                LazyColumn {
                    items(results, key = { it.id }) { verse ->
                        androidx.compose.material3.ListItem(
                            headlineContent = { Text("${verse.book} ${verse.chapter}:${verse.verse}") },
                            supportingContent = { Text(verse.text, maxLines = 3) },
                            modifier = Modifier.clickable {
                                onOpenVerse(verse.bookIndex, verse.chapter, verse.verse)
                            }
                        )
                    }
                    if (results.size < totalCount) {
                        item(key = "load-more") {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                loadMoreError?.let {
                                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(
                                    enabled = !loadingMore,
                                    onClick = {
                                        scope.launch {
                                            loadingMore = true
                                            loadMoreError = null
                                            val requestedQuery = query.trim()
                                            val requestedGeneration = searchGeneration
                                            val requestedOffset = results.size
                                            try {
                                                val page = repository.searchVerses(
                                                    requestedQuery,
                                                    limit = 100,
                                                    offset = requestedOffset
                                                )
                                                if (
                                                    requestedGeneration != searchGeneration ||
                                                    query.trim() != requestedQuery
                                                ) return@launch
                                                if (page.verses.isEmpty()) {
                                                    totalCount = results.size
                                                    loadMoreError = "No additional results are available."
                                                } else {
                                                    page.verses.forEach { verse ->
                                                        if (resultIds.add(verse.id)) results.add(verse)
                                                    }
                                                    totalCount = page.totalCount
                                                }
                                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                                throw cancelled
                                            } catch (failure: Exception) {
                                                if (
                                                    requestedGeneration == searchGeneration &&
                                                    query.trim() == requestedQuery
                                                ) {
                                                    loadMoreError = failure.message ?: "Could not load more results."
                                                }
                                            } finally {
                                                if (requestedGeneration == searchGeneration) {
                                                    loadingMore = false
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(if (loadingMore) "Loading…" else "Load more results")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    repository: StudyRepository,
    bibleRepository: BibleRepository,
    onOpenReference: (String) -> Unit,
    onOpenBookmark: (reference: String, surfaceWord: String?) -> Unit,
    onOpenChapter: (bookIndex: Int, chapter: Int) -> Unit
) {
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    // Only observe the active library tab. These collections can grow over time,
    // and loading all three on every tab visit wastes memory and query work.
    val bookmarksFlow = remember(selectedTab) {
        if (selectedTab == 0) repository.bookmarksFlow() else flowOf(emptyList())
    }
    val bookmarks by bookmarksFlow.collectAsState(initial = emptyList())
    val highlightsFlow = remember(selectedTab) {
        if (selectedTab == 1) repository.highlightsFlow() else flowOf(emptyList())
    }
    val highlights by highlightsFlow.collectAsState(initial = emptyList())
    val collectionsFlow = remember(selectedTab) {
        if (selectedTab == 2) repository.collectionsFlow() else flowOf(emptyList())
    }
    val collections by collectionsFlow.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var showCreateCollection by remember { mutableStateOf(false) }
    var collectionName by remember { mutableStateOf("") }
    var collectionDescription by remember { mutableStateOf("") }
    var editingCollectionId by remember { mutableStateOf<String?>(null) }
    var pendingDeleteCollectionId by remember { mutableStateOf<String?>(null) }
    var collectionDialogError by remember { mutableStateOf<String?>(null) }
    var selectedCollectionId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedCollectionItemsFlow = remember(selectedTab, selectedCollectionId) {
        if (selectedTab == 2 && selectedCollectionId != null) {
            repository.collectionItemsFlow(selectedCollectionId!!)
        } else {
            flowOf(emptyList<CollectionItemView>())
        }
    }
    val selectedCollectionItems by selectedCollectionItemsFlow.collectAsState(initial = emptyList())

    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            listOf("Bookmarks", "Highlights", "Collections", "Tags").forEachIndexed { index, label ->
                Tab(selected = selectedTab == index, onClick = { selectedTab = index }, text = { Text(label) })
            }
        }
        when (selectedTab) {
            0 -> if (bookmarks.isEmpty()) EmptyLibraryMessage("Saved passages will appear here.") else LazyColumn {
                items(bookmarks, key = { it.bookmarkId }) { item ->
                    androidx.compose.material3.ListItem(
                        headlineContent = { Text(item.referenceSnapshot) },
                        supportingContent = { item.textSnapshot?.let { Text(it, maxLines = 2) } },
                        modifier = Modifier.clickable {
                            val surfaceWord = item.textSnapshot
                                ?.takeIf { it.startsWith("Surface word: ") }
                                ?.removePrefix("Surface word: ")
                                ?.takeIf { it.isNotBlank() }
                            onOpenBookmark(item.referenceSnapshot, surfaceWord)
                        },
                        trailingContent = {
                            IconButton(onClick = { scope.launch { repository.removeBookmark(item.targetKey) } }) {
                                Icon(Icons.Filled.BookmarkRemove, contentDescription = "Remove bookmark")
                            }
                        }
                    )
                }
            }
            1 -> if (highlights.isEmpty()) EmptyLibraryMessage("Highlighted text will appear here.") else LazyColumn {
                items(highlights, key = { it.highlightId }) { item ->
                    androidx.compose.material3.ListItem(
                        headlineContent = { Text(item.referenceSnapshot) },
                        supportingContent = { Text(item.selectedText, maxLines = 3) },
                        modifier = Modifier.clickable { onOpenReference(item.referenceSnapshot) },
                        trailingContent = {
                            IconButton(onClick = { scope.launch { repository.removeHighlight(item.highlightId) } }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete highlight")
                            }
                        }
                    )
                }
            }
            2 -> {
                if (selectedCollectionId != null) {
                    val selectedCollection = collections.firstOrNull { it.collectionId == selectedCollectionId }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { selectedCollectionId = null }) {
                            Icon(Icons.Filled.ArrowBack, contentDescription = "Back to collections")
                        }
                        Column(Modifier.weight(1f)) {
                            Text(selectedCollection?.name ?: "Collection", style = MaterialTheme.typography.titleMedium)
                            selectedCollection?.description?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = {
                            selectedCollection?.let { collection ->
                                editingCollectionId = collection.collectionId
                                collectionName = collection.name
                                collectionDescription = collection.description.orEmpty()
                                collectionDialogError = null
                            }
                        }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Rename collection")
                        }
                        IconButton(onClick = {
                            pendingDeleteCollectionId = selectedCollectionId
                            collectionDialogError = null
                        }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete collection")
                        }
                    }
                    if (selectedCollectionItems.isEmpty()) {
                        EmptyLibraryMessage("This collection is empty. Add passages from the reader to build it.")
                    } else {
                        LazyColumn {
                            items(selectedCollectionItems, key = { it.targetKey }) { item ->
                                androidx.compose.material3.ListItem(
                                    headlineContent = { Text(item.referenceSnapshot) },
                                    supportingContent = { item.textSnapshot?.let { Text(it, maxLines = 3) } },
                                    modifier = Modifier.clickable { onOpenReference(item.referenceSnapshot) },
                                    trailingContent = {
                                        IconButton(onClick = {
                                            selectedCollectionId?.let { id ->
                                                scope.launch { repository.removeFromCollection(id, item.targetKey) }
                                            }
                                        }) {
                                            Icon(Icons.Filled.Delete, contentDescription = "Remove from collection")
                                        }
                                    }
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(onClick = { showCreateCollection = true }) { Text("New collection") }
                    }
                    if (collections.isEmpty()) EmptyLibraryMessage("Create collections to group passages and study material.") else LazyColumn {
                        items(collections, key = { it.collectionId }) { item ->
                            androidx.compose.material3.ListItem(
                                headlineContent = { Text(item.name) },
                                supportingContent = { Text("${item.itemCount} items") },
                                modifier = Modifier.clickable { selectedCollectionId = item.collectionId },
                                trailingContent = {
                                    Row {
                                        IconButton(onClick = {
                                            editingCollectionId = item.collectionId
                                            collectionName = item.name
                                            collectionDescription = item.description.orEmpty()
                                            collectionDialogError = null
                                        }) {
                                            Icon(Icons.Filled.Edit, contentDescription = "Rename collection")
                                        }
                                        IconButton(onClick = {
                                            pendingDeleteCollectionId = item.collectionId
                                            collectionDialogError = null
                                        }) {
                                            Icon(Icons.Filled.Delete, contentDescription = "Delete collection")
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
            else -> {
                // Keep the established tag browser, merging, editing and export tools reachable.
                MyVersesScreen(
                    repository = bibleRepository,
                    onReadInContext = onOpenChapter
                )
            }
        }
    }

    if (showCreateCollection) {
        AlertDialog(
            onDismissRequest = {
                showCreateCollection = false
                collectionName = ""
                collectionDescription = ""
                collectionDialogError = null
            },
            title = { Text("New collection") },
            text = {
                Column {
                    OutlinedTextField(
                        value = collectionName,
                        onValueChange = { collectionName = it },
                        label = { Text("Collection name") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = collectionDescription,
                        onValueChange = { collectionDescription = it },
                        label = { Text("Description (optional)") },
                        minLines = 2
                    )
                    collectionDialogError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = collectionName.isNotBlank(),
                    onClick = {
                        scope.launch {
                            try {
                                repository.createCollection(collectionName, collectionDescription)
                                showCreateCollection = false
                                collectionName = ""
                                collectionDescription = ""
                                collectionDialogError = null
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                collectionDialogError = failure.message ?: "Could not create collection."
                            }
                        }
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showCreateCollection = false
                    collectionName = ""
                    collectionDescription = ""
                    collectionDialogError = null
                }) { Text("Cancel") }
            }
        )
    }

    editingCollectionId?.let { collectionId ->
        AlertDialog(
            onDismissRequest = {
                editingCollectionId = null
                collectionName = ""
                collectionDescription = ""
                collectionDialogError = null
            },
            title = { Text("Edit collection") },
            text = {
                Column {
                    OutlinedTextField(
                        value = collectionName,
                        onValueChange = { collectionName = it },
                        label = { Text("Collection name") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = collectionDescription,
                        onValueChange = { collectionDescription = it },
                        label = { Text("Description (optional)") },
                        minLines = 2
                    )
                    collectionDialogError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = collectionName.isNotBlank(),
                    onClick = {
                        scope.launch {
                            try {
                                repository.renameCollection(collectionId, collectionName, collectionDescription)
                                editingCollectionId = null
                                collectionName = ""
                                collectionDescription = ""
                                collectionDialogError = null
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                collectionDialogError = failure.message ?: "Could not update collection."
                            }
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = {
                    editingCollectionId = null
                    collectionName = ""
                    collectionDescription = ""
                    collectionDialogError = null
                }) { Text("Cancel") }
            }
        )
    }

    pendingDeleteCollectionId?.let { collectionId ->
        AlertDialog(
            onDismissRequest = { pendingDeleteCollectionId = null },
            title = { Text("Delete collection?") },
            text = {
                Column {
                    Text("This removes the collection and its saved passage links. The underlying passages, notes and bookmarks are not deleted.")
                    collectionDialogError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            try {
                                repository.deleteCollection(collectionId)
                                if (selectedCollectionId == collectionId) selectedCollectionId = null
                                pendingDeleteCollectionId = null
                                collectionDialogError = null
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                collectionDialogError = failure.message ?: "Could not delete collection."
                            }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingDeleteCollectionId = null
                    collectionDialogError = null
                }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun MyStudyScreen(repository: StudyRepository, onOpenReference: (String) -> Unit) {
    val notes by repository.notesFlow().collectAsState(initial = emptyList())
    val sessions by repository.sessionsFlow().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var showNewNote by remember { mutableStateOf(false) }
    var showSessionDialog by remember { mutableStateOf(false) }
    var sessionTitle by remember { mutableStateOf("") }
    var editingSessionId by remember { mutableStateOf<String?>(null) }
    var pendingDeleteSessionId by remember { mutableStateOf<String?>(null) }
    var sessionDialogError by remember { mutableStateOf<String?>(null) }
    var noteTitle by remember { mutableStateOf("") }
    var noteBody by remember { mutableStateOf("") }
    var editingNoteId by remember { mutableStateOf<String?>(null) }
    var pendingDeleteNoteId by remember { mutableStateOf<String?>(null) }
    var noteDialogError by remember { mutableStateOf<String?>(null) }
    var selectedSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    var sessionActionError by remember { mutableStateOf<String?>(null) }
    val selectedSessionTargetsFlow = remember(selectedSessionId) {
        selectedSessionId?.let { repository.sessionTargetsFlow(it) } ?: flowOf(emptyList())
    }
    val selectedSessionTargets by selectedSessionTargetsFlow.collectAsState(initial = emptyList())

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Study sessions", style = MaterialTheme.typography.titleMedium)
            Button(
                onClick = {
                    editingSessionId = null
                    sessionTitle = ""
                    sessionDialogError = null
                    showSessionDialog = true
                }
            ) { Text("New session") }
        }
        if (sessions.isEmpty()) {
            Text("Your ongoing and completed study sessions will appear here.", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(sessions, key = { it.sessionId }) { session ->
                    Card(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                            .clickable { selectedSessionId = session.sessionId }
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(session.title, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${session.status.replaceFirstChar { it.uppercase() }} · ${session.targetCount} passages",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            session.currentReference?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (session.status == "active") {
                                    IconButton(onClick = { scope.launch { repository.pauseSession(session.sessionId) } }) {
                                        Icon(Icons.Filled.Pause, contentDescription = "Pause session")
                                    }
                                } else if (session.status == "paused") {
                                    IconButton(onClick = { scope.launch { repository.resumeSession(session.sessionId) } }) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = "Resume session")
                                    }
                                }
                                if (session.status != "completed") {
                                    IconButton(onClick = { scope.launch { repository.completeSession(session.sessionId) } }) {
                                        Icon(Icons.Filled.Stop, contentDescription = "Complete session")
                                    }
                                }
                                IconButton(onClick = {
                                    pendingDeleteSessionId = session.sessionId
                                    sessionDialogError = null
                                }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete session")
                                }
                                IconButton(onClick = {
                                    editingSessionId = session.sessionId
                                    sessionTitle = session.title
                                    sessionDialogError = null
                                    showSessionDialog = true
                                }) {
                                    Icon(Icons.Filled.Edit, contentDescription = "Rename session")
                                }
                            }
                        }
                    }
                }
            }
        }

        selectedSessionId?.let { sessionId ->
            val selectedSession = sessions.firstOrNull { it.sessionId == sessionId }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(selectedSession?.title ?: "Study session", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { selectedSessionId = null }) { Text("Close") }
            }
            if (selectedSessionTargets.isEmpty()) {
                Text(
                    "No passages have been added to this session yet. Add them from a passage's study actions.",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 220.dp)) {
                    items(selectedSessionTargets, key = { it.targetKey }) { target ->
                        androidx.compose.material3.ListItem(
                            headlineContent = { Text(target.referenceSnapshot) },
                            supportingContent = { target.textSnapshot?.let { Text(it, maxLines = 2) } },
                            modifier = Modifier.clickable {
                                scope.launch {
                                    sessionActionError = null
                                    try {
                                        val selectedSession = sessions.firstOrNull {
                                            it.sessionId == sessionId
                                        } ?: error("Study session no longer exists.")
                                        if (selectedSession.status == "completed") {
                                            check(sessions.none { it.status == "active" }) {
                                                "Pause the active session before reviewing a completed study."
                                            }
                                        } else if (selectedSession.status == "paused") {
                                            repository.resumeSession(sessionId)
                                        }
                                        repository.setCurrentTarget(
                                            sessionId,
                                            StudyTargetInput(
                                                targetKey = target.targetKey,
                                                targetType = target.targetType,
                                                referenceSnapshot = target.referenceSnapshot,
                                                textSnapshot = target.textSnapshot
                                            )
                                        )
                                        onOpenReference(target.referenceSnapshot)
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        sessionActionError = failure.message ?: "Could not update the study session."
                                    }
                                }
                            },
                            trailingContent = {
                                IconButton(onClick = {
                                    scope.launch { repository.removeTargetFromSession(sessionId, target.targetKey) }
                                }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Remove passage from session")
                                }
                            }
                        )
                    }
                }
            }
            sessionActionError?.let { message ->
                Text(
                    message,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Notes", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = { showNewNote = true }) { Text("New note") }
        }
        if (notes.isEmpty()) {
            Text("Your personal study notes will appear here.", modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(notes, key = { it.noteId }) { note ->
                    androidx.compose.material3.ListItem(
                        headlineContent = { Text(note.title.ifBlank { "Untitled note" }) },
                        supportingContent = {
                            Column {
                                note.targetReferences?.takeIf { it.isNotBlank() }?.let { references ->
                                    Text(
                                        references,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.secondary,
                                        maxLines = 2
                                    )
                                }
                                Text(note.body, maxLines = 3)
                            }
                        },
                        modifier = Modifier.clickable {
                            editingNoteId = note.noteId
                            noteTitle = note.title
                            noteBody = note.body
                            noteDialogError = null
                            showNewNote = true
                        },
                        trailingContent = {
                            IconButton(onClick = {
                                pendingDeleteNoteId = note.noteId
                                noteDialogError = null
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete note")
                            }
                        }
                    )
                }
            }
        }
    }

    if (showSessionDialog) {
        AlertDialog(
            onDismissRequest = {
                showSessionDialog = false
                editingSessionId = null
                sessionTitle = ""
                sessionDialogError = null
            },
            title = { Text(if (editingSessionId == null) "New study session" else "Rename study session") },
            text = {
                Column {
                    OutlinedTextField(
                        value = sessionTitle,
                        onValueChange = { sessionTitle = it },
                        label = { Text("Session title") },
                        singleLine = true
                    )
                    sessionDialogError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = sessionTitle.isNotBlank(),
                    onClick = {
                        scope.launch {
                            try {
                                val editingId = editingSessionId
                                if (editingId == null) {
                                    selectedSessionId = repository.createSession(sessionTitle)
                                } else {
                                    repository.renameSession(editingId, sessionTitle)
                                }
                                showSessionDialog = false
                                editingSessionId = null
                                sessionTitle = ""
                                sessionDialogError = null
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                sessionDialogError = failure.message ?: "Could not save the study session."
                            }
                        }
                    }
                ) { Text(if (editingSessionId == null) "Create" else "Save") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showSessionDialog = false
                    editingSessionId = null
                    sessionTitle = ""
                    sessionDialogError = null
                }) { Text("Cancel") }
            }
        )
    }

    pendingDeleteSessionId?.let { sessionId ->
        val session = sessions.firstOrNull { it.sessionId == sessionId }
        AlertDialog(
            onDismissRequest = { pendingDeleteSessionId = null },
            title = { Text("Delete study session?") },
            text = {
                Column {
                    Text("This removes the session and its saved passage list. Notes, bookmarks and collections are not deleted.")
                    sessionDialogError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            try {
                                repository.deleteSession(sessionId)
                                if (selectedSessionId == sessionId) selectedSessionId = null
                                pendingDeleteSessionId = null
                                sessionDialogError = null
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                sessionDialogError = failure.message ?: "Could not delete the study session."
                            }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingDeleteSessionId = null
                    sessionDialogError = null
                }) { Text("Cancel") }
            }
        )
    }

    pendingDeleteNoteId?.let { noteId ->
        AlertDialog(
            onDismissRequest = { pendingDeleteNoteId = null },
            title = { Text("Delete study note?") },
            text = {
                Column {
                    Text("This permanently deletes the selected note.")
                    noteDialogError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            try {
                                repository.deleteNote(noteId)
                                pendingDeleteNoteId = null
                                noteDialogError = null
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                noteDialogError = failure.message ?: "Could not delete note."
                            }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingDeleteNoteId = null
                    noteDialogError = null
                }) { Text("Cancel") }
            }
        )
    }

    if (showNewNote) {
        AlertDialog(
            onDismissRequest = {
                showNewNote = false
                editingNoteId = null
                noteTitle = ""
                noteBody = ""
                noteDialogError = null
            },
            title = { Text(if (editingNoteId == null) "New study note" else "Edit study note") },
            text = {
                Column {
                    OutlinedTextField(value = noteTitle, onValueChange = { noteTitle = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = noteBody, onValueChange = { noteBody = it }, label = { Text("Note") }, minLines = 3)
                    noteDialogError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = noteTitle.isNotBlank() || noteBody.isNotBlank(),
                    onClick = {
                        scope.launch {
                            try {
                                val noteId = editingNoteId
                                if (noteId == null) repository.createNote(noteTitle, noteBody)
                                else repository.updateNote(noteId, noteTitle, noteBody)
                                editingNoteId = null
                                noteTitle = ""
                                noteBody = ""
                                noteDialogError = null
                                showNewNote = false
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                noteDialogError = failure.message ?: "Could not save note."
                            }
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showNewNote = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun EmptyLibraryMessage(message: String) {
    Text(
        message,
        modifier = Modifier.padding(20.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
