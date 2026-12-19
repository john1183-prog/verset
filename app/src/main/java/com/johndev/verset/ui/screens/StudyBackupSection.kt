package com.johndev.verset.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.johndev.verset.data.StudyBackupManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun StudyBackupSection(manager: StudyBackupManager) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingRestore by remember { mutableStateOf<Uri?>(null) }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                working = true
                status = null
                error = false
                try {
                    val summary = withContext(Dispatchers.IO) {
                        val stream = context.contentResolver.openOutputStream(uri)
                            ?: error("Could not open the selected backup destination.")
                        stream.use(manager::exportTo)
                    }
                    status = "Backup saved: ${summary.totalRecords} personal-study records."
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = true
                    status = failure.message ?: "Backup could not be saved."
                } finally {
                    working = false
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        pendingRestore = uri
        status = null
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Back up notes, bookmarks, highlights, tags, collections, reading history, study sessions, personal relationships, workspace states and reading positions to a file. Scripture and verified resource packs are not included. Backup files are limited to 20 MB. The backup is an unencrypted JSON file; anyone who can open it can read your study data, so store it somewhere private.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { exportLauncher.launch("verseweb-study-backup.json") },
                enabled = !working,
                modifier = Modifier.weight(1f)
            ) { Text("Export study data") }
            OutlinedButton(
                onClick = { importLauncher.launch(arrayOf("application/json", "text/json", "application/octet-stream")) },
                enabled = !working,
                modifier = Modifier.weight(1f)
            ) { Text("Restore backup") }
        }
        if (working) CircularProgressIndicator()
        status?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
            )
        }
        Text(
            "Restore replaces the current personal-study data on this device, including notes, bookmarks, highlights, tags, collections, sessions, relationships, workspace states and reading positions. Export a fresh backup first if you need to keep the existing data.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
    }

    pendingRestore?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Replace personal study data?") },
            text = {
                Text("The selected backup will replace current notes, bookmarks, highlights, tags, collections, reading history, study sessions, personal relationships, workspace states and reading positions. Scripture resources will remain installed. Files larger than 20 MB are rejected. This cannot be undone.")
            },
            confirmButton = {
                TextButton(
                    enabled = !working,
                    onClick = {
                        pendingRestore = null
                        scope.launch {
                            working = true
                            status = null
                            error = false
                            try {
                                val summary = withContext(Dispatchers.IO) {
                                    val stream = context.contentResolver.openInputStream(uri)
                                        ?: error("Could not open the selected backup file.")
                                    stream.use(manager::restoreFrom)
                                }
                                status = "Restore complete: ${summary.totalRecords} personal-study records."
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                error = true
                                status = failure.message ?: "Backup could not be restored."
                            } finally {
                                working = false
                            }
                        }
                    }
                ) { Text("Replace data") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }) { Text("Cancel") }
            }
        )
    }
}
