package com.danail.tilttogether.input

import com.danail.tilttogether.game.Sensitivity

import com.danail.tilttogether.game.TiltInput

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class TiltRegressionTest {
    @Test fun gravityFallbackTracksTheSameTiltInBothLandscapeDirections() {
        // A right tilt with the top edge raised, in all four display rotations.
        val samples = listOf(
            gravityTilt(-3f, 2f, 9f, 0),
            gravityTilt(2f, 3f, 9f, 1),
            gravityTilt(3f, -2f, 9f, 2),
            gravityTilt(-2f, -3f, 9f, 3)
        )
        val flat = gravityTilt(0f, 0f, 9.81f, 0)!!
        assertEquals(0f, flat.pitch, .001f)
        assertEquals(0f, flat.roll, .001f)
        for (tilt in samples.filterNotNull()) {
            assertEquals(-11.905f, tilt.pitch, .01f)
            assertEquals(18.435f, tilt.roll, .01f)
            val input = processTilt(tilt.pitch, tilt.roll).input
            assertTrue(input.x > 0f && input.y > 0f)
        }
        assertEquals(4, samples.filterNotNull().size)
    }

    @Test fun invalidGravityReadingsCannotMoveTheBallOrCalibrate() {
        assertNull(gravityTilt(0f, 0f, 0f, 0))
        assertNull(gravityTilt(Float.NaN, 1f, 9f, 1))
        assertNull(gravityTilt(1f, 9f, Float.POSITIVE_INFINITY, 2))
    }

    @Test fun calibratedAnglesCrossBoundaryWithoutSuddenMovement() {
        assertEquals(2f, angleDelta(-179f, 179f), 0.001f)
        assertEquals(-2f, angleDelta(179f, -179f), 0.001f)
        assertEquals(TiltInput(0f, 0f), processTilt(0f, angleDelta(-179f, 179f)).input)
    }

    @Test fun eachCoopAxisMatchesSoloAndIgnoresTiltOnTheOtherAxis() {
        for (angle in listOf(-30f, -10f, -3f, -2f, 0f, 2f, 3f, 10f, 30f)) {
            for (wasActive in listOf(false, true)) {
                val horizontal = processSingleAxisTilt(22f, angle, true, wasActive)
                val soloHorizontal = processTilt(0f, angle, horizontalWasActive = wasActive)
                val vertical = processSingleAxisTilt(angle, -22f, false, wasActive)
                val soloVertical = processTilt(angle, 0f, verticalWasActive = wasActive)
                assertEquals(soloHorizontal.input.x, horizontal.value, 0.00001f)
                assertEquals(soloHorizontal.horizontalActive, horizontal.active)
                assertEquals(soloVertical.input.y, vertical.value, 0.00001f)
                assertEquals(soloVertical.verticalActive, vertical.active)
            }
        }
    }

    @Test fun equalTiltTravelsEqualPixelDistancesInBothOrientations() {
        for ((width, height) in listOf(1600f to 720f, 720f to 1600f, 800f to 800f)) {
            for (sensitivity in Sensitivity.entries) {
                val speed = TILT_SPEED_PER_SECOND * sensitivity.speedMultiplier
                val horizontal = tiltDisplacement(TiltInput(1f, 0f), speed, 0.02f, width / height)
                val vertical = tiltDisplacement(TiltInput(0f, 1f), speed, 0.02f, width / height)
                val diagonal = tiltDisplacement(processTilt(-30f, 30f).input, speed, 0.02f, width / height)
                assertEquals(horizontal.x * width, vertical.y * height, 0.001f)
                assertEquals(diagonal.x * width, diagonal.y * height, 0.001f)
                assertEquals(horizontal.x * width,
                    sqrt(diagonal.x * width * diagonal.x * width + diagonal.y * height * diagonal.y * height), 0.001f)
            }
        }
    }

    @Test fun displacementIsConsistentAcrossFrameRates() {
        val input = processTilt(-12f, 8f).input
        val at30 = tiltDisplacement(input, 0.42f, 1f / 30f, 2f)
        val at120 = tiltDisplacement(input, 0.42f, 1f / 120f, 2f)
        assertEquals(at30.x * 30, at120.x * 120, 0.0001f)
        assertEquals(at30.y * 30, at120.y * 120, 0.0001f)
    }

    @Test fun calibrationRejectsMovementSparseAndInvalidReadings() {
        assertNull(stableCalibrationAngle(emptyList()))
        assertNull(stableCalibrationAngle(List(9) { 0f }))
        assertNull(stableCalibrationAngle(List(50) { it * 0.2f }))
        assertNull(stableCalibrationAngle(List(50) { if (it == 25) 8f else 0f }))
        assertNull(stableCalibrationAngle(List(50) { Float.NaN }))
    }

    @Test fun calibrationAcceptsStableHoldsIncludingAngleBoundary() {
        assertEquals(-45f, stableCalibrationAngle(List(50) { if (it % 2 == 0) -45.3f else -44.7f })!!, 0.001f)
        val boundary = stableCalibrationAngle(List(50) { if (it % 2 == 0) 179.5f else -179.5f })!!
        assertTrue(abs(boundary) > 179f)
    }
}
