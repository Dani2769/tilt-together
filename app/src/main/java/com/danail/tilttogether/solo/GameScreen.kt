package com.danail.tilttogether.solo

import android.content.res.Configuration
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.danail.tilttogether.audio.GameAudioController
import com.danail.tilttogether.audio.GameSound
import com.danail.tilttogether.audio.SoloMusicScene
import com.danail.tilttogether.game.*
import com.danail.tilttogether.input.*
import com.danail.tilttogether.ui.CalibrationProgress
import com.danail.tilttogether.ui.RoundAward
import com.danail.tilttogether.ui.VictoryBurst
import com.danail.tilttogether.ui.compactGameHud
import com.danail.tilttogether.ui.theme.*
import kotlin.math.ceil

// Only serializable gameplay values cross an Activity recreation. Always obtain a new neutral hold.
private val roundSaver = mapSaver<SoloRound>(
    save = { round ->
        mapOf(
            "level" to round.levelIndex, "x" to round.ball.x, "y" to round.ball.y,
            "elapsed" to round.elapsed, "health" to round.health, "hits" to round.hits,
            "keys" to ArrayList(round.keys), "checkpoint" to round.checkpoint,
            "hold" to round.interrupted().hold, "cooldown" to round.damageCooldown,
            "slowdown" to round.slowdown, "status" to round.status.name,
            "recent" to round.recentHits.toDoubleArray()
        )
    },
    restore = {
        SoloRound(
            levelIndex = it["level"] as Int,
            ball = BallPosition(it["x"] as Float, it["y"] as Float),
            elapsed = it["elapsed"] as Double,
            health = it["health"] as Int,
            hits = it["hits"] as Int,
            keys = (it["keys"] as List<*>).filterIsInstance<String>().toSet(),
            checkpoint = it["checkpoint"] as String?,
            hold = it["hold"] as Float,
            damageCooldown = it["cooldown"] as Float,
            slowdown = it["slowdown"] as Float,
            recentHits = (it["recent"] as DoubleArray).toList(),
            status = GameStatus.valueOf(it["status"] as String)
        )
    }
)

private const val HOLD_STILL = "Hold your device at a comfortable angle and keep it still."
private const val READY_SECONDS = 2
private enum class RunAction { RESTART, LEAVE }

