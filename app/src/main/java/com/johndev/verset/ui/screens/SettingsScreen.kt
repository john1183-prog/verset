package com.johndev.verset.ui.screens

import android.content.Intent
import androidx.core.content.FileProvider
import androidx.compose.ui.platform.LocalContext
import com.johndev.verset.CrashDiagnostics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.johndev.verset.data.Prefs
import com.johndev.verset.data.StudyBackupManager

@Composable
fun SettingsScreen(
    prefs: Prefs,
    onDarkModeChange: (follow: Boolean, dark: Boolean) -> Unit,
    backupManager: StudyBackupManager
) {
    var fontScale by remember { mutableFloatStateOf(prefs.fontScale) }
    var followSystem by remember { mutableStateOf(prefs.followSystemTheme) }
    var darkMode by remember { mutableStateOf(prefs.darkMode) }
    var autoTagOnShare by remember { mutableStateOf(prefs.autoTagOnShare) }
    var diagnosticError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Text("Display", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Text("Reader text size: ${"%.1f".format(fontScale)}x")
        Slider(
            value = fontScale,
            onValueChange = { fontScale = it },
            onValueChangeFinished = { prefs.fontScale = fontScale },
            valueRange = 0.8f..1.6f,
            steps = 7,
            modifier = Modifier.semantics { contentDescription = "Reader text size" }
        )
        Card(Modifier.fillMaxWidth()) {
            Text(
                "\"Blessed is the man that walketh not in the counsel of the ungodly.\" — Psalms 1:1",
                style = com.johndev.verset.ui.theme.readerTextStyle(fontScale),
                modifier = Modifier.padding(12.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Follow system theme", Modifier.weight(1f))
            Switch(checked = followSystem, modifier = Modifier.semantics { contentDescription = "Follow system theme" }, onCheckedChange = {
                followSystem = it
                onDarkModeChange(it, darkMode)
            })
        }
        if (!followSystem) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Dark mode", Modifier.weight(1f))
                Switch(checked = darkMode, modifier = Modifier.semantics { contentDescription = "Dark mode" }, onCheckedChange = {
                    darkMode = it
                    onDarkModeChange(false, it)
                })
            }
        }

        Spacer(Modifier.height(28.dp))
        HorizontalDivider()
        Spacer(Modifier.height(20.dp))
        Text("Sharing", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Auto-tag shared verses")
                Text(
                    "File shared verses under the Shared tag automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            Switch(checked = autoTagOnShare, modifier = Modifier.semantics { contentDescription = "Auto-tag shared verses" }, onCheckedChange = {
                autoTagOnShare = it
                prefs.autoTagOnShare = it
            })
        }

        Spacer(Modifier.height(28.dp))
        HorizontalDivider()
        Spacer(Modifier.height(20.dp))
        Text("Backup and restore", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        StudyBackupSection(backupManager)

        Spacer(Modifier.height(28.dp))
        HorizontalDivider()
        Spacer(Modifier.height(20.dp))
        Text("Diagnostics", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Share a local report containing navigation breadcrumbs, crash stack frames and Android process-exit details. Scripture, notes, bookmarks and study content are excluded.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = {
                diagnosticError = null
                try {
                    val report = CrashDiagnostics.createShareReport(context)
                    val reportUri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        report
                    )
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, reportUri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share VerseWeb diagnostics"))
                } catch (_: Exception) {
                    diagnosticError = "Could not prepare the diagnostic report."
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Share diagnostic report")
        }
        diagnosticError?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}
