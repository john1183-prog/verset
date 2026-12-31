package com.johndev.verset

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.johndev.verset.data.Prefs
import com.johndev.verset.data.StudyBackupManager
import com.johndev.verset.repository.BibleRepository
import com.johndev.verset.repository.StudyRepository
import com.johndev.verset.ui.navigation.VersetNavGraph
import com.johndev.verset.ui.theme.VersetTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StartupDiagnostics.markOnce("activity-onCreate")

        val app = application as VersetApp
        val repository = BibleRepository(app.db)
        val studyRepository = StudyRepository(app.db)
        val backupManager = StudyBackupManager(app.db)
        val prefs = Prefs(this)

        window.decorView.viewTreeObserver.addOnPreDrawListener(
            object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    window.decorView.viewTreeObserver.removeOnPreDrawListener(this)
                    StartupDiagnostics.markOnce("first-window-pre-draw")
                    return true
                }
            }
        )

        setContent {
            var darkMode by remember { mutableStateOf(if (prefs.followSystemTheme) null else prefs.darkMode) }
            var onboardingDone by remember { mutableStateOf(prefs.onboardingComplete) }
            VersetTheme(darkTheme = darkMode ?: isSystemInDarkTheme()) {
                if (!onboardingDone) {
                    com.johndev.verset.ui.screens.OnboardingScreen(onFinish = {
                        prefs.onboardingComplete = true
                        onboardingDone = true
                    })
                } else {
                    VersetNavGraph(
                        repository = repository,
                        studyRepository = studyRepository,
                        prefs = prefs,
                        backupManager = backupManager,
                        onDarkModeChange = { follow, dark ->
                            prefs.followSystemTheme = follow
                            prefs.darkMode = dark
                            darkMode = if (follow) null else dark
                        }
                    )
                }
            }
        }
    }
}