@Composable
fun GameScreen(
    initialLevelIndex: Int = 0,
    initialSensitivity: Sensitivity = Sensitivity.MEDIUM,
    vibrationEnabled: Boolean = true,
    soundEnabled: Boolean = true,
    soundVolume: Float = 0.7f,
    musicEnabled: Boolean = true,
    musicVolume: Float = 0.45f,
    onMusicSceneChange: (SoloMusicScene) -> Unit = {},
    onSettingsChanged: (PlayerSettings) -> Unit = {},
    dismissedTutorialIds: Set<String> = emptySet(),
    onTutorialDismissed: (String) -> Unit = {},
    onSensitivityChanged: (Sensitivity) -> Unit = {},
    onExitToLobby: () -> Unit = {},
    onLevelCompleted: (levelIndex: Int, result: LevelResult) -> Unit = { _, _ -> },
    progress: GameProgress = GameProgress(),
    modifier: Modifier = Modifier
) {
    var round by rememberSaveable(stateSaver = roundSaver) { mutableStateOf(SoloRound(initialLevelIndex)) }
    val currentProgress by rememberUpdatedState(progress)
    var previousBestScore by rememberSaveable { mutableIntStateOf(-1) }
    val rotation = rememberTiltDisplayRotation()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val view = LocalView.current
    val lifecycle = view.findViewTreeLifecycleOwner()?.lifecycle
    var foreground by remember(lifecycle) {
        mutableStateOf(lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true)
    }
    var paused by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<RunAction?>(null) }
    var sensitivity by remember { mutableStateOf(initialSensitivity) }
    val settings = PlayerSettings(sensitivity, vibrationEnabled, soundEnabled, soundVolume, musicEnabled, musicVolume)
    val context = LocalContext.current.applicationContext
    val audio = remember(context) { GameAudioController(context) }
    DisposableEffect(audio) { onDispose { audio.release() } }

    val calibration = remember(rotation, landscape, foreground) { TiltCalibration() }
    var neutral by remember(calibration, round.levelIndex) { mutableStateOf<NeutralTilt?>(null) }
    var calibrationMessage by remember(calibration, round.levelIndex) { mutableStateOf(HOLD_STILL) }
    var collecting by remember(calibration) { mutableStateOf(false) }
    var sensorAvailable by remember { mutableStateOf(false) }
    var pitch by remember { mutableFloatStateOf(0f) }
    var roll by remember { mutableFloatStateOf(0f) }
    var lastReading by remember { mutableLongStateOf(0L) }
    var staleInput by remember { mutableStateOf(false) }

    DisposableEffect(lifecycle, calibration, round.levelIndex) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> foreground = true
                Lifecycle.Event.ON_PAUSE -> {
                    foreground = false
                    // A short interruption can begin and end between two rendered frames.
                    // Invalidate the old neutral immediately, even if Compose skips that frame.
                    neutral = null
                    collecting = false
                    settingsOpen = false
                    pendingAction = null
                    paused = false
                    round = round.interrupted()
                }
                else -> Unit
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(rotation, landscape) { round = round.interrupted() }
    if (foreground && landscape && round.status == GameStatus.PLAYING) {
        TiltSensorEffect(
            onAvailabilityChanged = { available ->
                sensorAvailable = available
                if (!available) {
                    neutral = null
                    collecting = false
                }
            },
            onReading = { p, r ->
                pitch = p
                roll = r
                lastReading = System.nanoTime()
            },
            onCalibrationReading = { p, r, filteredP, filteredR ->
                if (collecting && (view.display?.rotation ?: 0) == rotation) {
                    calibration.record(p, r, filteredP, filteredR)
                }
            }
        )
    }

    val playSound by rememberUpdatedState<(GameSound) -> Unit> { sound ->
        if (soundEnabled) audio.play(sound, soundVolume)
        if (vibrationEnabled) when (sound) {
            GameSound.DAMAGE, GameSound.GAME_OVER, GameSound.COMPLETE ->
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            GameSound.KEY, GameSound.CHECKPOINT, GameSound.GOAL_UNLOCKED, GameSound.SLOWDOWN ->
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            else -> Unit
        }
    }
    LaunchedEffect(calibration, collecting) {
        if (!collecting || !landscape || !foreground) return@LaunchedEffect
        val result = calibration.calibrate()
        if (!collecting || !foreground) return@LaunchedEffect
        collecting = false
        if ((view.display?.rotation ?: 0) != rotation) return@LaunchedEffect
        if (result == null) {
            calibrationMessage = calibration.statusMessage
        } else {
            neutral = result
            staleInput = false
            paused = false
            settingsOpen = false
        }
    }

    val running = landscape && foreground && shouldRunTimer(round.status, neutral != null, paused)
    // A retry or resume keeps the calibrated angle. Give the player a moment to
    // return to it after tapping a button, before the ball or the clock moves.
    var countdown by remember(running, neutral, round.levelIndex) {
        mutableIntStateOf(if (running) READY_SECONDS else 0)
    }
    SideEffect { onMusicSceneChange(if (running) SoloMusicScene.GAME else SoloMusicScene.MENU) }
    val onComplete by rememberUpdatedState(onLevelCompleted)
    LaunchedEffect(running, neutral, round.levelIndex) {
        if (!running) return@LaunchedEffect
        val hold = neutral ?: return@LaunchedEffect
        val start = System.nanoTime()
        var previous = withFrameNanos { it }
        var readyTime = READY_SECONDS.toFloat()
        playSound(GameSound.COUNTDOWN)
        var horizontal = false
        var vertical = false
        while (foreground && !paused && round.status == GameStatus.PLAYING && neutral == hold) {
            val now = withFrameNanos { it }
            if (!foreground || paused || neutral !== hold) break
            if ((view.display?.rotation ?: 0) != rotation) {
                round = round.interrupted()
                neutral = null
                break
            }
            val dt = (now - previous) / 1_000_000_000f
            previous = now
            // A frozen sensor must not drive the ball or use up time.
            val sensorNow = System.nanoTime()
            val age = sensorNow - lastReading
            if (age > 250_000_000L) {
                if (!staleInput) round = round.interrupted()
                staleInput = true
                // The sensor is deliberately unregistered on the result screen. A
                // long wait before Retry must not count towards a sensor timeout.
                if (age > 3_000_000_000L && sensorNow - start > 3_000_000_000L) {
                    neutral = null
                    calibrationMessage = "Tilt readings stopped. Calibrate to continue."
                    break
                }
                continue
            }
            if (staleInput) {
                staleInput = false
                horizontal = false
                vertical = false
                continue
            }
            if (countdown > 0) {
                readyTime = (readyTime - dt.coerceIn(0f, .25f)).coerceAtLeast(0f)
                val tick = ceil(readyTime).toInt()
                if (tick != countdown) {
                    countdown = tick
                    playSound(if (tick == 0) GameSound.GO else GameSound.COUNTDOWN)
                }
                continue
            }
            val processed = processTilt(angleDelta(pitch, hold.pitch), angleDelta(roll, hold.roll),
                horizontal, vertical)
            horizontal = processed.horizontalActive
            vertical = processed.verticalActive
            round = round.advance(dt, processed.input, sensitivity, playSound)
            if (round.status == GameStatus.WON) {
                // Capture the old score before the completion callback saves the new record.
                previousBestScore = currentProgress.levels.getOrNull(round.levelIndex)?.bestScore ?: -1
                onComplete(round.levelIndex, round.result)
            }
        }
    }

    fun pause() {
        round = round.interrupted()
        paused = true
    }
    fun restart() {
        round = SoloRound(round.levelIndex)
        paused = false
        settingsOpen = false
    }
    fun requestExit() {
        if (round.elapsed > 0 && round.status == GameStatus.PLAYING) {
            collecting = false
            pendingAction = RunAction.LEAVE
        } else onExitToLobby()
    }
    BackHandler {
        when {
            settingsOpen -> settingsOpen = false
            paused -> paused = false
            running -> pause()
            else -> requestExit()
        }
    }
    pendingAction?.let { action ->
        val restarting = action == RunAction.RESTART
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            title = { Text(if (restarting) "Restart this level?" else "Leave this run?") },
            text = { Text("You’ll lose your progress in ${round.level.name}. Your best scores are safe.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingAction = null
                    if (restarting) restart() else onExitToLobby()
                }) { Text(if (restarting) "Restart" else "Leave run", color = NeonDanger) }
            },
            dismissButton = { TextButton(onClick = { pendingAction = null }) { Text("Cancel") } }
        )
    }
    Box(
        modifier.fillMaxSize().background(Brush.verticalGradient(listOf(NeonSurface, NeonBackground)))
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        when {
            round.status != GameStatus.PLAYING -> {
                SoloBoard(round, Modifier.fillMaxSize())
                ResultPanel(round, previousBestScore, ::restart, {
                    round = SoloRound(nextLevelIndex(round.levelIndex, GAME_LEVELS.size))
                }, onExitToLobby)
                if (round.status == GameStatus.WON) VictoryBurst(Modifier.matchParentSize())
            }
            neutral == null || !landscape -> SetupPanel(
                round, landscape, sensorAvailable, collecting, calibration, calibrationMessage, pitch, roll,
                sensitivity, onSensitivity = { sensitivity = it; onSensitivityChanged(it) },
                onCalibrate = { calibrationMessage = HOLD_STILL; collecting = true },
                onBack = ::requestExit,
                dismissedTutorialIds = dismissedTutorialIds,
                onTutorialDismissed = onTutorialDismissed
            )
            else -> {
                Column(Modifier.fillMaxSize()) {
                    SoloHud(round, staleInput, ::pause)
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        SoloBoard(round, Modifier.fillMaxSize())
                        if (countdown > 0 && !staleInput && !paused) {
                            Surface(shape = RoundedCornerShape(22.dp), color = NeonSurface.copy(alpha = .94f)) {
                                Text("Get ready   $countdown", Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold, color = NeonGreen)
                            }
                        }
                    }
                }
                if (paused && settingsOpen) {
                    SoloSettings(
                        settings = settings,
                        onChange = {
                            sensitivity = it.sensitivity
                            onSettingsChanged(it)
                        },
                        onRecalibrate = {
                            settingsOpen = false
                            paused = false
                            neutral = null
                            calibrationMessage = HOLD_STILL
                        },
                        onBack = { settingsOpen = false }
                    )
                } else if (paused) PausePanel(round, { paused = false }, { settingsOpen = true },
                    { if (round.elapsed > 0) pendingAction = RunAction.RESTART else restart() }, ::requestExit)
            }
        }
    }
}

