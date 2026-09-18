package com.danail.tilttogether.coop

import org.junit.Assert.*
import org.junit.Test

class CoopSwapTest {
    private fun resume(e: CoopRoundEngine) {
        e.calibrate(true, e.state.token); e.calibrate(false, e.state.token)
        repeat(61) { e.tickPlayerInputs(0.05f, 0f, 0f) }
    }

    @Test fun swappedHostMovesVerticallyAndGuestHorizontally() {
        val e = CoopRoundEngine(1, COOP_LEVELS[0], 0)
        assertFalse(e.swapControls(1))
        resume(e)
        assertFalse(e.swapControls(1))
        e.suspendRound()
        val paused = e.state
        e.calibrate(true, paused.token)
        assertTrue(e.swapControls(paused.token))
        assertTrue(e.state.controlsSwapped)
        assertFalse(e.state.hostCalibrated || e.state.guestCalibrated)
        assertEquals(paused.ball, e.state.ball)
        assertEquals(paused.remaining, e.state.remaining, 0f)
        assertEquals(paused.roundId, e.state.roundId)
        assertFalse(e.swapControls(paused.token))
        e.calibrate(true, paused.token)
        assertFalse(e.state.hostCalibrated)
        assertEquals(e.state, CoopRoundState.parse(e.state.frame()))
        resume(e)
        val start = e.state.ball
        e.tickPlayerInputs(0.05f, 1f, 0f)
        assertEquals(start.x, e.state.ball.x, 0f)
        assertTrue(e.state.ball.y > start.y)
        val second = e.state.ball
        e.tickPlayerInputs(0.05f, 0f, 1f)
        assertTrue(e.state.ball.x > second.x)
        assertEquals(second.y, e.state.ball.y, 0f)
        e.suspendRound()
        assertTrue(e.swapControls(e.state.token))
        assertFalse(e.state.controlsSwapped)
        assertFalse(CoopRoundEngine(20, COOP_LEVELS[0], 0).state.controlsSwapped)
    }

    @Test fun practiceRejectsSwappingAndInvalidWireState() {
        val e = CoopRoundEngine(1, COOP_PRACTICE, COOP_PRACTICE_INDEX)
        e.suspendRound()
        assertFalse(e.swapControls(e.state.token))
        assertFalse(e.state.controlsSwapped)
        assertThrows(IllegalArgumentException::class.java) {
            CoopRoundState.parse(e.state.copy(controlsSwapped = true).frame())
        }
    }
}
