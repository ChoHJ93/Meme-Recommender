package com.memerec.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.memerec.app.ui.DetailScreen
import com.memerec.app.ui.LibraryScreen
import com.memerec.app.ui.QuickTagScreen
import com.memerec.app.ui.SetupScreen
import com.memerec.app.ui.SimilarScreen

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as App
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                // Screen is "library", "setup", "quick", "similar" or "detail:<imageId>".
                var screen by rememberSaveable { mutableStateOf(if (app.db.imageCount() == 0) "setup" else "library") }
                BackHandler(enabled = screen != "library") { screen = "library" }
                when {
                    screen == "setup" -> SetupScreen(app, onDone = { screen = "library" })
                    screen == "quick" -> QuickTagScreen(app, onBack = { screen = "library" })
                    screen == "similar" -> SimilarScreen(app, onBack = { screen = "library" })
                    screen.startsWith("detail:") -> DetailScreen(
                        app, imageId = screen.removePrefix("detail:").toLong(), onBack = { screen = "library" },
                    )
                    else -> LibraryScreen(
                        app, onOpen = { screen = "detail:$it" }, onSetup = { screen = "setup" }, onQuickTag = { screen = "quick" },
                        onSimilar = { screen = "similar" },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val app = application as App
        com.memerec.app.ime.HomeKeyboard.remember(this)
        app.mergeKeyboardUsage()
        app.startTagging()
    }
}
