package com.danail.tilttogether.solo

import com.danail.tilttogether.game.LevelResult
import com.danail.tilttogether.game.Sensitivity

import com.danail.tilttogether.audio.GameAudioController
import com.danail.tilttogether.audio.GameSound
import com.danail.tilttogether.audio.SoloMusicScene
import com.danail.tilttogether.game.BallPosition
import com.danail.tilttogether.game.DAMAGE_COOLDOWN_SECONDS
import com.danail.tilttogether.game.GAME_LEVELS
import com.danail.tilttogether.game.GameBoard
import com.danail.tilttogether.game.GameLevel
import com.danail.tilttogether.game.GameStatus
import com.danail.tilttogether.game.MAX_HEALTH
import com.danail.tilttogether.game.Obstacle
import com.danail.tilttogether.game.PlayerSettings
import com.danail.tilttogether.game.RAPID_WALL_HIT_THRESHOLD
import com.danail.tilttogether.game.RAPID_WALL_HIT_WINDOW_SECONDS
import com.danail.tilttogether.game.TutorialTip
import com.danail.tilttogether.game.WALL_SLOWDOWN_MULTIPLIER
import com.danail.tilttogether.game.WALL_SLOWDOWN_SECONDS
import com.danail.tilttogether.game.ballIntersectsAnyObstacle
import com.danail.tilttogether.game.calculateLevelResult
import com.danail.tilttogether.game.checkpointAt
import com.danail.tilttogether.game.collectibleIdsAt
import com.danail.tilttogether.game.formatTime
import com.danail.tilttogether.game.isGoalUnlocked
import com.danail.tilttogether.game.isInsideGoal
import com.danail.tilttogether.game.movementIntersectsAnyObstacle
import com.danail.tilttogether.game.movingObstaclesAt
import com.danail.tilttogether.game.nextLevelIndex
import com.danail.tilttogether.game.obstaclesAt
import com.danail.tilttogether.game.shouldRunTimer
import com.danail.tilttogether.game.takeDamage
import com.danail.tilttogether.game.tickRound
import com.danail.tilttogether.game.tryMoveBall
import com.danail.tilttogether.input.TILT_SPEED_PER_SECOND
import com.danail.tilttogether.input.TiltSensorEffect
import com.danail.tilttogether.input.angleDelta
import com.danail.tilttogether.input.processTilt
import com.danail.tilttogether.input.stableCalibrationAngle
import com.danail.tilttogether.input.tiltDisplacement

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.danail.tilttogether.ui.theme.TiltTogetherTheme
import kotlinx.coroutines.delay
import kotlin.math.sign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner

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
    modifier: Modifier = Modifier
) {
    var currentLevelIndex by remember { mutableStateOf(initialLevelIndex) }
    val currentLevel = GAME_LEVELS[currentLevelIndex]
    var ballPosition by remember { mutableStateOf(currentLevel.start) }
    var collisionCount by remember { mutableStateOf(0) }
    var remainingHealth by remember { mutableStateOf(MAX_HEALTH) }
    var collectedIds by remember { mutableStateOf(emptySet<String>()) }
    var activeCheckpointId by remember { mutableStateOf<String?>(null) }
    var respawnPosition by remember { mutableStateOf(currentLevel.start) }
    var damageCooldownRemaining by remember { mutableStateOf(0f) }
    var rapidWallHitCount by remember { mutableStateOf(0) }
    var lastWallHitSeconds by remember { mutableStateOf(-100f) }
    var wallSlowdownRemaining by remember { mutableStateOf(0f) }
    var remainingSeconds by remember { mutableStateOf(currentLevel.timeLimitSeconds) }
    var levelElapsedSeconds by remember { mutableStateOf(0f) }
    var boardAspectRatio by remember { mutableStateOf(1f) }
    var gameStatus by remember { mutableStateOf(GameStatus.PLAYING) }
    var rawPitch by remember { mutableStateOf(0f) }
    var rawRoll by remember { mutableStateOf(0f) }
    var neutralPitch by remember { mutableStateOf(0f) }
    var neutralRoll by remember { mutableStateOf(0f) }
    var isCalibrated by remember { mutableStateOf(false) }
    var isCalibrating by remember { mutableStateOf(false) }
    var calibrationMessage by remember { mutableStateOf("Hold still in a comfortable position.") }
    var isPaused by remember { mutableStateOf(false) }
    var sensorAvailable by remember { mutableStateOf(false) }
    var tiltColliding by remember { mutableStateOf(false) }
    var sensitivity by remember { mutableStateOf(initialSensitivity) }
    var levelResult by remember { mutableStateOf<LevelResult?>(null) }
    var waitingForLandscape by rememberSaveable { mutableStateOf(false) }
    var activeTutorialTip by remember { mutableStateOf<TutorialTip?>(null) }
    val view = LocalView.current
    val context = LocalContext.current
    val lifecycleOwner = view.findViewTreeLifecycleOwner()
    var appInForeground by remember { mutableStateOf(true) }
    val audioController = remember(context.applicationContext) {
        GameAudioController(context.applicationContext)
    }
    DisposableEffect(audioController) {
        onDispose {
            audioController.release()
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> appInForeground = true
                Lifecycle.Event.ON_STOP -> appInForeground = false
                else -> Unit
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }
    SideEffect {
        onMusicSceneChange(if (isPaused || !isCalibrated) SoloMusicScene.MENU else SoloMusicScene.GAME)
    }
    fun playSound(sound: GameSound) {
        if (soundEnabled) audioController.play(sound, soundVolume)
    }
    val calibrationPitchSamples = remember { mutableListOf<Float>() }
    val calibrationRollSamples = remember { mutableListOf<Float>() }
    val currentPitchDelta by rememberUpdatedState(angleDelta(rawPitch, neutralPitch))
    val currentRollDelta by rememberUpdatedState(angleDelta(rawRoll, neutralRoll))
    val currentSensitivity by rememberUpdatedState(sensitivity)
    val runtimeSettings = PlayerSettings(
        sensitivity = sensitivity,
        vibrationEnabled = vibrationEnabled,
        soundEnabled = soundEnabled,
        soundVolume = soundVolume,
        musicEnabled = musicEnabled,
        musicVolume = musicVolume
    )

    TiltSensorEffect(
        onReading = { pitch, roll ->
            rawPitch = pitch
            rawRoll = roll
        },
        onCalibrationReading = { pitch, roll ->
            if (isCalibrating) {
                calibrationPitchSamples += pitch
                calibrationRollSamples += roll
            }
        },
        onAvailabilityChanged = { sensorAvailable = it }
    )

    LaunchedEffect(isCalibrating) {
        if (isCalibrating) {
            calibrationMessage = "Hold still in a comfortable position."
            var attempts = 0
            while (isCalibrating && attempts < 10) {
                calibrationPitchSamples.clear()
                calibrationRollSamples.clear()
                delay(1_000)
                val pitch = stableCalibrationAngle(calibrationPitchSamples)
                val roll = stableCalibrationAngle(calibrationRollSamples)
                // Wait for the gameplay filter to catch up after rotating the phone.
                if (pitch != null && roll != null &&
                    kotlin.math.abs(angleDelta(rawPitch, pitch)) <= 0.5f &&
                    kotlin.math.abs(angleDelta(rawRoll, roll)) <= 0.5f
                ) {
                    neutralPitch = pitch
                    neutralRoll = roll
                    isCalibrated = true
                    break
                }
                calibrationMessage = "Waiting for a steady hold. Keep the phone still."
                attempts++
            }
            if (!isCalibrated) calibrationMessage = "Could not get steady readings. Hold still and try again."
            isCalibrating = false
        }
    }

    LaunchedEffect(gameStatus, isCalibrated, isPaused) {
        while (shouldRunTimer(gameStatus, isCalibrated, isPaused)) {
            delay(1_000)
            val nextClock = tickRound(remainingSeconds, gameStatus)
            remainingSeconds = nextClock.remainingSeconds
            gameStatus = nextClock.status
            if (nextClock.status == GameStatus.LOST) playSound(GameSound.GAME_OVER)
        }
    }

    LaunchedEffect(currentLevelIndex, gameStatus, isCalibrated, isPaused, dismissedTutorialIds) {
        activeTutorialTip = null
        if (gameStatus == GameStatus.PLAYING && isCalibrated && !isPaused) {
            val tip = currentLevel.tutorialTips.firstOrNull { it.id !in dismissedTutorialIds }
            if (tip != null) {
                activeTutorialTip = tip
                delay(4_500)
                if (activeTutorialTip?.id == tip.id) {
                    activeTutorialTip = null
                    onTutorialDismissed(tip.id)
                }
            }
        }
    }

    fun applyDamageAndRespawn(): Boolean {
        if (gameStatus != GameStatus.PLAYING || damageCooldownRemaining > 0f) return false
        ballPosition = respawnPosition
        collisionCount++
        val damage = takeDamage(remainingHealth, gameStatus)
        remainingHealth = damage.remainingHealth
        gameStatus = damage.status
        playSound(if (damage.status == GameStatus.LOST) GameSound.GAME_OVER else GameSound.DAMAGE)
        damageCooldownRemaining = DAMAGE_COOLDOWN_SECONDS
        tiltColliding = false
        if (vibrationEnabled) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        return true
    }

    fun move(dx: Float, dy: Float, continuous: Boolean = false) {
        if (gameStatus != GameStatus.PLAYING) return
        val liveMovingObstacles = movingObstaclesAt(currentLevel, levelElapsedSeconds)
        if (movementIntersectsAnyObstacle(
                ballPosition,
                dx,
                dy,
                liveMovingObstacles,
                boardAspectRatio
            ) && applyDamageAndRespawn()
        ) {
            return
        }
        val result = tryMoveBall(
            ballPosition,
            dx,
            dy,
            obstaclesAt(currentLevel, levelElapsedSeconds),
            boardAspectRatio
        )
        ballPosition = result.position
        if (ballIntersectsAnyObstacle(
                result.position,
                currentLevel.hazards.map { it.bounds },
                boardAspectRatio
            ) && applyDamageAndRespawn()
        ) return
        checkpointAt(result.position, currentLevel, boardAspectRatio)?.let { checkpoint ->
            if (checkpoint.id != activeCheckpointId) playSound(GameSound.CHECKPOINT)
            activeCheckpointId = checkpoint.id
            respawnPosition = checkpoint.position
        }
        val wasGoalUnlocked = isGoalUnlocked(currentLevel, collectedIds)
        val foundIds = collectibleIdsAt(result.position, currentLevel, boardAspectRatio) - collectedIds
        val updatedCollectedIds = collectedIds + foundIds
        if (foundIds.isNotEmpty()) playSound(GameSound.KEY)
        collectedIds = updatedCollectedIds
        if (result.collided && (!continuous || !tiltColliding)) {
            collisionCount++
            playSound(GameSound.COLLISION)
            rapidWallHitCount = if (
                levelElapsedSeconds - lastWallHitSeconds <= RAPID_WALL_HIT_WINDOW_SECONDS
            ) rapidWallHitCount + 1 else 1
            lastWallHitSeconds = levelElapsedSeconds
            if (rapidWallHitCount >= RAPID_WALL_HIT_THRESHOLD) {
                rapidWallHitCount = 0
                wallSlowdownRemaining = WALL_SLOWDOWN_SECONDS
                val rebound = tryMoveBall(
                    result.position,
                    dx = -sign(dx) * 0.025f,
                    dy = -sign(dy) * 0.025f,
                    obstacles = obstaclesAt(currentLevel, levelElapsedSeconds),
                    boardAspectRatio = boardAspectRatio
                )
                ballPosition = rebound.position
                if (vibrationEnabled) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
        }
        if (continuous) tiltColliding = result.collided
        val goalUnlocked = isGoalUnlocked(currentLevel, updatedCollectedIds)
        if (!wasGoalUnlocked && goalUnlocked) playSound(GameSound.GOAL_UNLOCKED)
        if (goalUnlocked &&
            isInsideGoal(result.position, currentLevel.goal, boardAspectRatio)
        ) {
            gameStatus = GameStatus.WON
            playSound(GameSound.COMPLETE)
            levelResult = calculateLevelResult(currentLevel, remainingSeconds, remainingHealth, collisionCount)
            onLevelCompleted(currentLevelIndex, levelResult!!)
        }
    }

    LaunchedEffect(gameStatus, isCalibrated, isPaused) {
        var previousFrameNanos = 0L
        var horizontalActive = false
        var verticalActive = false
        while (gameStatus == GameStatus.PLAYING && isCalibrated && !isPaused) {
            val frameNanos = withFrameNanos { it }
            if (previousFrameNanos == 0L) {
                previousFrameNanos = frameNanos
                continue
            }
            val elapsedSeconds = ((frameNanos - previousFrameNanos) / 1_000_000_000f)
                .coerceAtMost(0.05f)
            previousFrameNanos = frameNanos
            levelElapsedSeconds += elapsedSeconds
            damageCooldownRemaining = (damageCooldownRemaining - elapsedSeconds).coerceAtLeast(0f)
            wallSlowdownRemaining = (wallSlowdownRemaining - elapsedSeconds).coerceAtLeast(0f)
            val liveMovingObstacles = movingObstaclesAt(currentLevel, levelElapsedSeconds)
            if (ballIntersectsAnyObstacle(ballPosition, liveMovingObstacles, boardAspectRatio) &&
                applyDamageAndRespawn()
            ) {
                continue
            }
            val processed = processTilt(
                pitchDelta = currentPitchDelta,
                rollDelta = currentRollDelta,
                horizontalWasActive = horizontalActive,
                verticalWasActive = verticalActive
            )
            horizontalActive = processed.horizontalActive
            verticalActive = processed.verticalActive
            val slowdownMultiplier = if (wallSlowdownRemaining > 0f) WALL_SLOWDOWN_MULTIPLIER else 1f
            val speed = TILT_SPEED_PER_SECOND * currentSensitivity.speedMultiplier * slowdownMultiplier
            val displacement = tiltDisplacement(processed.input, speed, elapsedSeconds, boardAspectRatio)
            val dx = displacement.x
            val dy = displacement.y
            if (dx != 0f || dy != 0f) {
                move(dx, dy, continuous = true)
            } else {
                tiltColliding = false
            }
        }
    }

    fun reset() {
        ballPosition = currentLevel.start
        collisionCount = 0
        remainingHealth = MAX_HEALTH
        collectedIds = emptySet()
        activeCheckpointId = null
        respawnPosition = currentLevel.start
        damageCooldownRemaining = 0f
        rapidWallHitCount = 0
        lastWallHitSeconds = -100f
        wallSlowdownRemaining = 0f
        remainingSeconds = currentLevel.timeLimitSeconds
        levelElapsedSeconds = 0f
        gameStatus = GameStatus.PLAYING
        isPaused = false
        tiltColliding = false
        levelResult = null
    }

    fun nextLevel() {
        val nextIndex = nextLevelIndex(currentLevelIndex, GAME_LEVELS.size)
        currentLevelIndex = nextIndex
        val nextLevel = GAME_LEVELS[nextIndex]
        ballPosition = nextLevel.start
        collisionCount = 0
        remainingHealth = MAX_HEALTH
        collectedIds = emptySet()
        activeCheckpointId = null
        respawnPosition = nextLevel.start
        damageCooldownRemaining = 0f
        rapidWallHitCount = 0
        lastWallHitSeconds = -100f
        wallSlowdownRemaining = 0f
        remainingSeconds = nextLevel.timeLimitSeconds
        levelElapsedSeconds = 0f
        gameStatus = GameStatus.PLAYING
        isPaused = false
        tiltColliding = false
        isCalibrated = false
        levelResult = null
        waitingForLandscape = false
    }

    val statusMessage = when (gameStatus) {
        GameStatus.PLAYING -> when {
            isCalibrating -> "Hold still - the round starts after calibration"
            !isCalibrated -> "Calibrate to start the round"
            else -> "Guide the ball into the green goal"
        }
        GameStatus.WON -> "Goal reached with ${formatTime(remainingSeconds)} remaining!"
        GameStatus.LOST -> "Time is up!"
    }
    val statusColor = when (gameStatus) {
        GameStatus.PLAYING -> Color(0xFF596377)
        GameStatus.WON -> Color(0xFF087A4B)
        GameStatus.LOST -> Color(0xFFB3261E)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF09051B), Color(0xFF120A2D), Color(0xFF05030E))
                )
            )
    ) {
        val isLandscape = maxWidth > maxHeight
        val onCalibrate = {
            calibrationPitchSamples.clear()
            calibrationRollSamples.clear()
            isCalibrated = false
            if (isLandscape) {
                isCalibrating = true
            } else {
                waitingForLandscape = true
            }
        }
        LaunchedEffect(maxWidth, maxHeight) {
            boardAspectRatio = maxWidth.value / maxHeight.value
        }

        LaunchedEffect(isLandscape) {
            isCalibrated = false
            tiltColliding = false
            isCalibrating = false
        }

        LaunchedEffect(isLandscape, waitingForLandscape) {
            if (isLandscape && waitingForLandscape) {
                waitingForLandscape = false
                calibrationPitchSamples.clear()
                calibrationRollSamples.clear()
                isCalibrating = true
            }
        }

        if (waitingForLandscape && !isLandscape) {
            RotateToLandscapeScreen()
        } else if (gameStatus == GameStatus.PLAYING && !isCalibrated) {
            CalibrationScreen(
                level = currentLevel,
                levelIndex = currentLevelIndex,
                rawPitch = rawPitch,
                rawRoll = rawRoll,
                sensorAvailable = sensorAvailable,
                isCalibrating = isCalibrating,
                calibrationMessage = calibrationMessage,
                sensitivity = sensitivity,
                isLandscape = isLandscape,
                onCalibrate = onCalibrate,
                onSensitivityChange = { sensitivity = it; onSensitivityChanged(it) }
            )
        } else {
            GameplayLayout(
                level = currentLevel,
                levelIndex = currentLevelIndex,
                ballPosition = ballPosition,
                collisionCount = collisionCount,
                remainingHealth = remainingHealth,
                collectedIds = collectedIds,
                activeCheckpointId = activeCheckpointId,
                levelElapsedSeconds = levelElapsedSeconds,
                damageImmune = damageCooldownRemaining > 0f,
                wallPenaltyActive = wallSlowdownRemaining > 0f,
                remainingSeconds = remainingSeconds,
                gameStatus = gameStatus,
                obstacles = obstaclesAt(currentLevel, levelElapsedSeconds),
                sensitivity = sensitivity,
                onSensitivityChange = { sensitivity = it; onSensitivityChanged(it) },
                isPaused = isPaused,
                onPause = { isPaused = true },
                onResume = { isPaused = false },
                onRecalibrate = {
                    calibrationPitchSamples.clear()
                    calibrationRollSamples.clear()
                    isPaused = true
                    isCalibrated = false
                    isCalibrating = true
                },
                onExitToLobby = onExitToLobby,
                onReset = ::reset,
                onNextLevel = ::nextLevel,
                levelResult = levelResult,
                playerSettings = runtimeSettings,
                onSettingsChanged = onSettingsChanged,
                tutorialTip = activeTutorialTip,
                onDismissTutorial = { tip ->
                    activeTutorialTip = null
                    onTutorialDismissed(tip.id)
                }
            )
        }
    }
}

