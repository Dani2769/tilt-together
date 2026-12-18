package com.danail.tilttogether.coop

import com.danail.tilttogether.game.BallPosition
import com.danail.tilttogether.game.GameLevel

import org.junit.Assert.*
import org.junit.Test

class PressureSwitchTest {
    private val relay = COOP_LEVELS[1]
    private val plate = relay.pressureSwitch!!
    private fun playing(level: GameLevel): CoopRoundEngine = CoopRoundEngine(1, level, 1).also {
        it.calibrate(true, 1); it.calibrate(false, 1)
        repeat(61) { _ -> it.tick(0.05f, 0f, 0f) }
    }

    @Test fun continuousHoldOpensGateAndPausePreservesOpenedGate() {
        val engine = playing(relay.copy(start = plate.position))
        repeat(19) { engine.tick(0.05f, 0f, 0f) }
        assertFalse(engine.state.gateOpen)
        assertTrue(engine.state.switchHold > 0f)
        assertEquals(engine.state, CoopRoundState.parse(engine.state.frame()))
        repeat(20) { engine.tick(0.05f, 0f, 0f) }
        assertFalse(engine.state.gateOpen)
        engine.tick(0.05f, 0f, 0f)
        assertTrue(engine.state.gateOpen)
        assertEquals(2f, engine.state.switchHold, 0f)
        repeat(30) { engine.tick(0.05f, -1f, 0f) }
        assertTrue(engine.state.gateOpen)
        engine.suspendRound()
        assertTrue(engine.state.gateOpen)
        assertEquals(engine.state, CoopRoundState.parse(engine.state.frame()))
        assertFalse(CoopRoundEngine(2, relay, 1).state.gateOpen)
    }

    @Test fun leavingEarlyAndPausingResetPartialHold() {
        val engine = playing(relay.copy(start = plate.position))
        repeat(15) { engine.tick(0.05f, 0f, 0f) }
        repeat(20) { engine.tick(0.05f, -1f, 0f) }
        assertEquals(0f, engine.state.switchHold, 0f)
        assertFalse(engine.state.gateOpen)
        val paused = playing(relay.copy(start = plate.position))
        repeat(15) { paused.tick(0.05f, 0f, 0f) }
        paused.suspendRound()
        assertEquals(0f, paused.state.switchHold, 0f)
        repeat(60) { paused.tick(0.05f, 0f, 0f) }
        assertFalse(paused.state.gateOpen)
    }

    @Test fun closedGateBlocksEntireLowerPassage() {
        for (y in listOf(0.68f, 0.8f, 0.96f)) {
            val engine = playing(relay.copy(start = BallPosition(0.28f, y)))
            repeat(80) { engine.tick(0.05f, 1f, 0f) }
            assertTrue(engine.state.ball.x < plate.gate.left)
            assertFalse(engine.state.gateOpen)
        }
        val engine = playing(relay.copy(start = plate.position))
        repeat(41) { engine.tick(0.05f, 0f, 0f) }
        // Move below the fixed wall's lower corner before crossing the open gate.
        repeat(10) { engine.tick(0.05f, 0f, 1f) }
        repeat(60) { engine.tick(0.05f, 1f, 0f) }
        assertTrue(engine.state.ball.x > plate.gate.right)
    }

    @Test fun invalidSharedSwitchStateIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            CoopRoundState.parse(CoopRoundState(1, switchHold = Float.NaN).frame())
        }
        assertThrows(IllegalArgumentException::class.java) {
            CoopRoundState.parse(CoopRoundState(1, gateOpen = true).frame())
        }
        assertThrows(IllegalArgumentException::class.java) {
            CoopRoundState.parse(CoopRoundState(1, levelIndex = 0, gateOpen = true, switchHold = 2f).frame())
        }
    }
}
