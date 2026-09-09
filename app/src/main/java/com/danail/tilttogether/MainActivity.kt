package com.danail.tilttogether

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danail.tilttogether.ui.theme.TiltTogetherTheme
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sqrt
import kotlinx.coroutines.delay

private const val MOVE_STEP = 0.05f
private const val TILT_SPEED_PER_SECOND = 0.42f
private const val TILT_START_THRESHOLD_DEGREES = 3f
private const val TILT_STOP_THRESHOLD_DEGREES = 1.8f
private const val MAX_TILT_DEGREES = 22f
private const val TILT_RESPONSE_EXPONENT = 1.6f
private const val SENSOR_SLOW_ALPHA = 0.12f
private const val SENSOR_FAST_ALPHA = 0.35f
private const val SENSOR_FAST_CHANGE_DEGREES = 6f
private const val ROUND_DURATION_SECONDS = 45
private const val BALL_RADIUS = 0.035f
private const val GOAL_X = 0.82f
private const val GOAL_Y = 0.82f
private const val GOAL_RADIUS = 0.08f
private val START_POSITION = BallPosition(0.18f, 0.18f)

private val COURSE_OBSTACLES = listOf(
    Obstacle(left = 0.32f, top = 0.06f, right = 0.39f, bottom = 0.56f),
    Obstacle(left = 0.39f, top = 0.50f, right = 0.75f, bottom = 0.57f),
    Obstacle(left = 0.68f, top = 0.28f, right = 0.75f, bottom = 0.50f)
)

data class BallPosition(val x: Float, val y: Float)

