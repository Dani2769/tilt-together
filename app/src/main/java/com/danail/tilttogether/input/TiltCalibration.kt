package com.danail.tilttogether.input

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.math.abs

internal data class NeutralTilt(val pitch: Float, val roll: Float)

/** One calibration per device; called from the same UI thread as the sensor callbacks. */
internal class TiltCalibration {
    private class Window {
        val pitches = mutableListOf<Float>()
        val rolls = mutableListOf<Float>()
        var filtered: NeutralTilt? = null

        fun settledNeutral(): NeutralTilt? {
            val pitch = stableCalibrationAngle(pitches) ?: return null
            val roll = stableCalibrationAngle(rolls) ?: return null
            val latest = filtered ?: return null
            return if (abs(angleDelta(latest.pitch, pitch)) <= SETTLED_DEGREES &&
                abs(angleDelta(latest.roll, roll)) <= SETTLED_DEGREES
            ) NeutralTilt(pitch, roll) else null
        }
    }

    private var window: Window? = null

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
        try {
            repeat(MAX_ATTEMPTS) { attempt ->
                val active = Window()
                window = active
                waitForWindow(WINDOW_MILLIS)
                currentCoroutineContext().ensureActive()
                window = null
                active.settledNeutral()?.let { return it }
                if (attempt + 1 < MAX_ATTEMPTS) onWaiting()
            }
            return null
        } finally {
            window = null
        }
    }

    private companion object {
        const val WINDOW_MILLIS = 1_000L
        const val MAX_ATTEMPTS = 10
        const val SETTLED_DEGREES = 0.5f
    }
}
