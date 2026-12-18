package com.danail.tilttogether

import com.danail.tilttogether.coop.CoopRole

import com.danail.tilttogether.audio.SoloMusicScene
import com.danail.tilttogether.audio.SoloMusicViewModel
import com.danail.tilttogether.coop.CoopLobbyScreen
import com.danail.tilttogether.coop.CoopLobbyViewModel
import com.danail.tilttogether.data.ProgressRepository
import com.danail.tilttogether.data.recordCompletion
import com.danail.tilttogether.game.GameProgress
import com.danail.tilttogether.solo.GameScreen
import com.danail.tilttogether.ui.MenuPage
import com.danail.tilttogether.ui.LobbyScreen
import com.danail.tilttogether.ui.SettingsScreen

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import com.danail.tilttogether.ui.theme.TiltTogetherTheme

class MainActivity : ComponentActivity() {
    private val coopLobby by lazy { ViewModelProvider(this)[CoopLobbyViewModel::class.java] }
    private val soloMusic by lazy { ViewModelProvider(this)[SoloMusicViewModel::class.java] }

    override fun onStart() { super.onStart(); soloMusic.setForeground(true) }
    override fun onStop() { soloMusic.setForeground(false); super.onStop() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            TiltTogetherTheme {
                val repository = remember { ProgressRepository(applicationContext) }
                var progress by remember { mutableStateOf(repository.load()) }
                var settings by remember { mutableStateOf(repository.loadSettings()) }
                var dismissedTutorials by remember { mutableStateOf(repository.loadDismissedTutorials()) }
                var selectedLevel by rememberSaveable { mutableStateOf<Int?>(null) }
                var page by rememberSaveable { mutableStateOf(MenuPage.HOME) }
                var settingsOpen by rememberSaveable { mutableStateOf(false) }
                var coopRole by rememberSaveable { mutableStateOf<CoopRole?>(null) }
                var hostCourse by rememberSaveable { mutableIntStateOf(0) }
                SideEffect {
                    if (coopRole == null && selectedLevel == null)
                        soloMusic.select(SoloMusicScene.MENU, settings.musicEnabled, settings.musicVolume)
                }
                // Only observe entry and exit here. Individual game frames belong to the board.
                val teamRound = if (coopRole != null) {
                    val lobby = coopLobby.connection.state.collectAsState()
                    remember(lobby) { derivedStateOf { lobby.value.round != null } }.value
                } else false
                val inRound = selectedLevel != null || teamRound
                LaunchedEffect(inRound) {
                    // Let both landscape grips work even when the system is locked in portrait.
                    // Restoring in the menu avoids undoing the request during Activity recreation.
                    val orientation = if (inRound) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    if (requestedOrientation != orientation) requestedOrientation = orientation
                }
                DisposableEffect(settings.keepScreenAwake, inRound) {
                    if (settings.keepScreenAwake && inRound) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
                }
                DisposableEffect(inRound) {
                    val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                    if (inRound) {
                        insetsController.systemBarsBehavior =
                            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        insetsController.hide(WindowInsetsCompat.Type.systemBars())
                    } else {
                        insetsController.show(WindowInsetsCompat.Type.systemBars())
                    }
                    onDispose {
                        insetsController.show(WindowInsetsCompat.Type.systemBars())
                    }
                }
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color(0xFF09091C),
                    contentColor = Color(0xFFF7F6FF),
                    contentWindowInsets = WindowInsets(0)
                ) { innerPadding ->
                    if (coopRole != null) {
                        CoopLobbyScreen(
                            role = coopRole!!,
                            hostCourse = hostCourse,
                            connection = coopLobby.connection,
                            sensitivity = settings.sensitivity,
                            playerSettings = settings,
                            onMusicSceneChange = { scene -> soloMusic.select(scene, settings.musicEnabled, settings.musicVolume) },
                            onPlayerSettingsChange = { updated ->
                                settings = updated
                                repository.saveSettings(updated)
                            },
                            onSensitivityChange = { sensitivity ->
                                val updated = settings.copy(sensitivity = sensitivity)
                                settings = updated
                                repository.saveSettings(updated)
                            },
                            onBack = { coopRole = null },
                            modifier = Modifier.padding(innerPadding)
                        )
                    } else if (settingsOpen) {
                        SettingsScreen(
                            settings = settings,
                            onSettingsChange = { updated ->
                                settings = updated
                                repository.saveSettings(updated)
                            },
                            onResetProgress = {
                                repository.resetProgress()
                                progress = GameProgress()
                            },
                            onResetTutorials = {
                                repository.resetTutorials()
                                dismissedTutorials = emptySet()
                            },
                            onBack = { settingsOpen = false },
                            modifier = Modifier.padding(innerPadding)
                        )
                    } else if (selectedLevel == null) {
                        LobbyScreen(
                            page = page,
                            onPageChange = { page = it },
                            progress = progress,
                            onPlayLevel = { levelIndex ->
                                val updated = progress.copy(lastPlayedLevelIndex = levelIndex)
                                progress = updated
                                repository.save(updated)
                                selectedLevel = levelIndex
                            },
                            onOpenSettings = { settingsOpen = true },
                            onHostGame = { index ->
                                hostCourse = index
                                coopRole = CoopRole.HOST
                            },
                            onJoinGame = { coopRole = CoopRole.GUEST },
                            modifier = Modifier.padding(innerPadding)
                        )
                    } else {
                        GameScreen(
                            initialLevelIndex = selectedLevel!!,
                            progress = progress,
                            initialSensitivity = settings.sensitivity,
                            vibrationEnabled = settings.vibrationEnabled,
                            soundEnabled = settings.soundEnabled,
                            soundVolume = settings.soundVolume,
                            musicEnabled = settings.musicEnabled,
                            musicVolume = settings.musicVolume,
                            onMusicSceneChange = { scene -> soloMusic.select(scene, settings.musicEnabled, settings.musicVolume) },
                            onSettingsChanged = { updated ->
                                val saved = updated.copy(keepScreenAwake = settings.keepScreenAwake)
                                settings = saved
                                repository.saveSettings(saved)
                            },
                            dismissedTutorialIds = dismissedTutorials,
                            onTutorialDismissed = { id ->
                                val updated = dismissedTutorials + id
                                dismissedTutorials = updated
                                repository.saveDismissedTutorials(updated)
                            },
                            onSensitivityChanged = { sensitivity ->
                                val updated = settings.copy(sensitivity = sensitivity)
                                settings = updated
                                repository.saveSettings(updated)
                            },
                            onExitToLobby = { selectedLevel = null },
                            onLevelCompleted = { levelIndex, result ->
                                val updated = recordCompletion(progress, levelIndex, result)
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