@Composable
private fun RotateToLandscapeScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF05030E))
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 96.dp, height = 164.dp)
                    .border(4.dp, Color(0xFF28F0FF), RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "↻",
                    style = MaterialTheme.typography.displayMedium,
                    color = Color(0xFFFF3CAC),
                    modifier = Modifier.graphicsLayer(rotationZ = -20f)
                )
            }
            Text(
                "ROTATE YOUR PHONE",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
                color = Color(0xFFF7F4FF)
            )
            Text(
                "Turn your phone sideways to calibrate and start.",
                style = MaterialTheme.typography.bodyLarge,
                color = Color(0xFFB8B2D8)
            )
        }
    }
}

@Composable
private fun CalibrationScreen(
    level: GameLevel,
    levelIndex: Int,
    rawPitch: Float,
    rawRoll: Float,
    sensorAvailable: Boolean,
    isCalibrating: Boolean,
    calibrationMessage: String,
    sensitivity: Sensitivity,
    isLandscape: Boolean,
    onCalibrate: () -> Unit,
    onSensitivityChange: (Sensitivity) -> Unit
) {
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(if (isLandscape) 0.58f else 1f)
                .border(1.dp, Color(0xFF8B5CFF), RoundedCornerShape(28.dp)),
            shape = RoundedCornerShape(28.dp),
            color = Color(0xFF15112B),
            tonalElevation = 4.dp
        ) {
            Column(
                modifier = Modifier.padding(
                    horizontal = 24.dp,
                    vertical = if (isLandscape) 10.dp else 20.dp
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (isLandscape) 6.dp else 12.dp)
            ) {
                LevelBadge(level.name, levelIndex)
                Text(
                    "Ready to tilt?",
                    style = if (isLandscape) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFFF7F4FF)
                )
                Text(
                    if (isCalibrating || calibrationMessage.startsWith("Could not")) calibrationMessage
                    else "Hold the phone comfortably, then calibrate. The timer starts when calibration finishes.",
                    style = if (isLandscape) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFB8B2D8),
                    maxLines = 2
                )
                if (isCalibrating) CircularProgressIndicator(color = Color(0xFF28F0FF))
                Text(
                    if (sensorAvailable) "Pitch %.1f°  •  Roll %.1f°".format(rawPitch, rawRoll) else "Rotation sensor unavailable",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (sensorAvailable) Color(0xFF43FF9C) else Color(0xFFFF5370)
                )
                SensitivitySelector(sensitivity, onSensitivityChange, compact = isLandscape)
                Button(
                    onClick = onCalibrate,
                    enabled = sensorAvailable && !isCalibrating,
                    modifier = Modifier.fillMaxWidth().height(if (isLandscape) 44.dp else 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFF3CAC),
                        contentColor = Color(0xFF09051B),
                        disabledContainerColor = Color(0xFF4A416A),
                        disabledContentColor = Color(0xFFB8B2D8)
                    )
                ) {
                    Text(
                        if (isCalibrating) "Calibrating…" else "Calibrate and start",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun GameplayLayout(
    level: GameLevel,
    levelIndex: Int,
    ballPosition: BallPosition,
    collisionCount: Int,
    remainingHealth: Int,
    collectedIds: Set<String>,
    activeCheckpointId: String?,
    levelElapsedSeconds: Float,
    damageImmune: Boolean,
    wallPenaltyActive: Boolean,
    remainingSeconds: Int,
    gameStatus: GameStatus,
    obstacles: List<Obstacle>,
    sensitivity: Sensitivity,
    onSensitivityChange: (Sensitivity) -> Unit,
    isPaused: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRecalibrate: () -> Unit,
    onExitToLobby: () -> Unit,
    onReset: () -> Unit,
    onNextLevel: () -> Unit,
    levelResult: LevelResult?,
    playerSettings: PlayerSettings,
    onSettingsChanged: (PlayerSettings) -> Unit,
    tutorialTip: TutorialTip?,
    onDismissTutorial: (TutorialTip) -> Unit
) {
    var settingsExpanded by remember { mutableStateOf(false) }
    BackHandler {
        if (settingsExpanded) settingsExpanded = false else onPause()
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        GameBoardWithResult(
            level, ballPosition, obstacles, collectedIds, activeCheckpointId, levelElapsedSeconds,
            damageImmune, wallPenaltyActive, gameStatus, collisionCount, remainingSeconds,
            remainingHealth, levelIndex, onReset, onNextLevel, Modifier.fillMaxSize(), levelResult
        )
        Row(
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xE015112B), tonalElevation = 4.dp) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("TIME", style = MaterialTheme.typography.labelSmall, color = Color(0xFF28F0FF))
                    Text(
                        formatTime(remainingSeconds),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (remainingSeconds <= 10) Color(0xFFFF5370) else Color(0xFFF7F4FF)
                    )
                }
            }
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xE015112B), tonalElevation = 4.dp) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("HEALTH", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFF3CAC))
                    Text(
                        "♥".repeat(remainingHealth) + "♡".repeat(MAX_HEALTH - remainingHealth),
                        style = MaterialTheme.typography.titleLarge,
                        color = Color(0xFFFF3CAC)
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = tutorialTip != null && !isPaused,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(20.dp)
        ) {
            tutorialTip?.let { tip ->
                TutorialBanner(tip = tip, onDismiss = { onDismissTutorial(tip) })
            }
        }
        if (!isPaused) {
            Button(
                onClick = onPause,
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xE0211A42),
                    contentColor = Color(0xFF28F0FF)
                )
            ) { Text("Pause / Menu") }
        } else if (settingsExpanded) {
            InGameSettingsOverlay(
                settings = playerSettings.copy(sensitivity = sensitivity),
                onSettingsChange = { updated ->
                    onSensitivityChange(updated.sensitivity)
                    onSettingsChanged(updated)
                },
                onRecalibrate = {
                    settingsExpanded = false
                    onRecalibrate()
                },
                onClose = { settingsExpanded = false }
            )
        } else {
            PauseOverlay(
                onResume = onResume,
                onOpenSettings = { settingsExpanded = true },
                onReset = onReset,
                onExitToLobby = onExitToLobby
            ) {
                GameHud(level, levelIndex, collisionCount, collectedIds.size)
            }
        }
    }
}