@Composable
private fun SoloBoard(round: SoloRound, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // GameBoard has a 12dp frame around each edge. Keep the inner canvas at 2:1.
        val width = minOf(maxWidth, (maxHeight - 24.dp).coerceAtLeast(1.dp) * SOLO_ASPECT + 24.dp)
        val height = (width - 24.dp) / SOLO_ASPECT + 24.dp
        GameBoard(
            level = round.level,
            ballPosition = round.ball,
            obstacles = obstaclesAt(round.level, round.elapsed.toFloat()),
            collectedIds = round.keys,
            goalUnlocked = round.unlocked,
            activeCheckpointId = round.checkpoint,
            animationSeconds = round.elapsed.toFloat(),
            damageImmune = round.damageCooldown > 0f,
            wallPenaltyActive = round.slowdown > 0f,
            switchHold = round.hold,
            gateOpen = round.gateOpen,
            modifier = Modifier.size(width, height)
        )
    }
}

@Composable
private fun SoloHud(round: SoloRound, stale: Boolean, onPause: () -> Unit) {
    val compact = compactGameHud()
    val keys = round.level.collectibles.takeIf { it.isNotEmpty() }?.let {
        "Keys ${round.keys.size}/${it.size}"
    }
    val gate = round.level.pressureSwitch?.let { plate ->
        when {
            round.gateOpen -> "Gate open"
            round.hold > 0f -> "Hold ${(100 * round.hold / plate.holdSeconds).toInt()}%"
            else -> "Find gold pad"
        }
    }
    val objective = when {
        keys == null -> gate
        gate == null -> keys
        else -> "$keys   ·   $gate"
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = if (compact) 6.dp else 12.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val title = when {
            stale -> "Waiting for tilt…"
            round.damageCooldown > 0f -> if (round.checkpoint == null) "Try again" else "Back at checkpoint"
            round.slowdown > 0f -> "Slowed"
            round.unlocked && round.level.collectibles.isNotEmpty() -> "Goal open"
            else -> "${round.levelIndex + 1}  /  ${round.level.name}"
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = if (round.unlocked) NeonGreen else NeonText,
                fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (compact && objective != null) Text(objective, color = NeonYellow,
                fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(formatTime(round.seconds), color = if (round.seconds <= 10) NeonDanger else NeonText,
            fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text("♥".repeat(round.health) + "♡".repeat(MAX_HEALTH - round.health),
            modifier = Modifier.semantics { contentDescription = "${round.health} hearts" },
            color = NeonDanger, fontSize = 18.sp, maxLines = 1)
        if (!compact && keys != null) Text(keys, color = NeonYellow,
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (!compact && gate != null) Text(gate, color = if (round.gateOpen) NeonGreen else NeonYellow,
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        TextButton(onClick = onPause) { Text("Pause") }
    }
}

@Composable
private fun SetupPanel(
    round: SoloRound,
    landscape: Boolean,
    sensorAvailable: Boolean,
    collecting: Boolean,
    calibration: TiltCalibration,
    message: String,
    pitch: Float,
    roll: Float,
    sensitivity: Sensitivity,
    onSensitivity: (Sensitivity) -> Unit,
    onCalibrate: () -> Unit,
    onBack: () -> Unit,
    dismissedTutorialIds: Set<String>,
    onTutorialDismissed: (String) -> Unit
) {
    val level = round.level
    val preview: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("‹  Solo") }
                Spacer(Modifier.weight(1f))
                Text("LEVEL ${round.levelIndex + 1} / ${GAME_LEVELS.size}   •   ${formatTime(round.seconds)}",
                    style = MaterialTheme.typography.labelMedium, color = NeonMutedText)
            }
            Text(level.name, style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, color = NeonText)
            Text(level.description, style = MaterialTheme.typography.bodyMedium, color = NeonMutedText)
            SoloBoard(round, Modifier.fillMaxWidth().aspectRatio(1.85f))
        }
    }
    val controls: @Composable () -> Unit = {
        Surface(color = NeonSurface, shape = RoundedCornerShape(22.dp)) {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (landscape) {
                    Text(if (round.elapsed > 0) "Resume your run" else "Ready to tilt?",
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(when {
                        !sensorAvailable -> "No motion sensor available. Check your device settings."
                        collecting -> calibration.statusMessage
                        else -> message
                    },
                        color = if (sensorAvailable) NeonMutedText else NeonDanger,
                        style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    if (collecting) {
                        CalibrationProgress(calibration, Modifier.heightIn(min = 48.dp))
                    } else Button(onClick = onCalibrate, enabled = sensorAvailable,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (round.elapsed > 0) "Calibrate and resume" else "Calibrate and start",
                            fontWeight = FontWeight.Bold)
                    }
                    if (sensorAvailable) Text("Pitch %.1f°   •   Roll %.1f°".format(pitch, roll),
                        color = NeonCyan, style = MaterialTheme.typography.labelMedium)
                } else {
                    Text("Rotate to landscape", style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, color = NeonGreen)
                    Text("Turn your device sideways to calibrate. If needed, enable auto-rotate or exit split screen. The timer will wait.",
                        style = MaterialTheme.typography.bodyMedium, color = NeonMutedText, textAlign = TextAlign.Center)
                }
                SensitivityButtons(sensitivity, onSensitivity)
                // Read and dismiss tips before the clock starts. They never cover the maze.
                level.tutorialTips.filterNot { it.id in dismissedTutorialIds }.forEach { tip ->
                    Surface(color = NeonSurfaceBright, shape = RoundedCornerShape(14.dp)) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(tip.title, color = NeonPurple, style = MaterialTheme.typography.labelMedium)
                                Text(tip.message, style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = { onTutorialDismissed(tip.id) }) { Text("Got it") }
                        }
                    }
                }
            }
        }
    }
    if (landscape) {
        Row(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { preview() }
            Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { controls() }
        }
    } else {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            preview()
            controls()
        }
    }
}

