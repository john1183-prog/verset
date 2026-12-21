package com.johndev.verset.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johndev.verset.data.Verse
import com.johndev.verset.repository.StudyRepository
import com.johndev.verset.repository.StudyTargetInput
import kotlinx.coroutines.launch

/**
 * Adds one passage to personal study destinations. Every operation is anchored
 * to the passage's edition/reference-scheme stable key, never its UI row ID.
 */
@Composable
fun PassageStudyDialog(
    verse: Verse,
    repository: StudyRepository,
    onDismiss: () -> Unit
) {
    val target = remember(verse.passageKey) { StudyTargetInput.fromVerse(verse) }
    val bookmarks by repository.bookmarksFlow().collectAsState(initial = emptyList())
    val collections by repository.collectionsFlow().collectAsState(initial = emptyList())
    val sessions by repository.sessionsFlow().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var collectionName by remember { mutableStateOf("") }
    var sessionTitle by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }
    var noteTitle by remember { mutableStateOf("") }
    var noteBody by remember { mutableStateOf("") }
    var highlightColor by remember { mutableStateOf("#FFF176") }
    val highlights by repository.highlightsFlow().collectAsState(initial = emptyList())
    val existingFullVerseHighlight = highlights.firstOrNull {
        it.targetKey == target.targetKey &&
            it.selectedText == verse.text &&
                (
                    (it.startOffset == 0 && it.endOffset == verse.text.length) ||
                        (it.startOffset == null && it.endOffset == null)
                )
    }
    LaunchedEffect(existingFullVerseHighlight?.highlightId) {
        existingFullVerseHighlight?.let { highlightColor = it.colorHex }
    }

    val isBookmarked = bookmarks.any { it.targetKey == target.targetKey }
    val openSessions = sessions.filter { it.status == "active" || it.status == "paused" }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save ${verse.book} ${verse.chapter}:${verse.verse}") },
        text = {
            Column(
                Modifier.fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp)
            ) {
                Text(
                    verse.text,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                Text("Passage note", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = noteTitle,
                    onValueChange = { noteTitle = it },
                    label = { Text("Note title (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = noteBody,
                    onValueChange = { noteBody = it },
                    label = { Text("Write a note about this passage") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    enabled = noteTitle.isNotBlank() || noteBody.isNotBlank(),
                    onClick = {
                        scope.launch {
                            try {
                                repository.createNote(target, title = noteTitle, body = noteBody)
                                feedback = "Note saved and linked to ${verse.book} ${verse.chapter}:${verse.verse}."
                                noteTitle = ""
                                noteBody = ""
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                feedback = failure.message ?: "Could not save passage note."
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Save passage note") }

                Text("Highlight entire verse", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "#FFF176" to "Yellow",
                        "#A5D6A7" to "Green",
                        "#90CAF9" to "Blue"
                    ).forEach { (color, label) ->
                        FilterChip(
                            selected = highlightColor == color,
                            onClick = { highlightColor = color },
                            label = { Text(label) }
                        )
                    }
                }
                TextButton(
                    onClick = {
                        scope.launch {
                            try {
                                val existing = existingFullVerseHighlight
                                if (existing == null) {
                                    repository.addHighlight(
                                        target = target,
                                        selectedText = verse.text,
                                        startOffset = 0,
                                        endOffset = verse.text.length,
                                        colorHex = highlightColor
                                    )
                                    feedback = "Verse highlighted."
                                } else {
                                    repository.updateHighlight(
                                        highlightId = existing.highlightId,
                                        selectedText = verse.text,
                                        startOffset = 0,
                                        endOffset = verse.text.length,
                                        colorHex = highlightColor
                                    )
                                    feedback = "Verse highlight updated."
                                }
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                feedback = failure.message ?: "Could not save verse highlight."
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (existingFullVerseHighlight == null) "Highlight verse" else "Update highlight")
                }

                Text("Bookmark", style = MaterialTheme.typography.titleSmall)
                TextButton(
                    onClick = {
                        scope.launch {
                            try {
                                if (isBookmarked) repository.removeBookmark(target.targetKey)
                                else repository.addBookmark(target, "Saved passage")
                                feedback = if (isBookmarked) "Bookmark removed." else "Passage bookmarked."
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                feedback = failure.message ?: "Could not update bookmark."
                            }
                        }
                    }
                ) {
                    Text(if (isBookmarked) "Remove bookmark" else "Add bookmark")
                }

                Text("Add to a collection", style = MaterialTheme.typography.titleSmall)
                if (collections.isEmpty()) {
                    Text("You haven't created a collection yet.", style = MaterialTheme.typography.bodySmall)
                } else {
                    collections.forEach { collection ->
                        TextButton(
                            onClick = {
                                scope.launch {
                                    try {
                                        val added = repository.addToCollection(collection.collectionId, target)
                                        feedback = if (added) {
                                            "Added to ${collection.name}."
                                        } else {
                                            "Passage is already in ${collection.name}."
                                        }
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        feedback = failure.message ?: "Could not update collection."
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${collection.name} · ${collection.itemCount} items")
                        }
                    }
                }
                OutlinedTextField(
                    value = collectionName,
                    onValueChange = { collectionName = it },
                    label = { Text("New collection name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    enabled = collectionName.isNotBlank(),
                    onClick = {
                        val name = collectionName.trim()
                        scope.launch {
                            try {
                                val added = repository.createCollectionWithTarget(name, target)
                                feedback = if (added) {
                                    "Passage added to $name."
                                } else {
                                    "Passage is already in $name."
                                }
                                collectionName = ""
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                feedback = failure.message ?: "Could not create collection."
                            }
                        }
                    }
                ) { Text("Create collection and add passage") }

                Text("Add to a study session", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                if (openSessions.isEmpty()) {
                    Text("There are no active or paused sessions.", style = MaterialTheme.typography.bodySmall)
                } else {
                    openSessions.forEach { session ->
                        TextButton(
                            onClick = {
                                scope.launch {
                                    try {
                                        val added = repository.addTargetToSession(session.sessionId, target)
                                        feedback = if (added) "Added to ${session.title}." else "Passage is already in ${session.title}."
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        feedback = failure.message ?: "Could not update study session."
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${session.title} · ${session.targetCount} passages")
                        }
                    }
                }
                OutlinedTextField(
                    value = sessionTitle,
                    onValueChange = { sessionTitle = it },
                    label = { Text("New study session title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = {
                        scope.launch {
                            try {
                                repository.createSession(
                                    title = sessionTitle.trim().ifEmpty { "Untitled study" },
                                    initialTarget = target
                                )
                                feedback = "New study session created with this passage."
                                sessionTitle = ""
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                feedback = failure.message ?: "Could not create study session."
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Start a new session with this passage") }

                feedback?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}