data class Obstacle(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class MoveResult(val position: BallPosition, val collided: Boolean)

data class TiltInput(val x: Float, val y: Float)

enum class Sensitivity(val label: String, val speedMultiplier: Float) {
    LOW("Low", 0.7f),
    MEDIUM("Medium", 1f),
    HIGH("High", 1.35f);

    fun next(): Sensitivity = entries[(ordinal + 1) % entries.size]
}

data class ProcessedTilt(
    val input: TiltInput,
    val horizontalActive: Boolean,
    val verticalActive: Boolean
)

fun processTilt(
    pitchDelta: Float,
    rollDelta: Float,
    horizontalWasActive: Boolean = false,
    verticalWasActive: Boolean = false
): ProcessedTilt {
    val horizontalActive = axisIsActive(rollDelta, horizontalWasActive)
    val verticalActive = axisIsActive(-pitchDelta, verticalWasActive)
    val limitedInput = limitTiltVector(
        TiltInput(
            x = normalizeTilt(rollDelta, horizontalActive),
            y = normalizeTilt(-pitchDelta, verticalActive)
        )
    )
    return ProcessedTilt(
        input = limitedInput,
        horizontalActive = horizontalActive,
        verticalActive = verticalActive
    )
}

private fun limitTiltVector(input: TiltInput): TiltInput {
    val magnitude = sqrt(input.x * input.x + input.y * input.y)
    if (magnitude <= 1f) return input
    return TiltInput(x = input.x / magnitude, y = input.y / magnitude)
}

private fun axisIsActive(angle: Float, wasActive: Boolean): Boolean =
    if (wasActive) abs(angle) > TILT_STOP_THRESHOLD_DEGREES
    else abs(angle) >= TILT_START_THRESHOLD_DEGREES

private fun normalizeTilt(angle: Float, active: Boolean): Float {
    if (!active) return 0f
    val magnitude = abs(angle)
    val linear = ((magnitude - TILT_STOP_THRESHOLD_DEGREES) /
        (MAX_TILT_DEGREES - TILT_STOP_THRESHOLD_DEGREES)).coerceIn(0f, 1f)
    val normalized = linear.pow(TILT_RESPONSE_EXPONENT)
    return sign(angle) * normalized.coerceAtMost(1f)
}

fun smoothAngle(previous: Float, current: Float): Float {
    var difference = current - previous
    while (difference > 180f) difference -= 360f
    while (difference < -180f) difference += 360f
    val alpha = if (abs(difference) >= SENSOR_FAST_CHANGE_DEGREES) {
        SENSOR_FAST_ALPHA
    } else {
        SENSOR_SLOW_ALPHA
    }
    var smoothed = previous + alpha * difference
    while (smoothed > 180f) smoothed -= 360f
    while (smoothed < -180f) smoothed += 360f
    return smoothed
}

fun averageAngles(angles: List<Float>): Float {
    if (angles.isEmpty()) return 0f
    val averageSin = angles.sumOf { kotlin.math.sin(Math.toRadians(it.toDouble())) } / angles.size
    val averageCos = angles.sumOf { kotlin.math.cos(Math.toRadians(it.toDouble())) } / angles.size
    return Math.toDegrees(kotlin.math.atan2(averageSin, averageCos)).toFloat()
}

enum class GameStatus {
    PLAYING,
    WON,
    LOST
}

data class RoundClock(val remainingSeconds: Int, val status: GameStatus)

fun tickRound(remainingSeconds: Int, status: GameStatus): RoundClock {
    if (status != GameStatus.PLAYING || remainingSeconds <= 0) {
        return RoundClock(remainingSeconds.coerceAtLeast(0), status)
    }
    val nextSeconds = (remainingSeconds - 1).coerceAtLeast(0)
    val nextStatus = if (nextSeconds == 0) GameStatus.LOST else GameStatus.PLAYING
    return RoundClock(nextSeconds, nextStatus)
}

fun formatTime(totalSeconds: Int): String {
    val safeSeconds = totalSeconds.coerceAtLeast(0)
    return "%d:%02d".format(safeSeconds / 60, safeSeconds % 60)
}

fun tryMoveBall(
    position: BallPosition,
    dx: Float,
    dy: Float,
    obstacles: List<Obstacle> = COURSE_OBSTACLES
): MoveResult {
    var nextPosition = position
    var collided = false

    if (dx != 0f) {
        val horizontalCandidate = BallPosition(position.x + dx, position.y)
        if (isValidPosition(horizontalCandidate, obstacles)) {
            nextPosition = horizontalCandidate
        } else {
            collided = true
        }
    }

    if (dy != 0f) {
        val verticalCandidate = BallPosition(nextPosition.x, position.y + dy)
        if (isValidPosition(verticalCandidate, obstacles)) {
            nextPosition = verticalCandidate
        } else {
            collided = true
        }
    }

    return MoveResult(position = nextPosition, collided = collided)
}

private fun isValidPosition(candidate: BallPosition, obstacles: List<Obstacle>): Boolean {
    val hitsBoundary = candidate.x - BALL_RADIUS < 0f ||
        candidate.x + BALL_RADIUS > 1f ||
        candidate.y - BALL_RADIUS < 0f ||
        candidate.y + BALL_RADIUS > 1f
    val hitsObstacle = obstacles.any { obstacle ->
        circleIntersectsObstacle(candidate, obstacle)
    }
    return !hitsBoundary && !hitsObstacle
}

private fun circleIntersectsObstacle(
    center: BallPosition,
    obstacle: Obstacle
): Boolean {
    val closestX = max(obstacle.left, min(center.x, obstacle.right))
    val closestY = max(obstacle.top, min(center.y, obstacle.bottom))
    val dx = center.x - closestX
    val dy = center.y - closestY
    return dx * dx + dy * dy <= BALL_RADIUS * BALL_RADIUS
}

fun isInsideGoal(position: BallPosition): Boolean {
    val dx = position.x - GOAL_X
    val dy = position.y - GOAL_Y
    return sqrt(dx * dx + dy * dy) <= GOAL_RADIUS - BALL_RADIUS
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TiltTogetherTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    GameScreen(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

@Composable
fun GameScreen(modifier: Modifier = Modifier) {
    var ballPosition by remember { mutableStateOf(START_POSITION) }
    var collisionCount by remember { mutableStateOf(0) }
    var remainingSeconds by remember { mutableStateOf(ROUND_DURATION_SECONDS) }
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

    LaunchedEffect(gameStatus) {
        while (gameStatus == GameStatus.PLAYING) {
            delay(1_000)
            val nextClock = tickRound(remainingSeconds, gameStatus)
            remainingSeconds = nextClock.remainingSeconds
            gameStatus = nextClock.status
        }
    }

    fun move(dx: Float, dy: Float, continuous: Boolean = false) {
        if (gameStatus != GameStatus.PLAYING) return
        val result = tryMoveBall(ballPosition, dx, dy)
        ballPosition = result.position
        if (result.collided && (!continuous || !tiltColliding)) collisionCount++
        if (continuous) tiltColliding = result.collided
        if (isInsideGoal(result.position)) gameStatus = GameStatus.WON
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
        ballPosition = START_POSITION
        collisionCount = 0
        remainingSeconds = ROUND_DURATION_SECONDS
        gameStatus = GameStatus.PLAYING
        tiltColliding = false
    }

    val statusMessage = when (gameStatus) {
        GameStatus.PLAYING -> "Guide the ball into the green goal"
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
            .background(Color(0xFFF4F6FA))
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
                    GameHeader(statusMessage, statusColor, compact = true)
                    Spacer(Modifier.height(8.dp))
                    AdaptiveGameBoard(ballPosition, Modifier.weight(1f).fillMaxWidth())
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
                    GameControls(gameStatus, onMove = ::move, onReset = ::reset)
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                GameHeader(statusMessage, statusColor)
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
                AdaptiveGameBoard(ballPosition, Modifier.weight(1f).fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                GameControls(gameStatus, onMove = ::move, onReset = ::reset)
            }
        }
    }
}

@Composable
private fun GameHeader(statusMessage: String, statusColor: Color, compact: Boolean = false) {
    Text(
        text = "TiltTogether",
        style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        color = Color(0xFF172033)
    )
    Text(
        text = statusMessage,
        style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
        color = statusColor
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
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Button(
                onClick = onCalibrate,
                enabled = sensorAvailable && !isCalibrating
            ) {
                Text(
                    when {
                        isCalibrating -> "Calibrating..."
                        isCalibrated -> "Recalibrate"
                        else -> "Calibrate"
                    }
                )
            }
            Button(
                onClick = onSensitivityChange,
                enabled = !isCalibrating,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF667085))
            ) {
                Text("Sensitivity: ${sensitivity.label}")
            }
        }
    }

    if (stacked) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            readings()
            buttons()
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            readings()
            buttons()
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
        Text(
            text = "Collisions: $collisionCount",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF3E485C)
        )
        Text(
            text = "Time: ${formatTime(remainingSeconds)}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (remainingSeconds <= 10) Color(0xFFB3261E) else Color(0xFF3E485C)
        )
        Button(
            onClick = onReset,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3E485C))
        ) {
            Text("Reset")
        }
    }
}