@Composable
private fun TutorialBanner(tip: TutorialTip, onDismiss: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xF0211A42),
        tonalElevation = 8.dp,
        modifier = Modifier.border(1.dp, Color(0xFF28F0FF), RoundedCornerShape(18.dp))
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f, fill = false)) {
                Text(tip.title, color = Color(0xFF28F0FF), fontWeight = FontWeight.Black)
                Text(tip.message, color = Color(0xFFF7F4FF), style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onDismiss) { Text("GOT IT", color = Color(0xFFFFE45E)) }
        }
    }
}

@Composable
private fun GameHud(
    level: GameLevel,
    levelIndex: Int,
    hits: Int,
    collectedCount: Int,
    modifier: Modifier = Modifier
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LevelBadge(level.name, levelIndex)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            MetricCard("HITS", hits.toString(), Modifier.weight(1f))
            if (level.collectibles.isNotEmpty()) {
                MetricCard("KEYS", "$collectedCount/${level.collectibles.size}", Modifier.weight(1f), Color(0xFFFFE45E))
            }
        }
    }
}

@Composable
private fun InGameSettingsOverlay(
    settings: PlayerSettings,
    onSettingsChange: (PlayerSettings) -> Unit,
    onRecalibrate: () -> Unit,
    onClose: () -> Unit
) {
    Surface(Modifier.fillMaxSize(), color = Color(0xE605030E)) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .border(1.dp, Color(0xFF8B5CFF), RoundedCornerShape(24.dp)),
                shape = RoundedCornerShape(24.dp),
                color = Color(0xFF15112B)
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "⚙ GAME SETTINGS",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Black,
                        color = Color(0xFF28F0FF)
                    )
                    SensitivitySelector(
                        sensitivity = settings.sensitivity,
                        onSensitivityChange = { onSettingsChange(settings.copy(sensitivity = it)) },
                        compact = false
                    )
                    OutlinedButton(onClick = onRecalibrate, modifier = Modifier.fillMaxWidth()) {
                        Text("RECALIBRATE")
                    }
                    InGameSettingSwitch("Collision vibration", settings.vibrationEnabled) {
                        onSettingsChange(settings.copy(vibrationEnabled = it))
                    }
                    InGameSettingSwitch("Sound effects", settings.soundEnabled) {
                        onSettingsChange(settings.copy(soundEnabled = it))
                    }
                    InGameVolumeSlider("SFX", settings.soundVolume, settings.soundEnabled) {
                        onSettingsChange(settings.copy(soundVolume = it))
                    }
                    InGameSettingSwitch("Background music", settings.musicEnabled) {
                        onSettingsChange(settings.copy(musicEnabled = it))
                    }
                    InGameVolumeSlider("MUSIC", settings.musicVolume, settings.musicEnabled) {
                        onSettingsChange(settings.copy(musicVolume = it))
                    }
                    Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                        Text("BACK TO MENU", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun InGameSettingSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color(0xFFF7F4FF))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun InGameVolumeSlider(label: String, value: Float, enabled: Boolean, onValueChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("$label ${(value * 100).toInt()}%", modifier = Modifier.width(100.dp), color = Color(0xFFB8B2D8))
        Slider(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            valueRange = 0f..1f,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun PauseOverlay(
    onResume: () -> Unit,
    onOpenSettings: () -> Unit,
    onReset: () -> Unit,
    onExitToLobby: () -> Unit,
    stats: @Composable () -> Unit
) {
    Surface(Modifier.fillMaxSize(), color = Color(0xCC05030E)) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color(0xFF15112B),
                modifier = Modifier.fillMaxWidth(0.72f).border(1.dp, Color(0xFF8B5CFF), RoundedCornerShape(24.dp))
            ) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("PAUSED", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = Color(0xFF28F0FF))
                    stats()
                    Button(onClick = onResume, modifier = Modifier.fillMaxWidth()) { Text("RESUME") }
                    Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) { Text("⚙ SETTINGS") }
                    TextButton(onClick = onReset) { Text("Restart level") }
                    TextButton(onClick = onExitToLobby) { Text("Return to lobby") }
                }
            }
        }
    }
}

