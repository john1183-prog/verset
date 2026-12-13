package com.johndev.verset.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johndev.verset.data.Prefs

@Composable
fun SettingsScreen(
    prefs: Prefs,
    onDarkModeChange: (follow: Boolean, dark: Boolean) -> Unit
) {
    var fontScale by remember { mutableFloatStateOf(prefs.fontScale) }
    var followSystem by remember { mutableStateOf(prefs.followSystemTheme) }
    var darkMode by remember { mutableStateOf(prefs.darkMode) }
    var autoTagOnShare by remember { mutableStateOf(prefs.autoTagOnShare) }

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
            steps = 7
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
            Switch(checked = followSystem, onCheckedChange = {
                followSystem = it
                onDarkModeChange(it, darkMode)
            })
        }
        if (!followSystem) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Dark mode", Modifier.weight(1f))
                Switch(checked = darkMode, onCheckedChange = {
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
            Switch(checked = autoTagOnShare, onCheckedChange = {
                autoTagOnShare = it
                prefs.autoTagOnShare = it
            })
        }

        Spacer(Modifier.height(28.dp))
        HorizontalDivider()
        Spacer(Modifier.height(20.dp))
        Text("Backup and sync", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Verset's Firestore sync is temporarily disabled while the local database is being replaced. " +
                "This build will not exchange study records through Verset's own sync. " +
                "Android device backup remains controlled by your system backup settings. " +
                "Reading and local study remain offline and do not require an account.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary
        )
    }
}
