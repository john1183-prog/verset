package com.johndev.verset.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.johndev.verset.data.BookMeta
import com.johndev.verset.data.CrossReferenceLoadState
import com.johndev.verset.data.CrossReferencePackPhase
import com.johndev.verset.data.CrossReferenceView
import com.johndev.verset.data.Prefs
import com.johndev.verset.data.StudySessionView
import com.johndev.verset.data.Verse
import com.johndev.verset.data.verseId
import com.johndev.verset.export.CardTheme
import com.johndev.verset.export.ImageAlign
import com.johndev.verset.export.ImageCardExporter
import com.johndev.verset.export.ImageFont
import com.johndev.verset.export.VerseCardItem
import com.johndev.verset.repository.BibleRepository
import com.johndev.verset.repository.StudyRepository
import com.johndev.verset.repository.StudyTargetInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * @param jumpTarget when non-null, the reader jumps to this (bookIndex, chapter)
 *   once and then calls [onJumpConsumed] — used when Home's "Read in context"
 *   button sends the user here to a specific verse of the day.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ReaderScreen(
    repository: BibleRepository,
    books: List<BookMeta>,
    studyRepository: StudyRepository,
    prefs: Prefs,
    jumpTarget: Pair<Int, Int>? = null,
    jumpVerse: Int? = null,
    jumpWord: String? = null,
    onOpenGlobalSearch: () -> Unit = {},
    onJumpConsumed: () -> Unit = {}
) {
    var bookIndex by rememberSaveable { mutableStateOf(prefs.lastBookIndex) }
    var chapter by rememberSaveable { mutableStateOf(prefs.lastChapter) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    var verseToTag by remember { mutableStateOf<Verse?>(null) }
    var verseToStudy by remember { mutableStateOf<Verse?>(null) }
    var wordListVerse by remember { mutableStateOf<Verse?>(null) }
    var wordInspector by remember { mutableStateOf<Pair<Verse, String>?>(null) }
    var crossReferenceVerse by remember { mutableStateOf<Verse?>(null) }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchThisBookOnly by rememberSaveable { mutableStateOf(false) }
    var continuousReading by rememberSaveable { mutableStateOf(prefs.continuousReading) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Multi-verse selection: long-press a verse and choose "Select multiple…" to start,
    // then tap other verses to add them to the same share/image. Sharing several verses
    // at once (a passage) reuses the exact same text-share and image-export pipeline as
    // a single verse — it's just given more than one VerseCardItem.
    var selectionMode by remember { mutableStateOf(false) }
    var selectedVerseIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showMultiThemePicker by remember { mutableStateOf(false) }
    var multiExportDraft by remember { mutableStateOf<ExportDraft?>(null) }

    fun toggleVerseSelection(id: Long) {
        selectedVerseIds = if (selectedVerseIds.contains(id)) selectedVerseIds - id else selectedVerseIds + id
    }
    fun exitSelection() {
        selectionMode = false
        selectedVerseIds = emptySet()
    }
    suspend fun autoTagSelected(selected: List<Verse>) {
        if (!prefs.autoTagOnShare) return
        val sharedTag = studyRepository.getOrCreateTag("Shared", "#6B4A8B")
        selected.forEach {
            studyRepository.saveTagAssignment(StudyTargetInput.fromVerse(it), sharedTag.id)
        }
    }
    fun shareSelectedAsText(selected: List<Verse>) {
        if (selected.isEmpty()) return
        val textToShare = selected.joinToString("\n\n") { v -> "\"${v.text}\"\n— ${v.book} ${v.chapter}:${v.verse}" }
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_TEXT, textToShare)
        }
        context.startActivity(android.content.Intent.createChooser(intent, "Share verses"))
        scope.launch { autoTagSelected(selected) }
        exitSelection()
    }

    // ── Immersive/full-screen reading mode ──────────────────────────────────
    // Tap anywhere on the verse list toggles the top bar, prev/next bar, and
    // system status/nav bars — long-press a verse to open its action menu.
    var immersiveMode by remember { mutableStateOf(false) }
    val view = LocalView.current
    LaunchedEffect(immersiveMode) {
        val activity = view.context as? android.app.Activity ?: return@LaunchedEffect
        val window = activity.window
        // Allow content to draw behind system bars so the cream reader background
        // fills the status bar area instead of leaving a solid black rectangle.
        WindowCompat.setDecorFitsSystemWindows(window, !immersiveMode)
        val controller = WindowCompat.getInsetsController(window, view)
        if (immersiveMode) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            val activity = view.context as? android.app.Activity
            if (activity != null) {
                WindowCompat.setDecorFitsSystemWindows(activity.window, true)
                WindowCompat.getInsetsController(activity.window, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    var pendingVerseToScroll by remember { mutableStateOf<Int?>(null) }
    var pendingWordToInspect by remember { mutableStateOf<String?>(null) }
    var pendingReadingOffset by remember { mutableStateOf(0f) }
    var sessions by remember { mutableStateOf<List<StudySessionView>?>(null) }
    LaunchedEffect(studyRepository) {
        studyRepository.sessionsFlow().collect { sessions = it }
    }
    val sessionsLoaded = sessions != null
    val activeSessionId = sessions?.firstOrNull { it.status == "active" }?.sessionId
    val readingScopeKey = activeSessionId ?: "default"
    var restoredReadingScopeKey by remember { mutableStateOf<String?>(null) }

    var debouncedQuery by remember { mutableStateOf("") }
    LaunchedEffect(searchQuery) {
        delay(300)
        debouncedQuery = searchQuery
    }

    val versesFlow = if (continuousReading) {
        remember(bookIndex) { repository.bookFlow(bookIndex) }
    } else {
        remember(bookIndex, chapter) { repository.chapterFlow(bookIndex, chapter) }
    }
    val verses by versesFlow.collectAsState(initial = emptyList())
    // Reader decorations are scoped to the current chapter/book rather than
    // materializing every saved tag and highlight in the user's library. Filtering
    // by snapshot metadata also avoids huge bind lists on books like Psalms.
    val readerChapterScope = if (continuousReading) null else chapter
    val taggedTargetKeys by remember(bookIndex, readerChapterScope) {
        studyRepository.taggedTargetKeysInReaderScopeFlow(bookIndex, readerChapterScope)
    }.collectAsState(initial = emptyList())
    val taggedTargetKeySet = remember(taggedTargetKeys) { taggedTargetKeys.toSet() }
    val highlights by remember(bookIndex, readerChapterScope) {
        studyRepository.highlightsInReaderScopeFlow(bookIndex, readerChapterScope)
    }.collectAsState(initial = emptyList())
    val highlightsByTarget = remember(highlights) { highlights.groupBy { it.targetKey } }
    val currentBook = books.find { it.bookIndex == bookIndex }

    var searchResults by remember { mutableStateOf<List<Verse>>(emptyList()) }
    var searchTotalCount by remember { mutableStateOf(0) }
    var searchCorrections by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var searchLoading by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var readerSearchGeneration by remember { mutableStateOf(0) }
    var readerSearchRetry by rememberSaveable { mutableStateOf(0) }

    LaunchedEffect(debouncedQuery, searchThisBookOnly, bookIndex, readerSearchRetry) {
        val generation = readerSearchGeneration + 1
        readerSearchGeneration = generation
        val trimmed = debouncedQuery.trim()
        if (trimmed.length < 3) {
            searchResults = emptyList()
            searchTotalCount = 0
            searchCorrections = emptyMap()
            searchLoading = false
            searchError = null
            return@LaunchedEffect
        }
        searchLoading = true
        searchError = null
        try {
            val result = repository.searchVerses(trimmed, if (searchThisBookOnly) bookIndex else null)
            if (generation != readerSearchGeneration) return@LaunchedEffect
            searchResults = result.verses
            searchTotalCount = result.totalCount
            searchCorrections = result.correctedWords
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (generation == readerSearchGeneration) {
                searchResults = emptyList()
                searchTotalCount = 0
                searchCorrections = emptyMap()
                searchError = failure.message ?: "Scripture search failed."
                android.util.Log.w("VersetReader", "Scripture search failed.", failure)
            }
        } finally {
            if (generation == readerSearchGeneration) searchLoading = false
        }
    }

    val referenceMatch = remember(searchQuery, books) { parseReference(searchQuery, books) }
    val isLoadingBible by com.johndev.verset.data.BibleLoadState.isLoading.collectAsState()
    val bibleLoadError by com.johndev.verset.data.BibleLoadState.errorMessage.collectAsState()

    // Scroll-to + temporary highlight when arriving via search/reference jump
    var scrollToVerse by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(pendingVerseToScroll) {
        pendingVerseToScroll?.let { target ->
            scrollToVerse = target
            pendingVerseToScroll = null
        }
    }
    var highlightedVerseId by remember { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(jumpTarget, jumpVerse, jumpWord, activeSessionId, books, sessionsLoaded) {
        // Resolve the active session before consuming an external navigation
        // request, otherwise a late session emission could overwrite that jump
        // with an older saved position.
        if (!sessionsLoaded || (jumpTarget != null && jumpVerse != null && books.isEmpty())) {
            return@LaunchedEffect
        }
        val scopeKey = activeSessionId ?: "default"
        if (jumpTarget != null) {
            val (targetBook, targetChapter) = jumpTarget
            bookIndex = targetBook
            chapter = targetChapter
            prefs.lastBookIndex = targetBook
            prefs.lastChapter = targetChapter
            pendingVerseToScroll = jumpVerse
            pendingWordToInspect = jumpWord
            pendingReadingOffset = 0f

            // A resumed session may navigate to the same saved passage. Restore
            // its within-chapter offset only when the requested reference matches.
            if (jumpVerse != null) {
                val saved = studyRepository.readingPositionSnapshotFlow(
                    com.johndev.verset.data.BibleResourceIds.KJV_EDITION,
                    activeSessionId
                ).first()
                if (saved != null && saved.readingMode in setOf("chapter", "continuous")) {
                    val savedReference = parseReference(saved.referenceSnapshot, books)
                    if (
                        savedReference != null &&
                        savedReference.book.bookIndex == targetBook &&
                        savedReference.chapter == targetChapter &&
                        savedReference.verse == jumpVerse
                    ) {
                        continuousReading = saved.readingMode == "continuous"
                        prefs.continuousReading = continuousReading
                        pendingReadingOffset = saved.scrollOffset
                    }
                }
            }
            restoredReadingScopeKey = scopeKey
            onJumpConsumed()
        } else if (
            sessions != null &&
            restoredReadingScopeKey != scopeKey &&
            books.isNotEmpty()
        ) {
            val saved = studyRepository.readingPositionSnapshotFlow(
                com.johndev.verset.data.BibleResourceIds.KJV_EDITION,
                activeSessionId
            ).first()
            if (saved != null && saved.readingMode in setOf("chapter", "continuous")) {
                val savedReference = parseReference(saved.referenceSnapshot, books)
                if (savedReference != null) {
                    continuousReading = saved.readingMode == "continuous"
                    prefs.continuousReading = continuousReading
                    bookIndex = savedReference.book.bookIndex
                    chapter = savedReference.chapter
                    prefs.lastBookIndex = savedReference.book.bookIndex
                    prefs.lastChapter = savedReference.chapter
                    pendingVerseToScroll = savedReference.verse
                    pendingReadingOffset = saved.scrollOffset
                }
            }
            restoredReadingScopeKey = scopeKey
        }
    }

    LaunchedEffect(pendingVerseToScroll) {
        pendingVerseToScroll?.let { target ->
            scrollToVerse = target
            pendingVerseToScroll = null
        }
    }

    LaunchedEffect(scrollToVerse, verses, chapter) {
        val target = scrollToVerse ?: return@LaunchedEffect
        if (verses.isEmpty()) return@LaunchedEffect
        val idx = verses.indexOfFirst {
            it.chapter == chapter && it.verse == target
        }
        if (idx >= 0) {
            listState.animateScrollToItem(
                index = idx,
                scrollOffset = pendingReadingOffset.roundToInt()
            )
            val targetVerse = verses[idx]
            highlightedVerseId = targetVerse.id
            pendingWordToInspect?.let { requestedWord ->
                val matchedWord = Regex("[\\p{L}\\p{N}]+")
                    .findAll(targetVerse.text)
                    .firstOrNull { it.value.equals(requestedWord, ignoreCase = true) }
                if (matchedWord != null) {
                    wordInspector = targetVerse to matchedWord.value
                }
            }
            pendingWordToInspect = null
            scrollToVerse = null
            pendingReadingOffset = 0f
        }
    }
    LaunchedEffect(
        verses,
        bookIndex,
        if (continuousReading) 0 else chapter,
        activeSessionId,
        sessionsLoaded,
        restoredReadingScopeKey,
        continuousReading,
        scrollToVerse
    ) {
        if (
            !sessionsLoaded ||
            verses.isEmpty() ||
            restoredReadingScopeKey != readingScopeKey ||
            scrollToVerse != null
        ) {
            return@LaunchedEffect
        }
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
            .distinctUntilChanged()
            .collectLatest { (index, offset) ->
                val firstVisibleVerse = verses.getOrNull(index) ?: return@collectLatest
                if (
                    firstVisibleVerse.bookIndex != bookIndex ||
                    (!continuousReading && firstVisibleVerse.chapter != chapter) ||
                    firstVisibleVerse.passageKey.isBlank()
                ) {
                    return@collectLatest
                }
                // Update the visible chapter immediately in continuous mode. The
                // debounce below applies only to database writes, not navigation UI.
                if (continuousReading && chapter != firstVisibleVerse.chapter) {
                    chapter = firstVisibleVerse.chapter
                    prefs.lastChapter = firstVisibleVerse.chapter
                }
                delay(700)
                try {
                    studyRepository.saveReadingPosition(
                        editionId = com.johndev.verset.data.BibleResourceIds.KJV_EDITION,
                        target = StudyTargetInput.fromVerse(firstVisibleVerse),
                        readingMode = if (continuousReading) "continuous" else "chapter",
                        scrollOffset = offset.toFloat(),
                        sessionId = activeSessionId
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    android.util.Log.w(
                        "VersetReader",
                        "Could not save reading position.",
                        failure
                    )
                }
            }
    }

    LaunchedEffect(highlightedVerseId) {
        if (highlightedVerseId != null) {
            delay(2500)
            highlightedVerseId = null
        }
    }

    LaunchedEffect(bookIndex, chapter, currentBook) {
        currentBook?.let { book -> repository.recordChapterView(bookIndex, book.name, chapter) }
    }

    fun goToChapter(newBookIndex: Int, newChapter: Int) {
        bookIndex = newBookIndex
        chapter = newChapter
        prefs.lastBookIndex = newBookIndex
        prefs.lastChapter = newChapter
    }

    fun goNext() {
        val book = currentBook ?: return
        if (continuousReading) {
            (books.find { it.bookIndex > bookIndex } ?: books.firstOrNull())?.let {
                goToChapter(it.bookIndex, 1)
                scrollToVerse = 1
            }
        } else if (chapter < book.chapterCount) {
            goToChapter(bookIndex, chapter + 1)
        } else {
            (books.find { it.bookIndex == bookIndex + 1 } ?: books.firstOrNull())?.let {
                goToChapter(it.bookIndex, 1)
            }
        }
    }

    fun goPrevious() {
        if (continuousReading) {
            (books.find { it.bookIndex < bookIndex } ?: books.lastOrNull())?.let {
                goToChapter(it.bookIndex, it.chapterCount)
                scrollToVerse = 1
            }
        } else if (chapter > 1) {
            goToChapter(bookIndex, chapter - 1)
        } else {
            (books.find { it.bookIndex == bookIndex - 1 } ?: books.lastOrNull())?.let {
                goToChapter(it.bookIndex, it.chapterCount)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (selectionMode) {
            TopAppBar(
                title = { Text("${selectedVerseIds.size} selected") },
                navigationIcon = {
                    IconButton(onClick = { exitSelection() }) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel selection")
                    }
                },
                actions = {
                    IconButton(
                        enabled = selectedVerseIds.isNotEmpty(),
                        onClick = { shareSelectedAsText(verses.filter { selectedVerseIds.contains(it.id) }) }
                    ) { Icon(Icons.Filled.Share, contentDescription = "Share selected as text") }
                    IconButton(
                        enabled = selectedVerseIds.isNotEmpty(),
                        onClick = { showMultiThemePicker = true }
                    ) { Icon(Icons.Filled.Image, contentDescription = "Share selected as image") }
                }
            )
        } else if (showSearch) {
            val focusRequester = remember { FocusRequester() }
            TopAppBar(
                title = {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search KJV text…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
                    )
                },
                actions = {
                    IconButton(onClick = { showSearch = false; searchQuery = "" }) {
                        Icon(Icons.Filled.Close, contentDescription = "Close search")
                    }
                }
            )
            LaunchedEffect(Unit) { focusRequester.requestFocus() }

            if (currentBook != null) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = searchThisBookOnly,
                        onClick = { searchThisBookOnly = !searchThisBookOnly },
                        label = { Text("Search in ${currentBook.name} only") }
                    )
                }
            }
        } else if (!immersiveMode) {
            TopAppBar(
                title = {
                    TextButton(onClick = { showPicker = true }) {
                        Text("${currentBook?.name ?: "…"} $chapter")
                    }
                },
                actions = {
                    TextButton(onClick = {
                        // Preserve the exact visible passage and offset when changing
                        // presentation mode; changing the view must not move the reader.
                        verses.getOrNull(listState.firstVisibleItemIndex)?.let { visibleVerse ->
                            chapter = visibleVerse.chapter
                            prefs.lastChapter = visibleVerse.chapter
                            scrollToVerse = visibleVerse.verse
                            pendingReadingOffset = listState.firstVisibleItemScrollOffset.toFloat()
                        }
                        continuousReading = !continuousReading
                        prefs.continuousReading = continuousReading
                    }) {
                        Text(if (continuousReading) "Chapter view" else "Continuous")
                    }
                    IconButton(onClick = onOpenGlobalSearch) {
                        Icon(Icons.Filled.Search, contentDescription = "Search Scripture")
                    }
                }
            )
        }

        if (showSearch) {
            SearchPanel(
                query = searchQuery,
                books = books,
                searchResults = searchResults,
                searchTotalCount = searchTotalCount,
                searchCorrections = searchCorrections,
                searchLoading = searchLoading,
                searchError = searchError,
                onRetrySearch = { readerSearchRetry++ },
                referenceMatch = referenceMatch,
                onNavigate = { bIdx, ch, verseNum ->
                    goToChapter(bIdx, ch)
                    if (verseNum != null || continuousReading) {
                        pendingReadingOffset = 0f
                        scrollToVerse = verseNum ?: 1
                    }
                    showSearch = false
                    searchQuery = ""
                },
                loadVerses = { bIdx, ch -> repository.chapterOnce(bIdx, ch) },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // An installed corpus can be read while its startup integrity check
            // runs in the background. Only block the reader when no local verses
            // are available yet (first install or recovery from damaged data).
            if (isLoadingBible && verses.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(16.dp))
                        Text("Checking your local Bible data…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else if (bibleLoadError != null) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "The Bible data could not be prepared.",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Check that you have enough free storage, then retry the local installation.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                try {
                                    com.johndev.verset.data.BibleLoader.loadIfNeeded(
                                        context,
                                        com.johndev.verset.data.AppDatabase.get(context)
                                    )
                                } catch (error: Exception) {
                                    com.johndev.verset.data.BibleLoadState.setError(
                                        error.message ?: "Unknown resource installation error"
                                    )
                                }
                            }
                        }
                    }) {
                        Text("Retry setup")
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(max = 760.dp)
                        .fillMaxWidth()
                        .align(Alignment.CenterHorizontally)
                        .padding(horizontal = 16.dp)
                ) {
                    itemsIndexed(verses, key = { _, v -> v.id }) { index, verse ->
                        if (continuousReading && (index == 0 || verses[index - 1].chapter != verse.chapter)) {
                            Text(
                                "Chapter ${verse.chapter}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp)
                            )
                        }
                        val isTagged = taggedTargetKeySet.contains(verse.passageKey)
                        val isSelected = selectedVerseIds.contains(verse.id)
                        var showVerseMenu by remember { mutableStateOf(false) }
                        val isHighlighted = verse.id == highlightedVerseId
                        val bgColor by animateColorAsState(
                            targetValue = when {
                                isSelected -> MaterialTheme.colorScheme.secondaryContainer
                                // A restored reading position is a temporary locator,
                                // not a user highlight. Keep it subtle so it doesn't
                                // compete with the Scripture text.
                                isHighlighted -> MaterialTheme.colorScheme.primary.copy(alpha = 0.09f)
                                else -> Color.Transparent
                            },
                            animationSpec = tween(durationMillis = 300),
                            label = "verseHighlight"
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(bgColor)
                                .combinedClickable(
                                    onClick = {
                                        if (selectionMode) toggleVerseSelection(verse.id) else immersiveMode = !immersiveMode
                                    },
                                    onLongClick = {
                                        if (selectionMode) toggleVerseSelection(verse.id) else showVerseMenu = true
                                    }
                                )
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            // Left-border accent for tagged verses — more scannable than the
                            // small bookmark icon alone, especially when reading quickly.
                            if ((isTagged || isHighlighted) && !selectionMode) {
                                Box(
                                    Modifier
                                        .width(3.dp)
                                        .fillMaxHeight()
                                        .background(
                                            if (isHighlighted) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.secondary
                                        )
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            if (selectionMode) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { toggleVerseSelection(verse.id) },
                                    modifier = Modifier.padding(end = 4.dp)
                                )
                            }
                            Text(
                                "${verse.verse}",
                                modifier = Modifier.width(28.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            val verseHighlights = highlightsByTarget[verse.passageKey].orEmpty()
                            val annotatedVerseText = remember(verse.text, verseHighlights) {
                                buildAnnotatedString {
                                    append(verse.text)
                                    verseHighlights.forEach { highlight ->
                                        val implicitFullVerseRange =
                                            highlight.startOffset == null &&
                                                highlight.endOffset == null &&
                                                highlight.selectedText == verse.text
                                        val start = if (implicitFullVerseRange) 0 else highlight.startOffset
                                        val end = if (implicitFullVerseRange) verse.text.length else highlight.endOffset
                                        if (
                                            start != null && end != null &&
                                            start >= 0 && end > start && end <= verse.text.length &&
                                            verse.text.substring(start, end) == highlight.selectedText
                                        ) {
                                            val highlightColor = runCatching {
                                                Color(android.graphics.Color.parseColor(highlight.colorHex))
                                            }.getOrElse { Color(0xFFFFF176) }
                                            addStyle(SpanStyle(background = highlightColor.copy(alpha = 0.28f)), start, end)
                                        }
                                    }
                                }
                            }
                            ClickableText(
                                text = annotatedVerseText,
                                style = com.johndev.verset.ui.theme.readerTextStyle(prefs.fontScale),
                                modifier = Modifier.weight(1f),
                                onClick = { offset ->
                                    wordAtOffset(verse.text, offset)?.let { word ->
                                        wordInspector = verse to word
                                    }
                                }
                            )
                            if (isTagged && !selectionMode) {
                                Icon(
                                    Icons.Filled.Bookmark,
                                    contentDescription = "Tagged",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.padding(start = 6.dp).size(18.dp)
                                )
                            }
                        }
                        if (showVerseMenu) {
                            VerseActionMenu(
                                verse = verse,
                                studyRepository = studyRepository,
                                prefs = prefs,
                                onDismiss = { showVerseMenu = false },
                                onTag = { verseToTag = verse; showVerseMenu = false },
                                onStudy = { verseToStudy = verse; showVerseMenu = false },
                                onInspectWords = { wordListVerse = verse; showVerseMenu = false },
                                onExploreCrossReferences = { crossReferenceVerse = verse; showVerseMenu = false },
                                onStartSelection = {
                                    selectionMode = true
                                    selectedVerseIds = setOf(verse.id)
                                    showVerseMenu = false
                                }
                            )
                        }
                    }
                }

                if (!immersiveMode && !selectionMode) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        OutlinedButton(onClick = { goPrevious() }) {
                            Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = null)
                            Text(if (continuousReading) "Previous book" else "Previous")
                        }
                        OutlinedButton(onClick = { goNext() }) {
                            Text(if (continuousReading) "Next book" else "Next")
                            Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null)
                        }
                    }
                }
            }
        }
    }

    if (showPicker) {
        BookChapterPicker(
            books = books,
            onDismiss = { showPicker = false },
            onSelect = {
                b, c ->
                goToChapter(b, c)
                if (continuousReading) scrollToVerse = 1
                showPicker = false
            }
        )
    }

    verseToTag?.let { verse ->
        TagVerseDialog(verse = verse, repository = studyRepository, onDismiss = { verseToTag = null })
    }
    verseToStudy?.let { verse ->
        PassageStudyDialog(
            verse = verse,
            repository = studyRepository,
            onDismiss = { verseToStudy = null }
        )
    }
    wordListVerse?.let { verse ->
        WordListSheet(
            verse = verse,
            onDismiss = { wordListVerse = null },
            onSelectWord = { word ->
                wordListVerse = null
                wordInspector = verse to word
            }
        )
    }
    wordInspector?.let { (verse, word) ->
        WordInspectorSheet(
            verse = verse,
            word = word,
            repository = repository,
            studyRepository = studyRepository,
            onDismiss = { wordInspector = null },
            onOpenOccurrence = { occurrence ->
                goToChapter(occurrence.bookIndex, occurrence.chapter)
                scrollToVerse = occurrence.verse
                wordInspector = null
            }
        )
    }
    crossReferenceVerse?.let { verse ->
        CrossReferenceSheet(
            verse = verse,
            repository = repository,
            onDismiss = { crossReferenceVerse = null },
            onOpenReference = { reference ->
                goToChapter(reference.targetBookIndex, reference.targetChapter)
                scrollToVerse = reference.targetVerse
                crossReferenceVerse = null
            }
        )
    }

    if (showMultiThemePicker) {
        ThemePickerDialog(
            onDismiss = { showMultiThemePicker = false },
            onPick = { theme ->
                val selected = verses.filter { selectedVerseIds.contains(it.id) }
                multiExportDraft = ExportDraft(
                    items = selected.map { VerseCardItem("— ${it.book} ${it.chapter}:${it.verse}", it.text) },
                    note = "",
                    tagLabel = "",
                    theme = theme
                )
                showMultiThemePicker = false
            }
        )
    }

    multiExportDraft?.let { draft ->
        EditableExportDialog(
            draft = draft,
            onDismiss = { multiExportDraft = null },
            onExport = { edited ->
                val selected = verses.filter { selectedVerseIds.contains(it.id) }
                multiExportDraft = null
                scope.launch {
                    try {
                        val uri = withContext(Dispatchers.IO) {
                            ImageCardExporter.exportToCache(
                                context, edited.items, edited.note, edited.tagLabel,
                                edited.theme, edited.font, edited.align
                            )
                        }
                        val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "image/png"
                            putExtra(android.content.Intent.EXTRA_STREAM, uri)
                            clipData = android.content.ClipData.newUri(
                                context.contentResolver, "VerseWeb verse image", uri
                            )
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(android.content.Intent.createChooser(shareIntent, "Share verse image"))
                        autoTagSelected(selected)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        android.widget.Toast.makeText(
                            context, "Could not prepare the verse image to share.", android.widget.Toast.LENGTH_SHORT
                        ).show()
                    } finally {
                        exitSelection()
                    }
                }
            }
        )
    }
}