@Composable
private fun AdaptiveGameBoard(ballPosition: BallPosition, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val boardSize = minOf(maxWidth, maxHeight)
        GameBoard(ballPosition = ballPosition, modifier = Modifier.size(boardSize))
    }
}

@Composable
private fun GameControls(
    gameStatus: GameStatus,
    onMove: (Float, Float) -> Unit,
    onReset: () -> Unit
) {
    if (gameStatus != GameStatus.PLAYING) {
        Button(onClick = onReset) { Text("Play again") }
    } else {
        DirectionControls(onMove = onMove)
    }
}

@Composable
private fun GameBoard(ballPosition: BallPosition, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(Color(0xFF182235), RoundedCornerShape(20.dp))
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
        ) {
            val ballRadiusPx = size.minDimension * BALL_RADIUS
            val goalRadiusPx = size.minDimension * GOAL_RADIUS
            val goalCenter = Offset(size.width * GOAL_X, size.height * GOAL_Y)

            drawRect(
                color = Color(0xFF43506A),
                style = Stroke(width = 4.dp.toPx())
            )
            drawCircle(
                color = Color(0xFF46D78C),
                radius = goalRadiusPx,
                center = goalCenter
            )
            drawCircle(
                color = Color(0xFFB7F5D5),
                radius = goalRadiusPx * 0.62f,
                center = goalCenter,
                style = Stroke(width = 3.dp.toPx())
            )
            COURSE_OBSTACLES.forEach { obstacle ->
                drawRoundRect(
                    color = Color(0xFFE05A67),
                    topLeft = Offset(
                        x = size.width * obstacle.left,
                        y = size.height * obstacle.top
                    ),
                    size = androidx.compose.ui.geometry.Size(
                        width = size.width * (obstacle.right - obstacle.left),
                        height = size.height * (obstacle.bottom - obstacle.top)
                    ),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx())
                )
            }
            drawCircle(
                color = Color(0xFFFFC857),
                radius = ballRadiusPx,
                center = Offset(
                    x = size.width * ballPosition.x,
                    y = size.height * ballPosition.y
                )
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.65f),
                radius = ballRadiusPx * 0.25f,
                center = Offset(
                    x = size.width * ballPosition.x - ballRadiusPx * 0.3f,
                    y = size.height * ballPosition.y - ballRadiusPx * 0.3f
                )
            )
        }
    }
}

