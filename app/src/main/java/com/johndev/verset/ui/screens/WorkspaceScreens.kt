package com.johndev.verset.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkRemove
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johndev.verset.data.BookMeta
import com.johndev.verset.repository.BibleRepository
import com.johndev.verset.repository.StudyRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ExploreScreen(
    repository: BibleRepository,
    onOpenBook: (Int) -> Unit
) {
    val books by repository.booksFlow().collectAsState(initial = emptyList())

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text("Explore Scripture", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Browse the canon. Passage relationships will appear here as verified study resources are installed.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Text(
                    "OLD TESTAMENT",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
            items(books.filter { it.testament == "OT" }, key = { it.bookIndex }) { book ->
                BookListItem(book, onOpenBook)
            }
            item {
                Text(
                    "NEW TESTAMENT",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
            items(books.filter { it.testament == "NT" }, key = { it.bookIndex }) { book ->
                BookListItem(book, onOpenBook)
            }
        }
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
fun ScriptureSearchScreen(
    repository: BibleRepository,
    onOpenVerse: (bookIndex: Int, chapter: Int, verse: Int) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<com.johndev.verset.data.Verse>()) }
    var totalCount by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(query) {
        val normalized = query.trim()
        if (normalized.length < 2) {
            results = emptyList()
            totalCount = 0
            loading = false
            error = null
            return@LaunchedEffect
        }
        delay(250)
        loading = true
        error = null
        try {
            val result = repository.searchVerses(normalized, limit = 100)
            results = result.verses
            totalCount = result.totalCount
        } catch (failure: Exception) {
            results = emptyList()
            totalCount = 0
            error = failure.message ?: "Search failed."
        } finally {
            loading = false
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
        when {
            query.trim().length < 2 -> Text(
                "Search for a word, phrase or reference.",
                modifier = Modifier.padding(20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            loading -> Text("Searching…", modifier = Modifier.padding(20.dp))
            error != null -> Text(error!!, modifier = Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error)
            results.isEmpty() -> Text("No matching passages.", modifier = Modifier.padding(20.dp))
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
                }
            }
        }
    }
}

@Composable
fun LibraryScreen(
    repository: StudyRepository,
    onOpenReference: (String) -> Unit
) {
    val bookmarks by repository.bookmarksFlow().collectAsState(initial = emptyList())
    val highlights by repository.highlightsFlow().collectAsState(initial = emptyList())
    val collections by repository.collectionsFlow().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var showCreateCollection by remember { mutableStateOf(false) }
    var collectionName by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        Text("Library", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(20.dp))
        TabRow(selectedTabIndex = selectedTab) {
            listOf("Bookmarks", "Highlights", "Collections").forEachIndexed { index, label ->
                Tab(selected = selectedTab == index, onClick = { selectedTab = index }, text = { Text(label) })
            }
        }
        when (selectedTab) {
            0 -> if (bookmarks.isEmpty()) EmptyLibraryMessage("Saved passages will appear here.") else LazyColumn {
                items(bookmarks, key = { it.bookmarkId }) { item ->
                    androidx.compose.material3.ListItem(
                        headlineContent = { Text(item.referenceSnapshot) },
                        supportingContent = { item.textSnapshot?.let { Text(it, maxLines = 2) } },
                        modifier = Modifier.clickable { onOpenReference(item.referenceSnapshot) },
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
            else -> {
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
                            trailingContent = {
                                IconButton(onClick = { scope.launch { repository.deleteCollection(item.collectionId) } }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete collection")
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showCreateCollection) {
        AlertDialog(
            onDismissRequest = { showCreateCollection = false },
            title = { Text("New collection") },
            text = {
                OutlinedTextField(
                    value = collectionName,
                    onValueChange = { collectionName = it },
                    label = { Text("Collection name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = collectionName.isNotBlank(),
                    onClick = {
                        scope.launch { repository.createCollection(collectionName) }
                        collectionName = ""
                        showCreateCollection = false
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateCollection = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun MyStudyScreen(repository: StudyRepository) {
    val notes by repository.notesFlow().collectAsState(initial = emptyList())
    val sessions by repository.sessionsFlow().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var showNewNote by remember { mutableStateOf(false) }
    var noteTitle by remember { mutableStateOf("") }
    var noteBody by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        Text("My Study", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(20.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Study sessions", style = MaterialTheme.typography.titleMedium)
            Button(onClick = { scope.launch { repository.createSession() } }) { Text("New session") }
        }
        if (sessions.isEmpty()) {
            Text("Your ongoing and completed study sessions will appear here.", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(sessions, key = { it.sessionId }) { session ->
                    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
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
                                IconButton(onClick = { scope.launch { repository.deleteSession(session.sessionId) } }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete session")
                                }
                            }
                        }
                    }
                }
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
                        supportingContent = { Text(note.body, maxLines = 3) },
                        trailingContent = {
                            IconButton(onClick = { scope.launch { repository.deleteNote(note.noteId) } }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete note")
                            }
                        }
                    )
                }
            }
        }
    }

    if (showNewNote) {
        AlertDialog(
            onDismissRequest = { showNewNote = false },
            title = { Text("New study note") },
            text = {
                Column {
                    OutlinedTextField(value = noteTitle, onValueChange = { noteTitle = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = noteBody, onValueChange = { noteBody = it }, label = { Text("Note") }, minLines = 3)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = noteTitle.isNotBlank() || noteBody.isNotBlank(),
                    onClick = {
                        scope.launch { repository.createNote(noteTitle, noteBody) }
                        noteTitle = ""
                        noteBody = ""
                        showNewNote = false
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