/**
 * Bottom-sheet-style action menu shown on long-press of a verse.
 * "Share as text" and "Share as image" both share immediately without
 * requiring the verse to be tagged first — if [Prefs.autoTagOnShare] is on
 * (default), the verse also gets filed under a "Shared" tag afterward so it's
 * easy to find again; that behavior is a Settings toggle, not forced.
 */
@Composable
private fun VerseActionMenu(
    verse: Verse,
    studyRepository: StudyRepository,
    prefs: Prefs,
    onDismiss: () -> Unit,
    onTag: () -> Unit,
    onStudy: () -> Unit,
    onInspectWords: () -> Unit,
    onExploreCrossReferences: () -> Unit,
    onStartSelection: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showThemePicker by remember { mutableStateOf(false) }
    var exportDraft by remember { mutableStateOf<ExportDraft?>(null) }

    suspend fun autoTagIfEnabled() {
        if (!prefs.autoTagOnShare) return
        val sharedTag = studyRepository.getOrCreateTag("Shared", "#6B4A8B")
        studyRepository.saveTagAssignment(StudyTargetInput.fromVerse(verse), sharedTag.id)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${verse.book} ${verse.chapter}:${verse.verse}") },
        text = {
            Column {
                Text(
                    verse.text,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 16.dp)
                )
                TextButton(
                    onClick = {
                        val textToShare = "\"${verse.text}\"\n— ${verse.book} ${verse.chapter}:${verse.verse}"
                        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(android.content.Intent.EXTRA_TEXT, textToShare)
                        }
                        context.startActivity(android.content.Intent.createChooser(intent, "Share verse"))
                        scope.launch { autoTagIfEnabled() }
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Share as text")
                }
                TextButton(
                    onClick = { showThemePicker = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Share as image")
                }
                TextButton(
                    onClick = { onStartSelection() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.DoneAll, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Select multiple…")
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                TextButton(onClick = { onStudy() }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Bookmark, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save to Library / Study…")
                }
                TextButton(onClick = { onInspectWords() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Inspect words in this verse")
                }
                TextButton(onClick = { onExploreCrossReferences() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Explore cross-references")
                }
                TextButton(onClick = { onTag() }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Label, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Tag / classify…")
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (showThemePicker) {
        ThemePickerDialog(
            onDismiss = { showThemePicker = false; onDismiss() },
            onPick = { theme ->
                exportDraft = ExportDraft(
                    items = listOf(VerseCardItem("— ${verse.book} ${verse.chapter}:${verse.verse}", verse.text)),
                    note = "",
                    tagLabel = "",
                    theme = theme
                )
                showThemePicker = false
            }
        )
    }

    exportDraft?.let { draft ->
        EditableExportDialog(
            draft = draft,
            onDismiss = { exportDraft = null; onDismiss() },
            onExport = { edited ->
                exportDraft = null
                onDismiss()
                scope.launch {
                    try {
                        val uri = withContext(Dispatchers.IO) {
                            ImageCardExporter.exportToCache(
                                context, edited.items, edited.note, edited.tagLabel,
                                edited.theme, edited.font, edited.align
                            )
                        }
                        val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "image/png"
                            putExtra(android.content.Intent.EXTRA_STREAM, uri)
                            clipData = android.content.ClipData.newUri(
                                context.contentResolver, "VerseWeb verse image", uri
                            )
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(android.content.Intent.createChooser(shareIntent, "Share verse image"))
                        autoTagIfEnabled()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        android.widget.Toast.makeText(
                            context, "Could not prepare the verse image to share.", android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookChapterPicker(
    books: List<BookMeta>,
    onDismiss: () -> Unit,
    onSelect: (bookIndex: Int, chapter: Int) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.fillMaxHeight(0.92f)) {
        var pickerQuery by remember { mutableStateOf("") }
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = pickerQuery,
                onValueChange = { pickerQuery = it },
                placeholder = { Text("Filter books…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            )
            SearchPanel(
                query = pickerQuery,
                books = books,
                searchResults = emptyList(),
                referenceMatch = null,
                onNavigate = { bIdx, ch, _ -> onSelect(bIdx, ch); onDismiss() },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/** Returns the letter/number token under a ClickableText character offset. */
private fun wordAtOffset(text: String, offset: Int): String? {
    if (offset < 0 || offset >= text.length) return null
    return Regex("[\\p{L}\\p{N}]+")
        .findAll(text)
        .firstOrNull { offset in it.range }
        ?.value
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WordListSheet(
    verse: Verse,
    onDismiss: () -> Unit,
    onSelectWord: (String) -> Unit
) {
    val words = remember(verse.text) {
        Regex("[\\p{L}\\p{N}]+")
            .findAll(verse.text)
            .map { it.value }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .toList()
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text("Words in ${verse.book} ${verse.chapter}:${verse.verse}", style = MaterialTheme.typography.titleLarge)
            Text(
                "Choose a word to inspect its use in Scripture.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
            )
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(words, key = { it.lowercase(Locale.ROOT) }) { word ->
                    TextButton(
                        onClick = { onSelectWord(word) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(word, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WordInspectorSheet(
    verse: Verse,
    word: String,
    repository: BibleRepository,
    studyRepository: StudyRepository,
    onDismiss: () -> Unit,
    onOpenOccurrence: (Verse) -> Unit
) {
    val scope = rememberCoroutineScope()
    var results by remember { mutableStateOf<List<Verse>>(emptyList()) }
    var totalCount by remember { mutableStateOf(0) }
    var isSearching by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var isSavingWord by remember(verse.passageKey, word) { mutableStateOf(false) }
    var saveWordError by remember(verse.passageKey, word) { mutableStateOf<String?>(null) }
    val surfaceWordTarget = remember(verse.passageKey, word) {
        StudyTargetInput.fromSurfaceWord(verse, word)
    }
    val isWordSaved by studyRepository.bookmarkExistsFlow(surfaceWordTarget.targetKey)
        .collectAsState(initial = false)

    fun loadOccurrences(loadMore: Boolean) {
        if (isSearching) return
        scope.launch {
            isSearching = true
            searchError = null
            try {
                val offset = if (loadMore) results.size else 0
                val page = repository.searchVerses(word, limit = 100, offset = offset)
                results = if (loadMore) results + page.verses else page.verses
                totalCount = page.totalCount
                hasSearched = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                searchError = failure.message ?: "Could not search this word."
            } finally {
                isSearching = false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text(word, style = MaterialTheme.typography.headlineSmall)
            Text(
                "${verse.book} ${verse.chapter}:${verse.verse}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.secondary
            )
            Text(
                verse.text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp, bottom = 12.dp)
            )
            Text(
                "This is the word as printed in the selected Bible text. No verified lexical resource is installed, so VerseWeb cannot yet provide an original-language lemma, Strong's number, or lexical definition.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                enabled = !isSavingWord && !isWordSaved,
                onClick = {
                    scope.launch {
                        isSavingWord = true
                        saveWordError = null
                        try {
                            studyRepository.addBookmark(surfaceWordTarget)
                        } catch (failure: Exception) {
                            saveWordError = failure.message ?: "Could not save this word."
                        } finally {
                            isSavingWord = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    when {
                        isWordSaved -> "Saved to Library"
                        isSavingWord -> "Saving…"
                        else -> "Save word to Library"
                    }
                )
            }
            saveWordError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
            }
            Button(
                enabled = !isSearching && !hasSearched,
                onClick = { loadOccurrences(loadMore = false) },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
            ) {
                Text(if (isSearching) "Searching…" else "Find occurrences in Scripture")
            }
            searchError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
            }
            if (hasSearched) {
                Text(
                    "Showing ${results.size} of ${totalCount} matching passages.",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                )
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(results, key = { it.passageKey }) { result ->
                        TextButton(
                            onClick = { onOpenOccurrence(result) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Text("${result.book} ${result.chapter}:${result.verse}")
                                Text(
                                    result.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2
                                )
                            }
                        }
                    }
                }
                if (results.size < totalCount) {
                    TextButton(
                        onClick = { loadOccurrences(loadMore = true) },
                        enabled = !isSearching,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isSearching) "Loading…" else "Load 100 more")
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CrossReferenceSheet(
    verse: Verse,
    repository: BibleRepository,
    onDismiss: () -> Unit,
    onOpenReference: (CrossReferenceView) -> Unit
) {
    val references by repository.crossReferencesForPassage(verse.passageKey)
        .collectAsState(initial = emptyList())
    val groups = remember(references) {
        references.groupBy { it.sourceNodeKey }.toList()
    }
    val packStatus by CrossReferenceLoadState.status.collectAsState()
    val uriHandler = LocalUriHandler.current
    val sourceRecord = references.firstOrNull()
    var showProvenanceDetails by remember(sourceRecord?.sourceNodeKey) {
        mutableStateOf(false)
    }
    // The list remains the default, predictable reading experience. Graph is an
    // optional one-hop view for this exact passage, not a force-layout of the
    // entire 305k-edge dataset.
    var showGraph by rememberSaveable(verse.passageKey) { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Text("Cross-references", style = MaterialTheme.typography.titleLarge)
            Text(
                "${verse.book} ${verse.chapter}:${verse.verse}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
            )
            Text(
                "These are source-authored, TSK-derived associations. They are not AI-generated interpretations.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            if (references.isEmpty()) {
                val message = when (packStatus.phase) {
                    CrossReferencePackPhase.INSTALLED ->
                        "The installed dataset has no source records for this passage."
                    CrossReferencePackPhase.DOWNLOADING,
                    CrossReferencePackPhase.VERIFYING,
                    CrossReferencePackPhase.INSTALLING ->
                        "The cross-reference resource is being installed. You can keep reading while it finishes."
                    else ->
                        "The optional KJV cross-reference pack is not installed. Install it from Explore to browse these relationships offline."
                }
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !showGraph,
                        onClick = { showGraph = false },
                        label = { Text("List") }
                    )
                    FilterChip(
                        selected = showGraph,
                        onClick = { showGraph = true },
                        label = { Text("Graph") }
                    )
                }
                if (showGraph) {
                    CrossReferenceGraphPreview(
                        centerLabel = "${verse.book} ${verse.chapter}:${verse.verse}",
                        groups = groups
                    )
                    Text(
                        "Each phrase node is anchored to this passage; arrows show the dataset's directed links to cited passages. The diagram is deliberately bounded, while the full source-grouped list remains available below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                        items(groups, key = { it.first }) { (_, group) ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                Text(group.first().anchorPhrase, style = MaterialTheme.typography.titleSmall)
                                group.forEach { reference ->
                                    TextButton(
                                        onClick = { onOpenReference(reference) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(reference.targetReference, modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                } else {
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp)
                    ) {
                        items(groups, key = { it.first }) { (_, group) ->
                            val groupRecord = group.first()
                            val groupLine = groupRecord.sourceKey
                                .substringAfter("tsv-line:", "")
                                .toIntOrNull()
                            val groupSourceUrl = if (groupLine != null) {
                                "${groupRecord.sourceRecordLocator}#L$groupLine"
                            } else {
                                groupRecord.sourceRecordLocator
                            }
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(
                                    groupRecord.anchorPhrase,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    "Source phrase label",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(
                                    onClick = { uriHandler.openUri(groupSourceUrl) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        if (groupLine != null) "Source record · line $groupLine"
                                        else "Open source record"
                                    )
                                }
                                group.forEach { reference ->
                                    TextButton(
                                        onClick = { onOpenReference(reference) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            reference.targetReference,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }

            Text(
                "Phrase labels are not guaranteed to be exact text spans in this KJV edition. Reference ranges retain their full label and open at the first verse.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
            sourceRecord?.let { record ->
                Text(
                    "${record.sourceName} · ${record.licenseId ?: "Licence not stated"} · release ${record.sourceRevision?.take(8) ?: "unknown"}",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 8.dp)
                )
                record.sourceUrl?.let { sourceUrl ->
                    TextButton(
                        onClick = { uriHandler.openUri(sourceUrl) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Open source repository")
                    }
                }
                record.licenseUrl?.let { licenseUrl ->
                    TextButton(
                        onClick = { uriHandler.openUri(licenseUrl) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("View CC BY 4.0 licence")
                    }
                }
                TextButton(
                    onClick = { showProvenanceDetails = !showProvenanceDetails },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (showProvenanceDetails) "Hide provenance details" else "Show provenance details")
                }
                if (showProvenanceDetails) {
                    val relationshipLabel = record.relationshipType
                        .replace('_', ' ')
                        .replaceFirstChar { it.uppercase() }
                    val directionLabel = record.directionality.replaceFirstChar { it.uppercase() }
                    Text(
                        "Relationship: $directionLabel $relationshipLabel",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "Provenance class: ${record.provenanceClass.replace('_', ' ')}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    record.attribution?.let { attribution ->
                        Text(
                            "Attribution: $attribution",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    record.derivationMethod?.let { method ->
                        Text(
                            "Derivation: $method",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    record.limitations?.let { limitations ->
                        Text(
                            "Limitations:\n$limitations",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}


/**
 * Bounded, source-faithful passage graph. The selected passage anchors phrase
 * nodes; directed dataset edges run from each phrase node to cited passages.
 * The full source-grouped list remains the accessible interaction surface.
 */
@Composable
private fun CrossReferenceGraphPreview(
    centerLabel: String,
    groups: List<Pair<String, List<CrossReferenceView>>>
) {
    val primary = MaterialTheme.colorScheme.primary
    val phraseNode = MaterialTheme.colorScheme.secondaryContainer
    val targetNode = MaterialTheme.colorScheme.tertiaryContainer
    val edge = MaterialTheme.colorScheme.outlineVariant
    val centerForeground = MaterialTheme.colorScheme.onPrimary
    // Prepare the bounded draw model when source data changes, not inside
    // Canvas draw callbacks. Repeated distinctBy/toList work during redraws
    // creates avoidable garbage on low-memory devices.
    val visibleGroups = remember(groups) {
        groups.take(4).map { (sourceKey, group) ->
            sourceKey to group.distinctBy { it.targetReference }.take(2)
        }
    }
    val visibleTargetCount = visibleGroups.sumOf { (_, targets) -> targets.size }
    Column(Modifier.fillMaxWidth()) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(224.dp)
                .semantics {
                    contentDescription =
                        "Passage graph for $centerLabel with ${visibleGroups.size} phrase groups and $visibleTargetCount directed destinations."
                }
        ) {
            val center = Offset(size.width / 2f, 24.dp.toPx())
            val margin = 38.dp.toPx()
            val groupY = size.height * 0.46f
            val targetY = size.height * 0.86f
            val arrowLength = 7.dp.toPx()
            val arrowHalfWidth = 4.dp.toPx()

            visibleGroups.forEachIndexed { index, (_, group) ->
                val groupX = if (visibleGroups.size == 1) {
                    size.width / 2f
                } else {
                    margin + index * (size.width - margin * 2f) / (visibleGroups.size - 1)
                }
                val phrasePoint = Offset(groupX, groupY)

                // This connector denotes the phrase's passage anchor. It is
                // intentionally distinct from the directed resource edge.
                drawLine(edge, center, phrasePoint, strokeWidth = 1.5.dp.toPx())
                drawCircle(phraseNode, radius = 13.dp.toPx(), center = phrasePoint)

                targets.forEachIndexed { targetIndex, reference ->
                    val spread = (targetIndex - (targets.size - 1) / 2f) * 28.dp.toPx()
                    val targetPoint = Offset(
                        x = (groupX + spread).coerceIn(18.dp.toPx(), size.width - 18.dp.toPx()),
                        y = targetY
                    )
                    drawLine(edge, phrasePoint, targetPoint, strokeWidth = 1.5.dp.toPx())
                    if (reference.directionality == "directed") {
                        val dx = targetPoint.x - phrasePoint.x
                        val dy = targetPoint.y - phrasePoint.y
                        val length = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
                        val ux = dx / length
                        val uy = dy / length
                        val base = Offset(
                            targetPoint.x - ux * arrowLength,
                            targetPoint.y - uy * arrowLength
                        )
                        val perpendicularX = -uy * arrowHalfWidth
                        val perpendicularY = ux * arrowHalfWidth
                        drawLine(
                            edge,
                            base,
                            Offset(base.x + perpendicularX, base.y + perpendicularY),
                            strokeWidth = 1.5.dp.toPx()
                        )
                        drawLine(
                            edge,
                            base,
                            Offset(base.x - perpendicularX, base.y - perpendicularY),
                            strokeWidth = 1.5.dp.toPx()
                        )
                    }
                    drawCircle(targetNode, radius = 9.dp.toPx(), center = targetPoint)
                }
            }
            drawCircle(primary, radius = 19.dp.toPx(), center = center)
            drawCircle(centerForeground, radius = 4.dp.toPx(), center = center)
        }
        Text(
            centerLabel,
            style = MaterialTheme.typography.labelLarge,
            color = primary,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
        Text(
            "${visibleGroups.size} phrase groups · $visibleTargetCount directed destinations shown",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 2.dp)
        )
    }
}