@Composable
private fun DirectionControls(onMove: (Float, Float) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        DirectionButton(label = "Up", onClick = { onMove(0f, -MOVE_STEP) })
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            DirectionButton(label = "Left", onClick = { onMove(-MOVE_STEP, 0f) })
            Spacer(Modifier.width(56.dp))
            DirectionButton(label = "Right", onClick = { onMove(MOVE_STEP, 0f) })
        }
        DirectionButton(label = "Down", onClick = { onMove(0f, MOVE_STEP) })
    }
}

@Composable
private fun DirectionButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.size(width = 92.dp, height = 48.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF536DFE)),
        shape = RoundedCornerShape(14.dp)
    ) {
        Text(text = label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TiltSensorEffect(
    onReading: (pitch: Float, roll: Float) -> Unit,
    onAvailabilityChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val currentOnReading by rememberUpdatedState(onReading)
    val currentOnAvailabilityChanged by rememberUpdatedState(onAvailabilityChanged)

    DisposableEffect(context) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        currentOnAvailabilityChanged(rotationSensor != null)

        val listener = object : SensorEventListener {
            private val rotationMatrix = FloatArray(9)
            private val remappedMatrix = FloatArray(9)
            private val orientation = FloatArray(3)
            private var filteredPitch = 0f
            private var filteredRoll = 0f
            private var hasReading = false

            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                val (axisX, axisY) = when (context.display?.rotation ?: Surface.ROTATION_0) {
                    Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                    Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                    Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                    else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                }
                SensorManager.remapCoordinateSystem(
                    rotationMatrix,
                    axisX,
                    axisY,
                    remappedMatrix
                )
                SensorManager.getOrientation(remappedMatrix, orientation)
                val pitch = Math.toDegrees(orientation[1].toDouble()).toFloat()
                val roll = Math.toDegrees(orientation[2].toDouble()).toFloat()
                if (!hasReading) {
                    filteredPitch = pitch
                    filteredRoll = roll
                    hasReading = true
                } else {
                    filteredPitch = smoothAngle(filteredPitch, pitch)
                    filteredRoll = smoothAngle(filteredRoll, roll)
                }
                currentOnReading(filteredPitch, filteredRoll)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        if (rotationSensor != null) {
            sensorManager.registerListener(
                listener,
                rotationSensor,
                SensorManager.SENSOR_DELAY_GAME
            )
        }

        onDispose {
            sensorManager.unregisterListener(listener)
        }
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun GameScreenPreview() {
    TiltTogetherTheme {
        GameScreen()
    }
}
