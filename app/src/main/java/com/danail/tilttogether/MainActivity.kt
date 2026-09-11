package com.danail.tilttogether

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.danail.tilttogether.ui.theme.TiltTogetherTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TiltTogetherTheme {
                val repository = remember { ProgressRepository(applicationContext) }
                var progress by remember { mutableStateOf(repository.load()) }
                var selectedLevel by rememberSaveable { mutableStateOf<Int?>(null) }
                Scaffold(modifier = Modifier.fillMaxSize(), containerColor = Color.Transparent) { innerPadding ->
                    if (selectedLevel == null) {
                        LobbyScreen(
                            progress = progress,
                            onPlayLevel = { levelIndex ->
                                val updated = progress.copy(lastPlayedLevelIndex = levelIndex)
                                progress = updated
                                repository.save(updated)
                                selectedLevel = levelIndex
                            },
                            modifier = Modifier.padding(innerPadding)
                        )
                    } else {
                        GameScreen(
                            initialLevelIndex = selectedLevel!!,
                            onExitToLobby = { selectedLevel = null },
                            onLevelCompleted = { levelIndex, seconds, hits ->
                                val updated = recordCompletion(progress, levelIndex, seconds, hits)
                                progress = updated
                                repository.save(updated)
                            },
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }
            }
        }
    }
}
