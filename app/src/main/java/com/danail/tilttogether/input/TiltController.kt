package com.danail.tilttogether.input

import com.danail.tilttogether.game.ProcessedTilt
import com.danail.tilttogether.game.TiltInput

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sqrt

internal const val TILT_SPEED_PER_SECOND = 0.42f
private const val TILT_START_THRESHOLD_DEGREES = 3f
private const val TILT_STOP_THRESHOLD_DEGREES = 1.8f
private const val MAX_TILT_DEGREES = 22f
private const val TILT_RESPONSE_EXPONENT = 1.6f
private const val SENSOR_SLOW_ALPHA = 0.12f
private const val SENSOR_FAST_ALPHA = 0.35f
private const val SENSOR_FAST_CHANGE_DEGREES = 6f

// Signed shortest distance across the -180/180 degree boundary.
fun angleDelta(current: Float, neutral: Float): Float =
    ((current - neutral + 180f) % 360f + 360f) % 360f - 180f

// Speed is measured relative to the shorter board dimension on both axes.
fun tiltDisplacement(input: TiltInput, speed: Float, seconds: Float, aspectRatio: Float): TiltInput {
    val aspect = aspectRatio.coerceAtLeast(0.01f)
    val distance = speed * seconds
    return TiltInput(
        input.x * distance / maxOf(aspect, 1f),
        input.y * distance / maxOf(1f / aspect, 1f)
    )
}

fun stableCalibrationAngle(samples: List<Float>): Float? {
    if (samples.size < MIN_CALIBRATION_SAMPLES || samples.any { !it.isFinite() }) return null
    val reference = samples.first()
    val offsets = samples.map { angleDelta(it, reference) }
    if (offsets.max() - offsets.min() > 2f) return null
    return averageAngles(samples)
}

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
    return ProcessedTilt(limitedInput, horizontalActive, verticalActive)
}

internal data class SingleAxisTilt(val value: Float, val active: Boolean)

/** Apply the solo response curve and dead zone to only the player's assigned axis. */
internal fun processSingleAxisTilt(
    pitchDelta: Float, rollDelta: Float, horizontalControl: Boolean, wasActive: Boolean
): SingleAxisTilt {
    val angle = if (horizontalControl) rollDelta else -pitchDelta
    val active = axisIsActive(angle, wasActive)
    return SingleAxisTilt(normalizeTilt(angle, active), active)
}

private fun limitTiltVector(input: TiltInput): TiltInput {
    val magnitude = sqrt(input.x * input.x + input.y * input.y)
    if (magnitude <= 1f) return input
    return TiltInput(input.x / magnitude, input.y / magnitude)
}

private fun axisIsActive(angle: Float, wasActive: Boolean): Boolean =
    if (wasActive) abs(angle) > TILT_STOP_THRESHOLD_DEGREES
    else abs(angle) >= TILT_START_THRESHOLD_DEGREES

