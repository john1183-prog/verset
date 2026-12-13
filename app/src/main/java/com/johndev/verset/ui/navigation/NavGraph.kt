package com.johndev.verset.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.johndev.verset.data.Prefs
import com.johndev.verset.repository.BibleRepository
import com.johndev.verset.repository.StudyRepository
import com.johndev.verset.ui.screens.ExploreScreen
import com.johndev.verset.ui.screens.LibraryScreen
import com.johndev.verset.ui.screens.MyStudyScreen
import com.johndev.verset.ui.screens.ReaderScreen
import com.johndev.verset.ui.screens.ScriptureSearchScreen
import com.johndev.verset.ui.screens.SettingsScreen
import com.johndev.verset.ui.screens.parseReference

private data class Tab(
    val route: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

private val tabs = listOf(
    Tab("explore", "Explore", Icons.Filled.Explore),
    Tab("reader", "Read", Icons.Filled.MenuBook),
    Tab("library", "Library", Icons.Filled.LibraryBooks),
    Tab("my_study", "My Study", Icons.Filled.MenuBook)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VersetNavGraph(
    repository: BibleRepository,
    studyRepository: StudyRepository,
    prefs: Prefs,
    onDarkModeChange: (follow: Boolean, dark: Boolean) -> Unit
) {
    val navController: NavHostController = rememberNavController()
    val books by repository.booksFlow().collectAsState(initial = emptyList())
    var pendingJump by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var pendingJumpVerse by remember { mutableStateOf<Int?>(null) }

    fun openReader(bookIndex: Int, chapter: Int, verse: Int? = null) {
        pendingJump = bookIndex to chapter
        pendingJumpVerse = verse
        navController.navigate("reader") {
            popUpTo("explore") { saveState = true }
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
                            navController.navigate("search") { launchSingleTop = true }
                        }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search Scripture")
                        }
                        IconButton(onClick = {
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
                            selected = selectedRoute == tab.route,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo("explore") { saveState = true }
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
            startDestination = "explore",
            modifier = Modifier.padding(padding)
        ) {
            composable("explore") {
                ExploreScreen(repository) { bookIndex -> openReader(bookIndex, 1) }
            }
            composable("reader") {
                ReaderScreen(
                    repository = repository,
                    studyRepository = studyRepository,
                    prefs = prefs,
                    jumpTarget = pendingJump,
                    jumpVerse = pendingJumpVerse,
                    onOpenGlobalSearch = {
                        navController.navigate("search") { launchSingleTop = true }
                    },
                    onJumpConsumed = {
                        pendingJump = null
                        pendingJumpVerse = null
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
                    onDarkModeChange = onDarkModeChange
                )
            }
        }
    }
}
