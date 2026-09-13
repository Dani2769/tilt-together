package com.danail.tilttogether

import android.app.Activity
import android.content.res.Configuration
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
                   sensitivity: Sensitivity, onSensitivityChange: (Sensitivity) -> Unit, onLeave: () -> Unit) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val rotation = LocalContext.current.display?.rotation ?: 0
    val activity = LocalContext.current as Activity
    val owner = LocalView.current.findViewTreeLifecycleOwner()
    var foreground by remember { mutableStateOf(owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) }
    val currentRound by rememberUpdatedState(round)
    var leaveDialog by remember { mutableStateOf(false) }
    var sensorAvailable by remember { mutableStateOf(false) }
    var neutral by remember(round.token, rotation) { mutableStateOf<Pair<Float, Float>?>(null) }
    var collecting by remember(round.token, rotation) { mutableStateOf(false) }
    val pitches = remember(round.token, rotation) { mutableListOf<Float>() }
    val rolls = remember(round.token, rotation) { mutableListOf<Float>() }
    var input by remember(round.token, rotation) { mutableFloatStateOf(0f) }
    var horizontalActive by remember(round.token, rotation) { mutableStateOf(false) }
    var verticalActive by remember(round.token, rotation) { mutableStateOf(false) }
    var calibrationMessage by remember(round.token, rotation) { mutableStateOf("Hold the phone comfortably and keep it still.") }
    var awaitingCalibrationReset by remember(round.token) { mutableStateOf(false) }

    fun changeSensitivity(selected: Sensitivity) {
        if (selected == sensitivity || awaitingCalibrationReset) return
        // Stop local calibration/input immediately, including while the guest waits for the host's acknowledgment.
        collecting = false
        neutral = null
        input = 0f
        pitches.clear(); rolls.clear()
        awaitingCalibrationReset = true
        connection.suspendRound(round.token)
        onSensitivityChange(selected)
    }

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) foreground = true
            if (event == Lifecycle.Event.ON_PAUSE) {
                foreground = false
                connection.suspendRound(currentRound.token)
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer); connection.suspendRound(currentRound.token) }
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
        if (!landscape || wasCalibrated) connection.suspendRound(round.token)
    }
    LaunchedEffect(round.token, landscape, foreground, neutral) {
        if (landscape && foreground && neutral != null) {
            while (true) {
                connection.input(round.token, input)
                delay(33)
            }
        }
    }
    if (landscape && foreground) TiltSensorEffect(
        onAvailabilityChanged = { sensorAvailable = it },
        onCalibrationReading = { pitch, roll ->
            if (collecting && pitch.isFinite() && roll.isFinite()) {
                pitches += pitch; rolls += roll
                if (pitches.size > 30) { pitches.removeAt(0); rolls.removeAt(0) }
                if (pitches.size >= 30) {
                    val p = stableCalibrationAngle(pitches)
                    val r = stableCalibrationAngle(rolls)
                    if (p != null && r != null) {
                        neutral = p to r
                        collecting = false
                        input = 0f
                        connection.calibrated(round.token)
                    } else calibrationMessage = "Keep still for a moment…"
                }
            }
        },
        onReading = { pitch, roll ->
            neutral?.let { (p, r) ->
                // Discard the other player's axis before normalization.
                val processed = processTilt(
                    if (role == CoopRole.GUEST) angleDelta(pitch, p) else 0f,
                    if (role == CoopRole.HOST) angleDelta(roll, r) else 0f,
                    horizontalActive, verticalActive)
                horizontalActive = processed.horizontalActive
                verticalActive = processed.verticalActive
                input = (if (role == CoopRole.HOST) processed.input.x else processed.input.y) * sensitivity.speedMultiplier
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
            Text("${formatTime(round.seconds)}   Health ${round.health}   Keys ${round.collectedIds.size}/${COOP_LEVEL.collectibles.size}   Hits ${round.hits}", color = Color.White)
            TextButton(onClick = askLeave) { Text("Leave") }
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
            GameBoard(COOP_LEVEL, round.ball, obstacles = obstaclesAt(COOP_LEVEL, round.elapsed),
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
                            Text(if (round.elapsed > 0f) "Game paused for both players" else "Set up your controls",
                                style = MaterialTheme.typography.titleMedium, color = Color.White)
                            Text(if (role == CoopRole.HOST) "You steer LEFT / RIGHT" else "You steer UP / DOWN",
                                style = MaterialTheme.typography.titleLarge, color = Color.Cyan)
                            CoopSensitivitySelector(sensitivity, enabled = !awaitingCalibrationReset,
                                onChange = ::changeSensitivity)
                            Text("Your sensitivity affects only your axis. Changing it requires both players to calibrate again.", color = Color.White)
                            val calibrated = if (role == CoopRole.HOST) round.hostCalibrated else round.guestCalibrated
                            Text(if (awaitingCalibrationReset) "Waiting for the shared calibration reset…"
                                else if (calibrated) "Calibrated. Waiting for your partner…" else calibrationMessage, color = Color.White)
                            if (!sensorAvailable) Text("A rotation sensor is required. Check the emulator's virtual sensors or use a phone.", color = Color.Yellow)
                            if (!calibrated) Button(onClick = {
                                pitches.clear(); rolls.clear(); collecting = true
                                calibrationMessage = "Calibrating… keep still."
                            }, enabled = sensorAvailable && !collecting && foreground && !awaitingCalibrationReset) { Text(if (collecting) "Calibrating…" else "Calibrate") }
                            Text("Both must calibrate. Then a three-second countdown resumes play.", color = Color.White)
                            Text("NEON RELAY • Collect both yellow keys to unlock the goal. Cyan patrols and red zones cost a heart. The checkpoint saves your respawn spot.", color = Color.White)
                            Text("Three rapid wall hits slow the ball for 1.5 seconds; purple means slowed.", color = Color.White)
                        }
                        CoopPhase.COUNTDOWN -> {
                            Text(ceil(round.countdown.toDouble()).toInt().coerceAtLeast(1).toString(),
                                style = MaterialTheme.typography.displayLarge, color = Color.Cyan)
                            Text("Get ready to tilt together", color = Color.White)
                        }
                        CoopPhase.WON, CoopPhase.LOST -> {
                            Text(if (round.phase == CoopPhase.WON) "Goal reached together!" else if (round.health == 0) "Out of hearts!" else "Time's up!",
                                style = MaterialTheme.typography.headlineSmall, color = Color.Cyan)
                            Text("${round.hits} hits • ${formatTime(round.seconds)} remaining", color = Color.White)
                            if (role == CoopRole.HOST) Button(onClick = connection::returnToRoom) { Text("Back to room / Play again") }
                            else Text("Waiting for the host to return to the room.", color = Color.White)
                        }
                        else -> Unit
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text((if (role == CoopRole.HOST) "HOST • Left / Right" else "GUEST • Up / Down") +
                when {
                    round.slowdownRemaining > 0f -> " • SLOWED"
                    round.activeCheckpointId != null -> " • Checkpoint saved"
                    else -> " • Find both keys"
                }, color = Color.Cyan)
            TextButton(onClick = { connection.suspendRound(round.token) },
                enabled = round.phase in listOf(CoopPhase.PLAYING, CoopPhase.COUNTDOWN)) { Text("Pause / Sensitivity") }
        }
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
