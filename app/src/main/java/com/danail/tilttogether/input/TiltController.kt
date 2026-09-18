package com.danail.tilttogether.input

import com.danail.tilttogether.game.ProcessedTilt
import com.danail.tilttogether.game.TiltInput

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs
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
    if (samples.size < 10 || samples.any { !it.isFinite() }) return null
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

@Composable
internal fun TiltSensorEffect(
    onReading: (pitch: Float, roll: Float) -> Unit,
    onAvailabilityChanged: (Boolean) -> Unit,
    onCalibrationReading: (pitch: Float, roll: Float) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val currentOnReading by rememberUpdatedState(onReading)
    val currentOnAvailabilityChanged by rememberUpdatedState(onAvailabilityChanged)
    val currentCalibrationReading by rememberUpdatedState(onCalibrationReading)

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
                SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, remappedMatrix)
                SensorManager.getOrientation(remappedMatrix, orientation)
                val pitch = Math.toDegrees(orientation[1].toDouble()).toFloat()
                val roll = Math.toDegrees(orientation[2].toDouble()).toFloat()
                currentCalibrationReading(pitch, roll)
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
            sensorManager.registerListener(listener, rotationSensor, SensorManager.SENSOR_DELAY_GAME)
        }
        onDispose { sensorManager.unregisterListener(listener) }
    }
}
