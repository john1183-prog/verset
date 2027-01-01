package com.johndev.verset.ui.navigation

import android.util.Log
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.johndev.verset.CrashDiagnostics
import com.johndev.verset.data.Prefs
import com.johndev.verset.data.StudyBackupManager
import com.johndev.verset.repository.BibleRepository
import com.johndev.verset.repository.StudyRepository
import com.johndev.verset.ui.screens.ExploreScreen
import com.johndev.verset.ui.screens.LibraryScreen
import com.johndev.verset.ui.screens.MyStudyScreen
import com.johndev.verset.ui.screens.ReaderScreen
import com.johndev.verset.ui.screens.ScriptureSearchScreen
import com.johndev.verset.ui.screens.SettingsScreen
import com.johndev.verset.ui.screens.parseReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val NAVIGATION_DIAGNOSTIC_TAG = "VerseWebNavigation"

private data class Tab(
    val route: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

private val tabs = listOf(
    Tab("explore", "Explore", Icons.Filled.Explore),
    Tab("reader", "Read", Icons.Filled.MenuBook),
    Tab("library", "Library", Icons.Filled.LibraryBooks),
    Tab("my_study", "My Study", Icons.Filled.Bookmark)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VersetNavGraph(
    repository: BibleRepository,
    studyRepository: StudyRepository,
    prefs: Prefs,
    backupManager: StudyBackupManager,
    onDarkModeChange: (follow: Boolean, dark: Boolean) -> Unit
) {
    val navController: NavHostController = rememberNavController()
    val context = LocalContext.current
    val books by repository.booksFlow().collectAsState(initial = emptyList())
    // A jump can be queued by Explore, Search or Library immediately before
    // Reader becomes the active destination. Save its primitive components so
    // Activity/process recreation cannot silently discard that navigation intent.
    var pendingJumpBookIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var pendingJumpChapter by rememberSaveable { mutableStateOf<Int?>(null) }
    var pendingJumpVerse by rememberSaveable { mutableStateOf<Int?>(null) }
    var pendingJumpWord by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingJump = if (pendingJumpBookIndex != null && pendingJumpChapter != null) {
        pendingJumpBookIndex!! to pendingJumpChapter!!
    } else {
        null
    }
    val scope = rememberCoroutineScope()
    var resumePromptChecked by rememberSaveable { mutableStateOf(false) }
    var resumeSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    var resumeActionError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (!resumePromptChecked) {
            val latestResumable = studyRepository.sessionsFlow().first()
                .filter { it.status == "active" || it.status == "paused" }
                .maxByOrNull { it.updatedAt }
            resumeSessionId = latestResumable?.sessionId
            resumePromptChecked = true
        }
    }

    fun openReader(bookIndex: Int, chapter: Int, verse: Int? = null, surfaceWord: String? = null) {
        pendingJumpBookIndex = bookIndex
        pendingJumpChapter = chapter
        pendingJumpVerse = verse
        pendingJumpWord = surfaceWord
        CrashDiagnostics.recordBreadcrumb(context, "navigation-request:reader", persist = false)
        Log.i(NAVIGATION_DIAGNOSTIC_TAG, "Navigation requested: reader")
        navController.navigate("reader") {
            popUpTo("reader") { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val selectedRoute = when (currentRoute) {
        "reader" -> "reader"
        "library" -> "library"
        "my_study" -> "my_study"
        else -> "explore"
    }

    // Keep a small, content-free route breadcrumb in local diagnostics and Logcat.
    // Historical Android process-exit records often have no stack trace, so this
    // identifies the last navigation request without recording Scripture or study data.
    LaunchedEffect(currentRoute) {
        CrashDiagnostics.recordBreadcrumb(context, "destination:${currentRoute ?: "unknown"}")
        Log.i(NAVIGATION_DIAGNOSTIC_TAG, "Destination changed: ${currentRoute ?: "unknown"}")
    }

    Scaffold(
        topBar = {
            when (currentRoute) {
                "reader" -> Unit
                "search" -> TopAppBar(
                    title = { Text("Search Scripture") },
                    navigationIcon = {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
                "settings" -> TopAppBar(
                    title = { Text("Settings") },
                    navigationIcon = {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            CrashDiagnostics.recordBreadcrumb(context, "navigation-request:search", persist = false)
                            Log.i(NAVIGATION_DIAGNOSTIC_TAG, "Navigation requested: search from settings")
                            navController.navigate("search") { launchSingleTop = true }
                        }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search Scripture")
                        }
                    }
                )
                else -> TopAppBar(
                    title = {
                        Text(
                            when (currentRoute) {
                                "library" -> "Library"
                                "my_study" -> "My Study"
                                else -> "Explore"
                            }
                        )
                    },
                    actions = {
                        IconButton(onClick = {
                            CrashDiagnostics.recordBreadcrumb(context, "navigation-request:search")
                            Log.i(NAVIGATION_DIAGNOSTIC_TAG, "Navigation requested: search")
                            navController.navigate("search") { launchSingleTop = true }
                        }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search Scripture")
                        }
                        IconButton(onClick = {
                            CrashDiagnostics.recordBreadcrumb(context, "navigation-request:settings", persist = false)
                            Log.i(NAVIGATION_DIAGNOSTIC_TAG, "Navigation requested: settings")
                            navController.navigate("settings") { launchSingleTop = true }
                        }) {
                            Icon(Icons.Filled.Settings, contentDescription = "Settings")
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (tabs.any { it.route == currentRoute }) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            modifier = Modifier.testTag("navigation-tab-${tab.route}"),
                            selected = selectedRoute == tab.route,
                            onClick = {
                                CrashDiagnostics.recordBreadcrumb(context, "navigation-request:${tab.route}", persist = false)
                                Log.i(NAVIGATION_DIAGNOSTIC_TAG, "Navigation requested: ${tab.route}")
                                navController.navigate(tab.route) {
                                    popUpTo("reader") { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = "reader",
            modifier = Modifier.padding(padding)
        ) {
            composable("explore") {
                ExploreScreen(repository = repository, books = books) { bookIndex, chapter, verse ->
                    openReader(bookIndex, chapter, verse)
                }
            }
            composable("reader") {
                ReaderScreen(
                    repository = repository,
                    books = books,
                    studyRepository = studyRepository,
                    prefs = prefs,
                    jumpTarget = pendingJump,
                    jumpVerse = pendingJumpVerse,
                    jumpWord = pendingJumpWord,
                    onOpenGlobalSearch = {
                        CrashDiagnostics.recordBreadcrumb(context, "navigation-request:search", persist = false)
                        Log.i(NAVIGATION_DIAGNOSTIC_TAG, "Navigation requested: search from reader")
                        navController.navigate("search") { launchSingleTop = true }
                    },
                    onJumpConsumed = {
                        pendingJumpBookIndex = null
                        pendingJumpChapter = null
                        pendingJumpVerse = null
                        pendingJumpWord = null
                    }
                )
            }
            composable("library") {
                LibraryScreen(
                    repository = studyRepository,
                    bibleRepository = repository,
                    onOpenReference = { reference ->
                        parseReference(reference, books)?.let { match ->
                            openReader(match.book.bookIndex, match.chapter, match.verse)
                        }
                    },
                    onOpenBookmark = { reference, surfaceWord ->
                        parseReference(reference, books)?.let { match ->
                            openReader(match.book.bookIndex, match.chapter, match.verse, surfaceWord)
                        }
                    },
                    onOpenChapter = { bookIndex, chapter ->
                        openReader(bookIndex, chapter)
                    }
                )
            }
            composable("my_study") {
                MyStudyScreen(studyRepository) { reference ->
                    parseReference(reference, books)?.let { match ->
                        openReader(match.book.bookIndex, match.chapter, match.verse)
                    }
                }
            }
            composable("search") {
                ScriptureSearchScreen(repository) { bookIndex, chapter, verse ->
                    openReader(bookIndex, chapter, verse)
                }
            }
            composable("settings") {
                SettingsScreen(
                    prefs = prefs,
                    backupManager = backupManager,
                    onDarkModeChange = onDarkModeChange
                )
            }
        }
            if (resumePromptChecked && resumeSessionId != null) {
                val candidate = resumeSessionId
                AlertDialog(
                    onDismissRequest = { },
                    title = { Text("Resume your last study?") },
                    text = {
                        androidx.compose.foundation.layout.Column {
                            Text("Continue the previous session, or start a fresh reading session.")
                            resumeActionError?.let {
                                Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error)
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                candidate?.let { sessionId ->
                                    scope.launch {
                                        resumeActionError = null
                                        try {
                                            studyRepository.resumeSession(sessionId)
                                            val session = studyRepository.sessionsFlow().first()
                                                .firstOrNull { it.sessionId == sessionId }
                                            val reference = session?.currentReference
                                                ?: studyRepository.sessionTargetsFlow(sessionId).first().firstOrNull()?.referenceSnapshot
                                            val match = reference?.let {
                                                val availableBooks = repository.booksFlow().first { it.isNotEmpty() }
                                                parseReference(it, availableBooks)
                                            }
                                            resumeSessionId = null
                                            if (match != null) {
                                                openReader(match.book.bookIndex, match.chapter, match.verse)
                                            } else {
                                                navController.navigate("my_study") {
                                                    popUpTo("reader") { saveState = true }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            }
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (failure: Exception) {
                                            resumeActionError = failure.message ?: "Could not resume the study session."
                                        }
                                    }
                                }
                            }
                        ) { Text("Continue previous session") }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = {
                                candidate?.let { sessionId ->
                                    scope.launch {
                                        try {
                                            val session = studyRepository.sessionsFlow().first()
                                                .firstOrNull { it.sessionId == sessionId }
                                            if (session?.status == "active") {
                                                studyRepository.pauseSession(sessionId)
                                            }
                                            resumeSessionId = null
                                            resumeActionError = null
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (failure: Exception) {
                                            resumeActionError = failure.message ?: "Could not start fresh."
                                        }
                                    }
                                } ?: run { resumeSessionId = null }
                            }
                        ) { Text("Start fresh") }
                    }
                )
            }

    }
}
