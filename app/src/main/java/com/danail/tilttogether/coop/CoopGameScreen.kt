package com.danail.tilttogether.coop

import com.danail.tilttogether.game.PlayerSettings

import com.danail.tilttogether.audio.GameAudioController
import com.danail.tilttogether.audio.GameSound
import com.danail.tilttogether.data.CoopRecordsRepository
import com.danail.tilttogether.game.Checkpoint
import com.danail.tilttogether.game.GameBoard
import com.danail.tilttogether.game.Sensitivity
import com.danail.tilttogether.game.formatTime
import com.danail.tilttogether.game.isGoalUnlocked
import com.danail.tilttogether.game.obstaclesAt
import com.danail.tilttogether.input.NeutralTilt
import com.danail.tilttogether.input.TiltCalibration
import com.danail.tilttogether.input.TiltSensorEffect
import com.danail.tilttogether.input.angleDelta
import com.danail.tilttogether.input.processSingleAxisTilt
import com.danail.tilttogether.input.rememberTiltDisplayRotation

import android.app.Activity
import android.content.res.Configuration
import android.view.WindowManager
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.ceil

@Composable
fun CoopGameScreen(connection: CoopConnection, role: CoopRole, round: CoopRoundState,
                   sensitivity: Sensitivity, onSensitivityChange: (Sensitivity) -> Unit,
                   playerSettings: PlayerSettings, onPlayerSettingsChange: (PlayerSettings) -> Unit,
                   onLeave: () -> Unit) {
    val level = COOP_COURSES[round.levelIndex]
    val practice = round.levelIndex == COOP_PRACTICE_INDEX
    val splitClue = round.levelIndex == COOP_SPLIT_CLUE_INDEX
    val clue = if (splitClue) remember(round.roundId, role) { splitCluePuzzle(round.roundId).clueFor(role) } else null
    val horizontalControl = (role == CoopRole.HOST) != round.controlsSwapped
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val rotation = rememberTiltDisplayRotation()
    val activity = LocalContext.current as Activity
    val records = remember { CoopRecordsRepository(activity.applicationContext) }
    val previousBestScore = rememberSaveable(round.roundId) { records.load(round.levelIndex)?.bestScore ?: -1 }
    LaunchedEffect(round.roundId, round.result) {
        round.result?.let { records.save(round.levelIndex, it) }
    }
    val view = LocalView.current
    val owner = view.findViewTreeLifecycleOwner()
    // Load short effects while players are setting up, before gameplay events occur.
    val audio = remember { GameAudioController(activity.applicationContext) }
    var lastFeedbackId by rememberSaveable { mutableIntStateOf(round.events.lastOrNull()?.id ?: 0) }
    var foreground by remember(owner) { mutableStateOf(owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) }
    val currentRound by rememberUpdatedState(round)
    var leaveDialog by remember { mutableStateOf(false) }
    var sensorAvailable by remember { mutableStateOf(false) }
    var neutral by remember(round.token, rotation) { mutableStateOf<NeutralTilt?>(null) }
    var collecting by remember(round.token, rotation) { mutableStateOf(false) }
    val calibration = remember(round.token, rotation) { TiltCalibration() }
    var input by remember(round.token, rotation) { mutableFloatStateOf(0f) }
    var sampleVersion by remember(round.token, rotation) { mutableLongStateOf(0L) }
    var axisActive by remember(round.token, rotation) { mutableStateOf(false) }
    var calibrationMessage by remember(round.token, rotation) { mutableStateOf("Hold your device comfortably and keep it still.") }
    var awaitingCalibrationReset by remember(round.token) { mutableStateOf(false) }

    DisposableEffect(audio) {
        onDispose { audio.release() }
    }
    LaunchedEffect(round.events, round.token, foreground) {
        val fresh = unseenCoopEvents(round.events, lastFeedbackId, round.token)
        lastFeedbackId = maxOf(lastFeedbackId, round.events.lastOrNull()?.id ?: 0)
        if (foreground) {
            if (playerSettings.soundEnabled) fresh.forEach { audio.play(it.sound, playerSettings.soundVolume) }
            if (playerSettings.vibrationEnabled && fresh.isNotEmpty()) {
                val strong = fresh.any { it.sound in listOf(GameSound.DAMAGE, GameSound.GAME_OVER, GameSound.COMPLETE) }
                view.performHapticFeedback(if (strong) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK)
            }
        }
    }

    fun resetLocalControls() {
        collecting = false
        neutral = null
        input = 0f
        axisActive = false
        calibrationMessage = "Hold your device comfortably and keep it still."
    }
    val currentResetLocalControls by rememberUpdatedState<() -> Unit> { resetLocalControls() }

    fun changeSensitivity(selected: Sensitivity) {
        if (selected == sensitivity || awaitingCalibrationReset) return
        // Stop local calibration/input even before the guest gets the new round token.
        resetLocalControls()
        awaitingCalibrationReset = true
        connection.suspendRound(round.token)
        onSensitivityChange(selected)
    }

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) foreground = true
            if (event == Lifecycle.Event.ON_PAUSE) {
                foreground = false
                currentResetLocalControls()
                connection.suspendRound(currentRound.token, CoopPauseReason.BACKGROUND)
            }
        }
        owner?.lifecycle?.addObserver(observer)
        // Replacing an observer is not a background event. Actual ON_PAUSE above
        // and the control watchdog still protect a player who leaves the app.
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    DisposableEffect(activity) {
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    LaunchedEffect(rotation, landscape) {
        // A new screen or coordinate frame must never reuse an old neutral angle.
        val wasCalibrated = if (role == CoopRole.HOST) round.hostCalibrated else round.guestCalibrated
        if (!landscape || (wasCalibrated && neutral == null))
            connection.suspendRound(round.token, CoopPauseReason.ORIENTATION)
    }
    LaunchedEffect(round.token, rotation, landscape, foreground, collecting, awaitingCalibrationReset) {
        if (!collecting || !landscape || !foreground || awaitingCalibrationReset) return@LaunchedEffect
        val result = calibration.calibrate(onWaiting = {
            calibrationMessage = "Waiting for a steady hold. Keep your device still."
        })
        // The connection also rejects a result if the host has already changed tokens.
        if (!collecting || !foreground || awaitingCalibrationReset || currentRound.token != round.token ||
            currentRound.phase != CoopPhase.CALIBRATING || (view.display?.rotation ?: 0) != rotation
        ) return@LaunchedEffect
        collecting = false
        if (result == null) {
            calibrationMessage = "Could not get steady readings. Hold still and try again."
            return@LaunchedEffect
        }
        neutral = result
        input = 0f
        axisActive = false
        calibrationMessage = "Calibrated. Waiting for your partner…"
        connection.calibrated(round.token)
    }
    LaunchedEffect(round.token, rotation, landscape, foreground, neutral) {
        if (landscape && foreground && neutral != null) {
            var sentVersion = sampleVersion
            while (foreground && neutral != null && currentRound.token == round.token &&
                (view.display?.rotation ?: 0) == rotation
            ) {
                // A stalled sensor must not keep replaying its last command as fresh input.
                val version = sampleVersion
                if (version != sentVersion) {
                    connection.input(round.token, input)
                    sentVersion = version
                }
                delay(33)
            }
        }
    }
    if (landscape && foreground) TiltSensorEffect(
        onAvailabilityChanged = { sensorAvailable = it },
        onCalibrationReading = { pitch, roll, filteredPitch, filteredRoll ->
            if (collecting && foreground && (view.display?.rotation ?: 0) == rotation) {
                calibration.record(pitch, roll, filteredPitch, filteredRoll)
            }
        },
        onReading = { pitch, roll ->
            neutral?.let { (p, r) ->
                val processed = processSingleAxisTilt(
                    angleDelta(pitch, p), angleDelta(roll, r), horizontalControl, axisActive)
                axisActive = processed.active
                input = processed.value * sensitivity.speedMultiplier
                sampleVersion++
            }
        }
    )
    val askLeave = { connection.suspendRound(round.token); leaveDialog = true }
    BackHandler(onBack = askLeave)
    if (leaveDialog) AlertDialog(onDismissRequest = { leaveDialog = false },
        title = { Text("Leave co-op?") }, text = { Text("This ends your connection. Your partner will return to the room.") },
        confirmButton = { TextButton(onClick = onLeave) { Text("Leave") } },
        dismissButton = { TextButton(onClick = { leaveDialog = false }) { Text("Stay") } })

    Column(Modifier.fillMaxSize().background(Color(0xFF09051B)).safeDrawingPadding().padding(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(when {
                practice -> "PRACTICE • No timer • No health loss"
                splitClue -> "SPLIT CLUE • Hearts ${round.health} • Keys ${round.collectedIds.size}/2"
                else -> "L${round.levelIndex + 1}  ${formatTime(round.seconds)}   Health ${round.health}   Keys ${round.collectedIds.size}/${level.collectibles.size}   Hits ${round.hits}"
            }, color = Color.White)
            TextButton(onClick = askLeave) { Text("Leave") }
        }
        if (practice) Text(practiceInstruction(round.practiceStep), color = Color.Cyan,
            style = MaterialTheme.typography.bodyMedium)
        if (landscape && clue != null && round.phase in listOf(CoopPhase.COUNTDOWN, CoopPhase.PLAYING)) {
            Text("Your clue: $clue", color = Color.Cyan, style = MaterialTheme.typography.bodyMedium)
        }
        if (!landscape) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("Rotate your phone", style = MaterialTheme.typography.headlineMedium, color = Color.Cyan)
                Text("Hold it horizontally to calibrate and play. The round is waiting.", color = Color.White)
            }
        } else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            // GameBoard has 12dp padding on every side. Keep its inner canvas exactly 2:1.
            val boardWidth = minOf(maxWidth, (maxHeight - 24.dp).coerceAtLeast(1.dp) * COOP_ASPECT + 24.dp)
            val boardHeight = (boardWidth - 24.dp) / COOP_ASPECT + 24.dp
            GameBoard(level, round.ball, obstacles = obstaclesAt(level, round.elapsed),
                practiceTarget = if (practice) PRACTICE_TARGETS.getOrNull(round.practiceStep) else null,
                goalUnlocked = if (practice) round.practiceStep == 4 else isGoalUnlocked(level, round.collectedIds),
                switchHold = round.switchHold, gateOpen = round.gateOpen,
                collectedIds = round.collectedIds, activeCheckpointId = round.activeCheckpointId,
                animationSeconds = round.elapsed, damageImmune = round.damageCooldown > 0f,
                wallPenaltyActive = round.slowdownRemaining > 0f,
                modifier = Modifier.size(boardWidth, boardHeight))
            if (round.phase != CoopPhase.PLAYING) Surface(
                color = Color(0xF5211A42), shape = MaterialTheme.shapes.large,
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(max = maxHeight)
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (round.phase) {
                        CoopPhase.CALIBRATING -> {
                            Text(if (round.pauseReason != null) "Game paused for both players" else "Set up your controls",
                                style = MaterialTheme.typography.titleMedium, color = Color.White)
                            round.pauseReason?.let { Text(it.message, color = Color.Cyan) }
                            if (role == CoopRole.HOST && round.pauseReason != null) {
                                Button(onClick = { connection.swapControls(round.token) }, enabled = !practice) {
                                    Text("Swap controls")
                                }
                                if (practice) Text("Practice uses fixed control roles.", color = Color.White)
                            }
                            Text(when {
                                practice -> "Practice together"
                                splitClue -> "Bonus • Split Clue"
                                else -> "${round.levelIndex + 1}/${COOP_LEVELS.size} • ${level.name} • ${level.difficulty.name}"
                            }, color = Color.Cyan)
                            Text(level.description, color = Color.White)
                            if (clue != null) Text("Your clue: $clue", color = Color.Cyan)
                            Text(if (horizontalControl) "You steer LEFT / RIGHT" else "You steer UP / DOWN",
                                style = MaterialTheme.typography.titleLarge, color = Color.Cyan)
                            CoopSensitivitySelector(sensitivity, enabled = !awaitingCalibrationReset,
                                onChange = ::changeSensitivity)
                            Text("Your sensitivity affects only your axis. Changing it requires both players to calibrate again.", color = Color.White)
                            val calibrated = if (role == CoopRole.HOST) round.hostCalibrated else round.guestCalibrated
                            Text(if (awaitingCalibrationReset) "Waiting for the shared calibration reset…"
                                else if (calibrated) "Calibrated. Waiting for your partner…" else calibrationMessage, color = Color.White)
                            if (!sensorAvailable) Text("Tilt input is unavailable. Use a device with a rotation sensor.", color = Color.Yellow)
                            if (!calibrated) Button(onClick = {
                                collecting = true
                                calibrationMessage = "Calibrating… keep still."
                            }, enabled = sensorAvailable && !collecting && neutral == null && foreground && !awaitingCalibrationReset) { Text(if (collecting) "Calibrating…" else "Calibrate") }
                            Text("Both must calibrate. Then a three-second countdown resumes play.", color = Color.White)
                            CoopAudioSettings(playerSettings, onPlayerSettingsChange,
                                onPreview = { if (playerSettings.soundEnabled) audio.play(GameSound.KEY, playerSettings.soundVolume) })
                            if (splitClue) Text("A key won't be collected out of order. Both keys unlock the goal.", color = Color.White)
                            else if (level.collectibles.isNotEmpty()) Text("Yellow keys unlock the goal. Cyan patrols and red zones cost a heart. Checkpoints save your respawn spot.", color = Color.White)
                            if (!practice) Text("Three rapid wall hits slow the ball for 1.5 seconds; purple means slowed.", color = Color.White)
                        }
                        CoopPhase.COUNTDOWN -> {
                            Text(ceil(round.countdown.toDouble()).toInt().coerceAtLeast(1).toString(),
                                style = MaterialTheme.typography.displayLarge, color = Color.Cyan)
                            Text("Get ready to tilt together", color = Color.White)
                        }
                        CoopPhase.WON, CoopPhase.LOST -> {
                            Text(if (round.phase == CoopPhase.WON) "Goal reached together!" else if (round.health == 0) "Out of hearts!" else "Time's up!",
                                style = MaterialTheme.typography.headlineSmall, color = Color.Cyan)
                            Text(when {
                                practice -> "Practice complete! Ready for the main courses?"
                                splitClue && round.phase == CoopPhase.WON -> "You solved Split Clue together."
                                splitClue -> "Share your clues and try another round."
                                else -> "${round.hits} hits • ${formatTime(round.seconds)} remaining"
                            }, color = Color.White)
                            round.result?.let { result ->
                                Text("TEAM SCORE ${result.score} • ${"★".repeat(result.stars)}${"☆".repeat(3 - result.stars)}",
                                    style = MaterialTheme.typography.titleLarge, color = Color.Yellow)
                                Text("Completed in ${formatTime(result.elapsedSeconds)} • ${result.health} hearts • ${result.hits} collisions", color = Color.White)
                                Text(when {
                                    previousBestScore < 0 -> "First team record on this device!"
                                    result.score > previousBestScore -> "New best team score on this device!"
                                    result.score == previousBestScore -> "Matched this device's best team score!"
                                    else -> "This device's best team score: $previousBestScore"
                                }, color = Color.Cyan)
                                Text("Stars reward speed, remaining hearts and fewer collisions.", color = Color.White)
                            }
                            val lastLevel = round.levelIndex == COOP_LEVELS.lastIndex
                            if (round.phase == CoopPhase.WON && lastLevel) Text("Final course complete!", color = Color.White)
                            if (role == CoopRole.HOST) {
                                if (round.phase == CoopPhase.WON && !splitClue) Button(onClick = connection::nextGame) {
                                    Text(if (practice) "Start Level 1" else if (lastLevel) "Play from Level 1" else "Next Level")
                                }
                                Button(onClick = connection::retryGame) {
                                    Text(if (splitClue && round.phase == CoopPhase.WON) "Play again" else "Retry")
                                }
                                TextButton(onClick = connection::returnToRoom) { Text("Back to Room") }
                            } else Text("Waiting for the host to choose the next round or return to the room.", color = Color.White)
                        }
                        else -> Unit
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text((if (role == CoopRole.HOST) "HOST" else "GUEST") +
                (if (horizontalControl) " • Left / Right" else " • Up / Down") +
                when {
                    practice -> " • Follow the guide above"
                    round.slowdownRemaining > 0f -> " • SLOWED"
                    round.activeCheckpointId != null -> " • Checkpoint saved"
                    else -> if (level.collectibles.isEmpty()) " • Reach the goal" else " • Find both keys"
                }, color = Color.Cyan)
            TextButton(onClick = { connection.suspendRound(round.token) },
                enabled = round.phase in listOf(CoopPhase.PLAYING, CoopPhase.COUNTDOWN)) { Text("Pause / Settings") }
        }
    }
}