private fun normalizeTilt(angle: Float, active: Boolean): Float {
    if (!active) return 0f
    val magnitude = abs(angle)
    val linear = ((magnitude - TILT_STOP_THRESHOLD_DEGREES) /
        (MAX_TILT_DEGREES - TILT_STOP_THRESHOLD_DEGREES)).coerceIn(0f, 1f)
    return sign(angle) * linear.pow(TILT_RESPONSE_EXPONENT)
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

/**
 * Gravity points along the last row of Android's rotation matrix. Rotate that row
 * into display coordinates before taking pitch and roll. Heading is irrelevant.
 */
internal fun gravityTilt(x: Float, y: Float, z: Float, rotation: Int): NeutralTilt? {
    val normSquared = x * x + y * y + z * z
    if (!normSquared.isFinite() || normSquared < 1f) return null
    val screenX: Float
    val screenY: Float
    when (rotation) {
        Surface.ROTATION_90 -> { screenX = -y; screenY = x }
        Surface.ROTATION_180 -> { screenX = -x; screenY = -y }
        Surface.ROTATION_270 -> { screenX = y; screenY = -x }
        else -> { screenX = x; screenY = y }
    }
    val pitch = atan2(-screenY, sqrt(screenX * screenX + z * z))
    val roll = atan2(-screenX, z)
    return NeutralTilt(Math.toDegrees(pitch.toDouble()).toFloat(), Math.toDegrees(roll.toDouble()).toFloat())
}

@Composable
internal fun rememberTiltDisplayRotation(): Int {
    val view = LocalView.current
    var rotation by remember(view) { mutableIntStateOf(view.display?.rotation ?: Surface.ROTATION_0) }
    DisposableEffect(view) {
        val manager = view.context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayChanged(displayId: Int) {
                val display = view.display ?: return
                if (display.displayId == displayId) rotation = display.rotation
            }
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
        }
        // A half-turn can change the control axes without changing landscape orientation.
        manager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        rotation = view.display?.rotation ?: Surface.ROTATION_0
        onDispose { manager.unregisterDisplayListener(listener) }
    }
    return rotation
}

@Composable
internal fun TiltSensorEffect(
    onReading: (pitch: Float, roll: Float) -> Unit,
    onAvailabilityChanged: (Boolean) -> Unit,
    onCalibrationReading: (pitch: Float, roll: Float, filteredPitch: Float, filteredRoll: Float) -> Unit
) {
    val view = LocalView.current
    val currentOnReading by rememberUpdatedState(onReading)
    val currentOnAvailabilityChanged by rememberUpdatedState(onAvailabilityChanged)
    val currentCalibrationReading by rememberUpdatedState(onCalibrationReading)

    DisposableEffect(view) {
        val sensorManager = view.context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val listener = object : SensorEventListener {
            private val rotationMatrix = FloatArray(9)
            private val remappedMatrix = FloatArray(9)
            private val orientation = FloatArray(3)
            private var filteredPitch = 0f
            private var filteredRoll = 0f
            private var hasReading = false
            private var lastRotation: Int? = null

            override fun onSensorChanged(event: SensorEvent) {
                val rotation = view.display?.rotation ?: Surface.ROTATION_0
                val pitch: Float
                val roll: Float
                if (event.sensor.type == Sensor.TYPE_GRAVITY || event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                    val g = event.values
                    val tilt = gravityTilt(g[0], g[1], g[2], rotation) ?: return
                    pitch = tilt.pitch
                    roll = tilt.roll
                } else {
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                    val (axisX, axisY) = when (rotation) {
                        Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                        Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                        Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                        else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                    }
                    if (!SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, remappedMatrix)) return
                    SensorManager.getOrientation(remappedMatrix, orientation)
                    pitch = Math.toDegrees(orientation[1].toDouble()).toFloat()
                    roll = Math.toDegrees(orientation[2].toDouble()).toFloat()
                }
                if (!pitch.isFinite() || !roll.isFinite()) return
                // Never smooth an angle in one screen coordinate frame into another.
                if (!hasReading || lastRotation != rotation) {
                    filteredPitch = pitch
                    filteredRoll = roll
                    hasReading = true
                    lastRotation = rotation
                } else {
                    filteredPitch = smoothAngle(filteredPitch, pitch)
                    filteredRoll = smoothAngle(filteredRoll, roll)
                }
                currentCalibrationReading(pitch, roll, filteredPitch, filteredRoll)
                currentOnReading(filteredPitch, filteredRoll)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        // Cheaper phones sometimes provide just the accelerometer. Stop after
        // the first successful registration so only one stream drives the game.
        val registered = intArrayOf(Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR,
            Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER).any { type ->
            val sensor = sensorManager.getDefaultSensor(type) ?: return@any false
            sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        currentOnAvailabilityChanged(registered)
        onDispose { sensorManager.unregisterListener(listener) }
    }
}
