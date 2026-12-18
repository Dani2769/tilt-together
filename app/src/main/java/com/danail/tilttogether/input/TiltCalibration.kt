package com.danail.tilttogether.input

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.math.abs

internal data class NeutralTilt(val pitch: Float, val roll: Float)

internal const val MIN_CALIBRATION_SAMPLES = 10
private const val HOLD_STILL = "Hold still for one second."

/** One calibration per device; called from the same UI thread as the sensor callbacks. */
internal class TiltCalibration {
    internal class Attempt(val number: Int, private val startNanos: Long = System.nanoTime()) {
        fun fractionAt(nowNanos: Long): Float =
            ((nowNanos - startNanos) / (WINDOW_MILLIS * 1_000_000f)).coerceIn(0f, 1f)
    }

    private enum class Issue(val hint: String, val failure: String) {
        NO_SAMPLES("Waiting for motion readings.", "No motion readings. Check your sensors and retry."),
        SPARSE("Too few readings. Keep holding still.", "Too few readings. Hold still and retry."),
        MOVING("Phone moved. Hold it steady.", "Phone moved. Rest your elbows and retry."),
        SETTLING("Almost ready. Keep holding still.", "Tilt is still settling. Keep the same angle and retry.")
    }

    private class Window(val attempt: Attempt) {
        val pitches = mutableListOf<Float>()
        val rolls = mutableListOf<Float>()
        var filtered: NeutralTilt? = null
    }

    // Publish a new window once a second. The raw sample lists aren't observable.
    private var window by mutableStateOf<Window?>(null)
    internal val attempt get() = window?.attempt
    internal var statusMessage by mutableStateOf(HOLD_STILL)
        private set

    fun record(pitch: Float, roll: Float, filteredPitch: Float, filteredRoll: Float) {
        val active = window ?: return
        if (!pitch.isFinite() || !roll.isFinite() || !filteredPitch.isFinite() || !filteredRoll.isFinite()) return
        active.pitches.add(pitch)
        active.rolls.add(roll)
        active.filtered = NeutralTilt(filteredPitch, filteredRoll)
    }

    suspend fun calibrate(
        onWaiting: () -> Unit = {},
        waitForWindow: suspend (Long) -> Unit = { delay(it) }
    ): NeutralTilt? {
        check(window == null) { "A calibration is already in progress." }
        statusMessage = HOLD_STILL
        try {
            for (number in 1..MAX_ATTEMPTS) {
                val active = Window(Attempt(number))
                window = active
                waitForWindow(WINDOW_MILLIS)
                currentCoroutineContext().ensureActive()
                window = null
                val pitch = stableCalibrationAngle(active.pitches)
                val roll = stableCalibrationAngle(active.rolls)
                val latest = active.filtered
                val issue = when {
                    latest == null -> Issue.NO_SAMPLES
                    active.pitches.size < MIN_CALIBRATION_SAMPLES -> Issue.SPARSE
                    pitch == null || roll == null -> Issue.MOVING
                    abs(angleDelta(latest.pitch, pitch)) > SETTLED_DEGREES ||
                        abs(angleDelta(latest.roll, roll)) > SETTLED_DEGREES -> Issue.SETTLING
                    else -> {
                        statusMessage = "Calibrated."
                        return NeutralTilt(pitch, roll)
                    }
                }
                if (number == MAX_ATTEMPTS) {
                    statusMessage = issue.failure
                } else {
                    statusMessage = issue.hint
                    onWaiting()
                }
            }
            return null
        } finally {
            window = null
        }
    }

    companion object {
        private const val WINDOW_MILLIS = 1_000L
        const val MAX_ATTEMPTS = 10
        private const val SETTLED_DEGREES = 0.5f
    }
}