@Composable
private fun SensitivityButtons(current: Sensitivity, onChange: (Sensitivity) -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Sensitivity", color = NeonMutedText, style = MaterialTheme.typography.labelMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Sensitivity.entries.forEach { option ->
                val active = option == current
                TextButton(
                    onClick = { onChange(option) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 2.dp),
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = if (active) NeonPurple else NeonSurfaceBright,
                        contentColor = if (active) NeonBackground else NeonText
                    )
                ) { Text(option.label, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun OverlayPanel(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(NeonBackground.copy(alpha = 0.76f)).padding(12.dp),
        contentAlignment = Alignment.Center) {
        Surface(modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
            color = NeonSurface, shape = RoundedCornerShape(22.dp)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content
            )
        }
    }
}

@Composable
private fun ResultPanel(round: SoloRound, previousBestScore: Int, onRetry: () -> Unit,
                        onNext: () -> Unit, onExit: () -> Unit) {
    val won = round.status == GameStatus.WON
    val last = round.levelIndex == GAME_LEVELS.lastIndex
    OverlayPanel {
        Text(when {
            won && last -> "Solo campaign complete!"
            won -> "Level complete!"
            round.health == 0 -> "Out of hearts"
            else -> "Time’s up"
        }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            color = if (won) NeonGreen else NeonDanger)
        if (won) {
            val result = round.result
            RoundAward(result.stars, result.score, previousBestScore, team = false)
            Text("${formatTime(result.elapsedSeconds)}   •   ${result.remainingHealth} / $MAX_HEALTH hearts   •   ${result.hits} hits",
                color = NeonMutedText)
            if (result.stars < 3) Text(
                "For 3 stars, finish in ${formatTime(round.level.expertTimeSeconds)} with at least 2 hearts.",
                style = MaterialTheme.typography.bodySmall, color = NeonMutedText, textAlign = TextAlign.Center)
        } else {
            Text(round.level.description, color = NeonMutedText, textAlign = TextAlign.Center)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (won) {
                OutlinedButton(onClick = onRetry) { Text("Retry") }
                Button(onClick = onNext) { Text(if (last) "Play from level 1" else "Next level") }
            } else Button(onClick = onRetry) { Text("Try again") }
        }
        TextButton(onClick = onExit) { Text("Back to solo") }
    }
}