@Composable
private fun SensitivitySelector(
    sensitivity: Sensitivity,
    onSensitivityChange: (Sensitivity) -> Unit,
    compact: Boolean = false
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (!compact) {
            Text("Sensitivity", style = MaterialTheme.typography.labelMedium, color = Color(0xFFB8B2D8))
        }
        Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF211A42)) {
            Row(
                modifier = Modifier.padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Sensitivity.entries.forEach { option ->
                    val selected = option == sensitivity
                    TextButton(
                        onClick = { onSensitivityChange(option) },
                        colors = ButtonDefaults.textButtonColors(
                            containerColor = if (selected) Color(0xFF28F0FF) else Color.Transparent,
                            contentColor = if (selected) Color(0xFF070516) else Color(0xFFF7F4FF)
                        ),
                        shape = RoundedCornerShape(11.dp)
                    ) {
                        Text(
                            if (compact && option == Sensitivity.MEDIUM) "Med" else option.label,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LevelBadge(levelName: String, levelIndex: Int) {
    Surface(shape = RoundedCornerShape(50), color = Color(0xFF211A42)) {
        Text(
            "LEVEL ${levelIndex + 1} OF ${GAME_LEVELS.size}  •  ${levelName.uppercase()}",
            Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF28F0FF)
        )
    }
}

@Composable
private fun GameBoardWithResult(
    level: GameLevel,
    ballPosition: BallPosition,
    obstacles: List<Obstacle>,
    collectedIds: Set<String>,
    activeCheckpointId: String?,
    levelElapsedSeconds: Float,
    damageImmune: Boolean,
    wallPenaltyActive: Boolean,
    status: GameStatus,
    hits: Int,
    seconds: Int,
    remainingHealth: Int,
    levelIndex: Int,
    onReset: () -> Unit,
    onNextLevel: () -> Unit,
    modifier: Modifier = Modifier,
    levelResult: LevelResult? = null
) {
    Box(modifier, contentAlignment = Alignment.Center) {
            GameBoard(
                level = level,
                ballPosition = ballPosition,
                obstacles = obstacles,
                collectedIds = collectedIds,
                goalUnlocked = isGoalUnlocked(level, collectedIds),
                activeCheckpointId = activeCheckpointId,
                animationSeconds = levelElapsedSeconds,
                damageImmune = damageImmune,
                wallPenaltyActive = wallPenaltyActive,
                modifier = Modifier.fillMaxSize()
            )
            if (status != GameStatus.PLAYING) {
                Surface(shape = RoundedCornerShape(24.dp), color = Color(0xF215112B), tonalElevation = 8.dp) {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            if (status == GameStatus.WON) "Level complete!" else if (remainingHealth == 0) "No lives left" else "Time's up",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (status == GameStatus.WON) Color(0xFF43FF9C) else Color(0xFFFF5370)
                        )
                        if (status == GameStatus.WON && levelResult != null) {
                            Text("${"★".repeat(levelResult.stars)}${"☆".repeat(3 - levelResult.stars)}", style = MaterialTheme.typography.headlineMedium, color = Color(0xFFFFE45E))
                            Text("${levelResult.score} points", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color(0xFF28F0FF))
                            Text("Time ${formatTime(levelResult.elapsedSeconds)}  •  ${levelResult.remainingHealth}/$MAX_HEALTH health  •  ${levelResult.hits} hits", color = Color(0xFFB8B2D8))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = onReset) { Text("Retry") }
                                Button(onClick = onNextLevel) { Text(if (levelIndex < GAME_LEVELS.lastIndex) "Next level" else "Level 1") }
                            }
                        } else {
                            Text("Try the level again", color = Color(0xFFB8B2D8))
                            Button(onClick = onReset) { Text("Try again") }
                        }
                    }
                }
            }
    }
}