@Composable
private fun CoopAudioSettings(settings: PlayerSettings, onChange: (PlayerSettings) -> Unit, onPreview: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Your audio & vibration", style = MaterialTheme.typography.titleMedium, color = Color.Cyan)
        Text("These settings apply only to this phone.", color = Color.White)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Sound effects", color = Color.White)
            Switch(settings.soundEnabled, { onChange(settings.copy(soundEnabled = it)) })
        }
        Text("SFX volume: ${(settings.soundVolume * 100).toInt()}%", color = Color.White)
        Slider(settings.soundVolume, { onChange(settings.copy(soundVolume = it)) }, enabled = settings.soundEnabled)
        TextButton(onClick = onPreview, enabled = settings.soundEnabled) { Text("Preview sound") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Background music", color = Color.White)
            Switch(settings.musicEnabled, { onChange(settings.copy(musicEnabled = it)) })
        }
        Text("Music volume: ${(settings.musicVolume * 100).toInt()}%", color = Color.White)
        Slider(settings.musicVolume, { onChange(settings.copy(musicVolume = it)) }, enabled = settings.musicEnabled)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Vibration", color = Color.White)
            Switch(settings.vibrationEnabled, { onChange(settings.copy(vibrationEnabled = it)) })
        }
        Text("Music resumes with the round after both players calibrate.", color = Color.White)
    }
}

@Composable
internal fun CoopSensitivitySelector(sensitivity: Sensitivity, enabled: Boolean = true,
                                     onChange: (Sensitivity) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Your sensitivity: ${sensitivity.label}", color = Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Sensitivity.entries.forEach { option ->
                FilterChip(selected = sensitivity == option, enabled = enabled,
                    onClick = { onChange(option) }, label = { Text(option.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Color(0xFF211A42), labelColor = Color.White,
                        selectedContainerColor = Color(0xFF28F0FF), selectedLabelColor = Color(0xFF09051B)))
            }
        }
    }
}
