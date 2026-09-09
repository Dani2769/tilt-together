package com.danail.tilttogether

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danail.tilttogether.ui.theme.TiltTogetherTheme
import kotlinx.coroutines.delay

@Composable
fun GameScreen(modifier: Modifier = Modifier) {
    var currentLevelIndex by remember { mutableStateOf(0) }
    val currentLevel = GAME_LEVELS[currentLevelIndex]
    var ballPosition by remember { mutableStateOf(currentLevel.start) }
    var collisionCount by remember { mutableStateOf(0) }
    var remainingSeconds by remember { mutableStateOf(currentLevel.timeLimitSeconds) }
    var gameStatus by remember { mutableStateOf(GameStatus.PLAYING) }
    var rawPitch by remember { mutableStateOf(0f) }
    var rawRoll by remember { mutableStateOf(0f) }
    var neutralPitch by remember { mutableStateOf(0f) }
    var neutralRoll by remember { mutableStateOf(0f) }
    var isCalibrated by remember { mutableStateOf(false) }
    var isCalibrating by remember { mutableStateOf(false) }
    var sensorAvailable by remember { mutableStateOf(false) }
    var tiltColliding by remember { mutableStateOf(false) }
    var sensitivity by remember { mutableStateOf(Sensitivity.MEDIUM) }
    val calibrationPitchSamples = remember { mutableListOf<Float>() }
    val calibrationRollSamples = remember { mutableListOf<Float>() }
    val currentPitchDelta by rememberUpdatedState(rawPitch - neutralPitch)
    val currentRollDelta by rememberUpdatedState(rawRoll - neutralRoll)
    val currentSensitivity by rememberUpdatedState(sensitivity)

    TiltSensorEffect(
        onReading = { pitch, roll ->
            rawPitch = pitch
            rawRoll = roll
            if (isCalibrating) {
                calibrationPitchSamples += pitch
                calibrationRollSamples += roll
            }
        },
        onAvailabilityChanged = { sensorAvailable = it }
    )

    LaunchedEffect(isCalibrating) {
        if (isCalibrating) {
            delay(1_000)
            if (calibrationPitchSamples.isNotEmpty()) {
                neutralPitch = averageAngles(calibrationPitchSamples)
                neutralRoll = averageAngles(calibrationRollSamples)
                isCalibrated = true
            }
            isCalibrating = false
        }
    }

    LaunchedEffect(gameStatus, isCalibrated) {
        while (shouldRunTimer(gameStatus, isCalibrated)) {
            delay(1_000)
            val nextClock = tickRound(remainingSeconds, gameStatus)
            remainingSeconds = nextClock.remainingSeconds
            gameStatus = nextClock.status
        }
    }

    fun move(dx: Float, dy: Float, continuous: Boolean = false) {
        if (gameStatus != GameStatus.PLAYING) return
        val result = tryMoveBall(ballPosition, dx, dy, currentLevel.obstacles)
        ballPosition = result.position
        if (result.collided && (!continuous || !tiltColliding)) collisionCount++
        if (continuous) tiltColliding = result.collided
        if (isInsideGoal(result.position, currentLevel.goal)) gameStatus = GameStatus.WON
    }

    LaunchedEffect(gameStatus, isCalibrated) {
        var previousFrameNanos = 0L
        var horizontalActive = false
        var verticalActive = false
        while (gameStatus == GameStatus.PLAYING && isCalibrated) {
            val frameNanos = withFrameNanos { it }
            if (previousFrameNanos == 0L) {
                previousFrameNanos = frameNanos
                continue
            }
            val elapsedSeconds = ((frameNanos - previousFrameNanos) / 1_000_000_000f)
                .coerceAtMost(0.05f)
            previousFrameNanos = frameNanos
            val processed = processTilt(
                pitchDelta = currentPitchDelta,
                rollDelta = currentRollDelta,
                horizontalWasActive = horizontalActive,
                verticalWasActive = verticalActive
            )
            horizontalActive = processed.horizontalActive
            verticalActive = processed.verticalActive
            val speed = TILT_SPEED_PER_SECOND * currentSensitivity.speedMultiplier
            val dx = processed.input.x * speed * elapsedSeconds
            val dy = processed.input.y * speed * elapsedSeconds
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
        remainingSeconds = currentLevel.timeLimitSeconds
        gameStatus = GameStatus.PLAYING
        tiltColliding = false
    }

    fun nextLevel() {
        val nextIndex = nextLevelIndex(currentLevelIndex, GAME_LEVELS.size)
        currentLevelIndex = nextIndex
        val nextLevel = GAME_LEVELS[nextIndex]
        ballPosition = nextLevel.start
        collisionCount = 0
        remainingSeconds = nextLevel.timeLimitSeconds
        gameStatus = GameStatus.PLAYING
        tiltColliding = false
        isCalibrated = false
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
            .background(Color(0xFFF1F4FA))
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        val onCalibrate = {
            calibrationPitchSamples.clear()
            calibrationRollSamples.clear()
            isCalibrated = false
            isCalibrating = true
        }
        val isLandscape = maxWidth > maxHeight

        LaunchedEffect(isLandscape) {
            isCalibrated = false
            tiltColliding = false
        }

        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1.25f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    GameHeader(
                        currentLevel.name,
                        currentLevelIndex,
                        statusMessage,
                        statusColor,
                        compact = true
                    )
                    Spacer(Modifier.height(8.dp))
                    AdaptiveGameBoard(currentLevel, ballPosition, Modifier.weight(1f).fillMaxWidth())
                }
                Column(
                    modifier = Modifier.weight(0.75f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly
                ) {
                    SensorPanel(
                        rawPitch, rawRoll, sensorAvailable, isCalibrated, isCalibrating,
                        sensitivity = sensitivity,
                        onCalibrate = onCalibrate,
                        onSensitivityChange = { sensitivity = sensitivity.next() },
                        stacked = true
                    )
                    StatsPanel(collisionCount, remainingSeconds, onReset = ::reset)
                    GameControls(
                        gameStatus,
                        hasNextLevel = currentLevelIndex < GAME_LEVELS.lastIndex,
                        onMove = ::move,
                        onReset = ::reset,
                        onNextLevel = ::nextLevel
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                GameHeader(currentLevel.name, currentLevelIndex, statusMessage, statusColor)
                Spacer(Modifier.height(8.dp))
                SensorPanel(
                    rawPitch, rawRoll, sensorAvailable, isCalibrated, isCalibrating,
                    sensitivity = sensitivity,
                    onCalibrate = onCalibrate,
                    onSensitivityChange = { sensitivity = sensitivity.next() }
                )
                Spacer(Modifier.height(8.dp))
                StatsPanel(collisionCount, remainingSeconds, onReset = ::reset)
                Spacer(Modifier.height(8.dp))
                AdaptiveGameBoard(currentLevel, ballPosition, Modifier.weight(1f).fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                GameControls(
                    gameStatus,
                    hasNextLevel = currentLevelIndex < GAME_LEVELS.lastIndex,
                    onMove = ::move,
                    onReset = ::reset,
                    onNextLevel = ::nextLevel
                )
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
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF3F51C5)
        )
    }
    Spacer(Modifier.height(if (compact) 2.dp else 4.dp))
    Text(
        text = "TiltTogether",
        style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.ExtraBold,
        color = Color(0xFF162039)
    )
    Text(
        text = statusMessage,
        style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
        color = statusColor,
        fontWeight = FontWeight.Medium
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
            Text(
                text = if (sensorAvailable) {
                    "Pitch %.1f°  Roll %.1f°".format(rawPitch, rawRoll)
                } else {
                    "Rotation sensor unavailable"
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF596377)
            )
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
            OutlinedButton(
                onClick = onSensitivityChange,
                enabled = !isCalibrating
            ) {
                Text(sensitivity.label)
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
                modifier = Modifier.padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                readings()
                Spacer(Modifier.height(6.dp))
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
        MetricCard("COLLISIONS", collisionCount.toString(), Modifier.weight(1f))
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
            shape = RoundedCornerShape(12.dp)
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
    onMove: (Float, Float) -> Unit,
    onReset: () -> Unit,
    onNextLevel: () -> Unit
) {
    when (gameStatus) {
        GameStatus.PLAYING -> DirectionControls(onMove = onMove)
        GameStatus.WON -> Button(onClick = onNextLevel) {
            Text(if (hasNextLevel) "Next level" else "Back to level 1")
        }
        GameStatus.LOST -> Button(onClick = onReset) { Text("Try again") }
    }
}

@Composable
private fun GameBoard(level: GameLevel, ballPosition: BallPosition, modifier: Modifier = Modifier) {
    val boardShape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .shadow(8.dp, boardShape)
            .background(Color(0xFF142039), boardShape)
            .border(2.dp, Color(0xFF2F4165), boardShape)
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            val ballRadiusPx = size.minDimension * BALL_RADIUS
            val goalRadiusPx = size.minDimension * GOAL_RADIUS
            val goalCenter = Offset(size.width * level.goal.x, size.height * level.goal.y)

            drawRect(color = Color(0xFF43506A), style = Stroke(width = 4.dp.toPx()))
            drawCircle(color = Color(0xFF46D78C), radius = goalRadiusPx, center = goalCenter)
            drawCircle(
                color = Color(0xFFB7F5D5),
                radius = goalRadiusPx * 0.62f,
                center = goalCenter,
                style = Stroke(width = 3.dp.toPx())
            )
            level.obstacles.forEach { obstacle ->
                drawRoundRect(
                    color = Color(0xFFE05A67),
                    topLeft = Offset(size.width * obstacle.left, size.height * obstacle.top),
                    size = androidx.compose.ui.geometry.Size(
                        size.width * (obstacle.right - obstacle.left),
                        size.height * (obstacle.bottom - obstacle.top)
                    ),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx())
                )
            }
            val ballCenter = Offset(size.width * ballPosition.x, size.height * ballPosition.y)
            drawCircle(Color(0xFFFFC857), ballRadiusPx, ballCenter)
            drawCircle(
                color = Color.White.copy(alpha = 0.65f),
                radius = ballRadiusPx * 0.25f,
                center = Offset(
                    ballCenter.x - ballRadiusPx * 0.3f,
                    ballCenter.y - ballRadiusPx * 0.3f
                )
            )
        }
    }
}

@Composable
private fun DirectionControls(onMove: (Float, Float) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        DirectionButton("↑", "Up") { onMove(0f, -MOVE_STEP) }
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            DirectionButton("←", "Left") { onMove(-MOVE_STEP, 0f) }
            Spacer(Modifier.width(40.dp))
            DirectionButton("→", "Right") { onMove(MOVE_STEP, 0f) }
        }
        DirectionButton("↓", "Down") { onMove(0f, MOVE_STEP) }
    }
}

@Composable
private fun DirectionButton(symbol: String, label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.size(width = 76.dp, height = 48.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4D63E8)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(symbol, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(label, fontSize = 9.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun GameScreenPreview() {
    TiltTogetherTheme { GameScreen() }
}
