package com.danail.tilttogether.coop

import com.danail.tilttogether.game.TiltInput
import org.junit.Assert.*
import org.junit.Test

class CoopSwapTest {
    private fun resume(e: CoopRoundEngine) {
        e.calibrate(true, e.state.token); e.calibrate(false, e.state.token)
        repeat(61) { e.tickPlayerInputs(0.05f, 0f, 0f) }
    }

    @Test fun partnerMetersFollowTheOtherPlayerAcrossPauseAndSwap() {
        val engine = CoopRoundEngine(1, COOP_LEVELS[0], 0)
        for (swapped in listOf(false, true)) {
            resume(engine)
            assertEquals(0f, engine.state.partnerTilt(CoopRole.HOST)!!, 0f)
            engine.tickPlayerInputs(.02f, .75f, -.4f)
            val snapshot = CoopRoundState.parse(engine.state.frame())
            assertEquals(engine.state, snapshot)
            assertEquals(!swapped, snapshot.controlsHorizontal(CoopRole.HOST))
            assertEquals(swapped, snapshot.controlsHorizontal(CoopRole.GUEST))
            assertEquals(if (swapped) TiltInput(-.4f, .75f) else TiltInput(.75f, -.4f), snapshot.steering)
            assertEquals(-.4f, snapshot.partnerTilt(CoopRole.HOST)!!, 0f)
            assertEquals(.75f, snapshot.partnerTilt(CoopRole.GUEST)!!, 0f)
            engine.suspendRound()
            val paused = CoopRoundState.parse(engine.state.frame())
            assertNull(paused.partnerTilt(CoopRole.HOST))
            assertNull(paused.partnerTilt(CoopRole.GUEST))
            if (!swapped) assertTrue(engine.swapControls(paused.token))
        }
    }

    @Test fun steeringFramesAcceptFullSensitivityButRejectInvalidOrInactivePairs() {
        val state = CoopRoundState(1, phase = CoopPhase.COUNTDOWN, steering = TiltInput(-1.35f, 1.35f))
        assertEquals(state, CoopRoundState.parse(state.frame()))
        val prefix = state.frame().substringBeforeLast(' ')
        for (bad in listOf("NaN:0", "0:Infinity", "-1.36:0", "0:1.36", "1", "1:0:1")) {
            assertThrows(IllegalArgumentException::class.java) { CoopRoundState.parse("$prefix $bad") }
        }
        for (phase in listOf(CoopPhase.CALIBRATING, CoopPhase.WON, CoopPhase.LOST)) {
            assertThrows(IllegalArgumentException::class.java) {
                CoopRoundState.parse(state.copy(phase = phase).frame())
            }
        }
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