@Composable
private fun PausePanel(round: SoloRound, onResume: () -> Unit, onSettings: () -> Unit,
                       onRestart: () -> Unit, onExit: () -> Unit) {
    OverlayPanel {
        Text("Paused", style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold, color = NeonGreen)
        Text("${round.level.name}   •   ${formatTime(round.seconds)} left   •   ${round.hits} hits",
            color = NeonText)
        Text(round.level.description, style = MaterialTheme.typography.bodyMedium,
            color = NeonMutedText, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onResume) { Text("Resume") }
            OutlinedButton(onClick = onSettings) { Text("Settings") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(onClick = onRestart) { Text("Restart level") }
            TextButton(onClick = onExit) { Text("Back to solo") }
        }
    }
}

@Composable
private fun SoloSettings(settings: PlayerSettings, onChange: (PlayerSettings) -> Unit,
                         onRecalibrate: () -> Unit, onBack: () -> Unit) {
    OverlayPanel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Game settings", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Done") }
        }
        SensitivityButtons(settings.sensitivity) { onChange(settings.copy(sensitivity = it)) }
        OutlinedButton(onClick = onRecalibrate) { Text("Recalibrate") }
        SettingSwitch("Vibration", settings.vibrationEnabled) { onChange(settings.copy(vibrationEnabled = it)) }
        SettingSwitch("Sound effects  ${(settings.soundVolume * 100).toInt()}%", settings.soundEnabled) {
            onChange(settings.copy(soundEnabled = it))
        }
        Slider(settings.soundVolume, { onChange(settings.copy(soundVolume = it)) }, enabled = settings.soundEnabled,
            modifier = Modifier.semantics { contentDescription = "Sound effects volume" })
        SettingSwitch("Music  ${(settings.musicVolume * 100).toInt()}%", settings.musicEnabled) {
            onChange(settings.copy(musicEnabled = it))
        }
        Slider(settings.musicVolume, { onChange(settings.copy(musicVolume = it)) }, enabled = settings.musicEnabled,
            modifier = Modifier.semantics { contentDescription = "Music volume" })
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange, modifier = Modifier.semantics { contentDescription = label })
    }
}