@Composable
private fun GameHeader(
    levelName: String,
    levelIndex: Int,
    statusMessage: String,
    statusColor: Color,
    compact: Boolean = false
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = Color(0xFFE4E9FF)
    ) {
        Text(
            text = "LEVEL ${levelIndex + 1} OF ${GAME_LEVELS.size}  •  ${levelName.uppercase()}",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = if (compact) 3.dp else 5.dp),
            style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF3F51C5)
        )
    }
    Spacer(Modifier.height(if (compact) 2.dp else 4.dp))
    Text(
        text = "TiltTogether",
        style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.ExtraBold,
        color = Color(0xFF162039)
    )
    Text(
        text = statusMessage,
        style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge,
        color = statusColor,
        fontWeight = FontWeight.Medium,
        maxLines = if (compact) 2 else 3
    )
}

@Composable
private fun SensorPanel(
    rawPitch: Float,
    rawRoll: Float,
    sensorAvailable: Boolean,
    isCalibrated: Boolean,
    isCalibrating: Boolean,
    sensitivity: Sensitivity,
    onCalibrate: () -> Unit,
    onSensitivityChange: () -> Unit,
    stacked: Boolean = false
) {
    val readings: @Composable () -> Unit = {
        Column(horizontalAlignment = if (stacked) Alignment.CenterHorizontally else Alignment.Start) {
            if (!stacked || !isCalibrated) {
                Text(
                    text = if (sensorAvailable) {
                        "Pitch %.1f°  Roll %.1f°".format(rawPitch, rawRoll)
                    } else {
                        "Rotation sensor unavailable"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF596377)
                )
            }
            Text(
                text = when {
                    isCalibrating -> "Hold still - calibrating..."
                    isCalibrated -> "Tilt control active"
                    else -> "Calibrate before tilting"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (isCalibrated) Color(0xFF087A4B) else Color(0xFF8A5A00)
            )
        }
    }
    val buttons: @Composable () -> Unit = {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(onClick = onCalibrate, enabled = sensorAvailable && !isCalibrating) {
                Text(
                    when {
                        isCalibrating -> "Calibrating..."
                        isCalibrated -> "Recalibrate"
                        else -> "Calibrate"
                    }
                )
            }
            TextButton(
                onClick = onSensitivityChange,
                enabled = !isCalibrating,
                colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFF3F51C5))
            ) {
                Text(if (stacked) sensitivity.label else "Sensitivity: ${sensitivity.label}")
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        tonalElevation = 2.dp
    ) {
        if (stacked) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                readings()
                Spacer(Modifier.height(2.dp))
                buttons()
            }
        } else {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                readings()
                buttons()
            }
        }
    }
}

