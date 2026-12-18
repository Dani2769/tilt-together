package com.danail.tilttogether.input

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TiltCalibrationTest {
    @Test fun oneSecondProgressIsClampedToTheCurrentWindow() {
        val attempt = TiltCalibration.Attempt(1, startNanos = 5_000_000_000L)
        assertEquals(0f, attempt.fractionAt(4_999_999_999L), 0f)
        assertEquals(0.5f, attempt.fractionAt(5_500_000_000L), 0f)
        assertEquals(1f, attempt.fractionAt(6_000_000_000L), 0f)
        assertEquals(1f, attempt.fractionAt(7_000_000_000L), 0f)
    }

    @Test fun calibrationReportsWhyEachFreshWindowIsNeeded() = runBlocking {
        val calibration = TiltCalibration()
        val hints = mutableListOf<String>()
        var count = 0
        val result = calibration.calibrate(onWaiting = { hints += calibration.statusMessage }) {
            assertEquals(++count, calibration.attempt!!.number)
            when (count) {
                1 -> Unit
                2 -> repeat(9) { calibration.record(0f, 0f, 0f, 0f) }
                3 -> repeat(10) { calibration.record(it.toFloat(), 0f, 0f, 0f) }
                4 -> repeat(10) { calibration.record(0f, 0f, 1f, 0f) }
                5 -> repeat(10) { calibration.record(0f, 0f, 0f, 0f) }
                else -> error("The fifth window should have settled")
            }
        }
        assertNeutral(result, 0f, 0f)
        assertEquals(4, hints.distinct().size)
        assertTrue(hints[0].contains("motion readings"))
        assertTrue(hints[1].contains("Too few"))
        assertTrue(hints[2].contains("moved"))
        assertTrue(hints[3].contains("Almost ready"))
        assertNull(calibration.attempt)
    }

    @Test fun sensorSilenceEndsWithSpecificAdviceAndRetryStartsFresh() = runBlocking {
        val calibration = TiltCalibration()
        val initial = calibration.statusMessage
        assertNull(calibration.calibrate(waitForWindow = {}))
        assertTrue(calibration.statusMessage.contains("No motion readings"))
        assertNull(calibration.attempt)
        val retry = calibration.calibrate(waitForWindow = {
            assertEquals(initial, calibration.statusMessage)
            assertEquals(1, calibration.attempt!!.number)
            repeat(10) { calibration.record(0f, 0f, 0f, 0f) }
        })
        assertNeutral(retry, 0f, 0f)
    }

    @Test fun stableWindowSucceedsOnFirstAttempt() = runBlocking {
        val calibration = TiltCalibration()
        var windows = 0
        val result = calibration.calibrate(waitForWindow = { millis ->
            assertEquals(1_000L, millis)
            windows++
            // The settling limit is inclusive on both axes.
            repeat(10) { calibration.record(20f, -30f, 20.5f, -30.5f) }
        })

        assertNeutral(result, pitch = 20f, roll = -30f)
        assertEquals(1, windows)
    }

    @Test fun movingAndUnsettledWindowsAreRejectedBeforeASteadyWindow() = runBlocking {
        val calibration = TiltCalibration()
        var windows = 0
        val result = calibration.calibrate(waitForWindow = {
            when (++windows) {
                1 -> repeat(10) { index ->
                    calibration.record(if (index == 0) 10f else 15f, 25f, 15f, 25f)
                }
                2 -> repeat(10) { calibration.record(15f, 25f, 14f, 25f) }
                3 -> repeat(10) { calibration.record(15f, 25f, 15f, 26f) }
                4 -> repeat(10) { calibration.record(15f, 25f, 15f, 25f) }
                else -> error("Expected the fourth window to pass")
            }
        })

        assertNeutral(result, pitch = 15f, roll = 25f)
        assertEquals(4, windows)
    }

    @Test fun sparseOrInvalidWindowsCannotAccumulateIntoAResult() = runBlocking {
        val calibration = TiltCalibration()
        // Readings before calibration starts must not count.
        repeat(20) { calibration.record(15f, 25f, 15f, 25f) }
        var windows = 0
        val result = calibration.calibrate(waitForWindow = { millis ->
            assertEquals(1_000L, millis)
            windows++
            repeat(9) { calibration.record(15f, 25f, 15f, 25f) }
            calibration.record(Float.NaN, 25f, 15f, 25f)
            calibration.record(15f, 25f, 15f, Float.POSITIVE_INFINITY)
        })

        assertNull(result)
        assertEquals(10, windows)
        val retry = calibration.calibrate(waitForWindow = {
            repeat(10) { calibration.record(-20f, 40f, -20f, 40f) }
        })
        assertNeutral(retry, pitch = -20f, roll = 40f)
    }

    @Test fun stableRollCrossingAngleBoundaryStillSettles() = runBlocking {
        val calibration = TiltCalibration()
        val result = calibration.calibrate(waitForWindow = {
            repeat(10) { index ->
                calibration.record(10f, if (index % 2 == 0) 179.5f else -179.5f, 10f, -179.75f)
            }
        })

        assertNeutral(result, pitch = 10f, roll = 180f)
    }

    @Test fun overlappingPlayersKeepSeparateCalibrationReadings() = runBlocking {
        val host = TiltCalibration()
        val guest = TiltCalibration()
        val hostResult = host.calibrate(waitForWindow = {
            repeat(5) { host.record(12f, -21f, 12f, -21f) }
            val guestResult = guest.calibrate(waitForWindow = {
                repeat(10) { guest.record(-34f, 43f, -34f, 43f) }
            })
            assertNeutral(guestResult, pitch = -34f, roll = 43f)
            repeat(5) { host.record(12f, -21f, 12f, -21f) }
        })

        assertNeutral(hostResult, pitch = 12f, roll = -21f)
    }

    @Test fun cancelledAttemptCannotSupplyReadingsToTheNextCalibration() = runBlocking {
        val calibration = TiltCalibration()
        val cancelled = runCatching {
            calibration.calibrate(waitForWindow = {
                repeat(10) { calibration.record(20f, 30f, 20f, 30f) }
                throw CancellationException("Left calibration")
            })
        }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
        assertNull(calibration.attempt)

        val result = calibration.calibrate(waitForWindow = {})
        assertNull(result)
    }

    private fun assertNeutral(result: NeutralTilt?, pitch: Float, roll: Float) {
        assertNotNull(result)
        checkNotNull(result)
        assertEquals(0f, angleDelta(result.pitch, pitch), 0.001f)
        assertEquals(0f, angleDelta(result.roll, roll), 0.001f)
    }
}