@Composable
private fun StatsPanel(collisionCount: Int, remainingSeconds: Int, onReset: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        MetricCard("HITS", collisionCount.toString(), Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        MetricCard(
            "TIME",
            formatTime(remainingSeconds),
            Modifier.weight(1f),
            valueColor = if (remainingSeconds <= 10) Color(0xFFB3261E) else Color(0xFF162039)
        )
        Spacer(Modifier.width(8.dp))
        OutlinedButton(
            onClick = onReset,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF3F51C5))
        ) {
            Text("Reset")
        }
    }
}

@Composable
private fun MetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = Color(0xFF162039)
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color.White,
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color(0xFF7A8499))
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = valueColor)
        }
    }
}

@Composable
private fun AdaptiveGameBoard(
    level: GameLevel,
    ballPosition: BallPosition,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val boardSize = minOf(maxWidth, maxHeight)
        GameBoard(level = level, ballPosition = ballPosition, modifier = Modifier.size(boardSize))
    }
}

@Composable
private fun GameControls(
    gameStatus: GameStatus,
    hasNextLevel: Boolean,
    onReset: () -> Unit,
    onNextLevel: () -> Unit
) {
    when (gameStatus) {
        GameStatus.PLAYING -> Text(
            text = "Tilt the phone to move",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF596377)
        )
        GameStatus.WON -> Button(onClick = onNextLevel) {
            Text(if (hasNextLevel) "Next level" else "Back to level 1")
        }
        GameStatus.LOST -> Button(onClick = onReset) { Text("Try again") }
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun GameScreenPreview() {
    TiltTogetherTheme { GameScreen() }
}
