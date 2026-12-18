package com.danail.tilttogether.coop

import com.danail.tilttogether.game.BallPosition
import com.danail.tilttogether.game.MAX_HEALTH

import org.junit.Assert.*
import org.junit.Test

class CoopPracticeTest {
    private fun engine() = CoopRoundEngine(1, COOP_PRACTICE, COOP_PRACTICE_INDEX).also {
        it.calibrate(true, 1); it.calibrate(false, 1)
        repeat(61) { _ -> it.tick(0.05f, 0f, 0f) }
    }
    private fun reach(engine: CoopRoundEngine, target: BallPosition, step: Int) {
        repeat(1000) {
            if (engine.state.practiceStep > step || engine.state.phase == CoopPhase.WON) return
            val dx = target.x - engine.state.ball.x
            val dy = target.y - engine.state.ball.y
            engine.tick(0.02f, (dx * 100).coerceIn(-1f, 1f), (dy * 100).coerceIn(-1f, 1f))
        }
        fail("Could not reach practice step $step: ${engine.state}")
    }

    @Test fun completeTutorialAndKeepCampaignSeparate() {
        val e = engine()
        PRACTICE_TARGETS.forEachIndexed { step, target ->
            reach(e, target, step)
            assertEquals(step + 1, e.state.practiceStep)
            assertEquals(e.state, CoopRoundState.parse(e.state.frame()))
        }
        reach(e, COOP_PRACTICE.pressureSwitch!!.position, 3)
        assertTrue(e.state.gateOpen)
        reach(e, COOP_PRACTICE.goal, 4)
        assertEquals(CoopPhase.WON, e.state.phase)
        assertNull(e.state.result)
        assertEquals(MAX_HEALTH, e.state.health)
        assertEquals(0, coopRoundDestination(e.state, true))
        assertEquals(COOP_PRACTICE_INDEX, coopRoundDestination(e.state, false))
        assertEquals(0, coopRoundDestination(CoopRoundState(1, phase = CoopPhase.WON, levelIndex = COOP_LEVELS.lastIndex), true))
        assertEquals(0, CoopRoundEngine(2, COOP_PRACTICE, COOP_PRACTICE_INDEX).state.practiceStep)
    }

    @Test fun finishingHorizontalLessonStopsExactlyAtTheTarget() {
        val e = engine()
        repeat(40) {
            if (e.state.practiceStep == 0) e.tickPlayerInputs(0.05f, 1.35f, 0f)
        }
        assertEquals(1, e.state.practiceStep)
        assertEquals(PRACTICE_TARGETS.first(), e.state.ball)
    }

    @Test fun isolatedAxesAndUnlimitedTime() {
        val e = engine()
        repeat(8000) { e.tick(0.05f, 0f, 1f) }
        assertEquals(COOP_PRACTICE.start, e.state.ball)
        assertEquals(CoopPhase.PLAYING, e.state.phase)
        assertEquals(0f, e.state.remaining, 0f)
        assertEquals(MAX_HEALTH, e.state.health)
        assertEquals(e.state, CoopRoundState.parse(e.state.frame()))
        reach(e, PRACTICE_TARGETS[0], 0)
        val position = e.state.ball
        repeat(30) { e.tick(0.05f, 1f, 0f) }
        assertEquals(position, e.state.ball)
        e.suspendRound()
        assertEquals(1, e.state.practiceStep)
        assertEquals(position, e.state.ball)
        assertEquals(e.state, CoopRoundState.parse(e.state.frame()))
    }

    @Test fun invalidPracticeStepsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            CoopRoundState.parse(CoopRoundState(1, practiceStep = 1).frame())
        }
        assertThrows(IllegalArgumentException::class.java) {
            CoopRoundState.parse(CoopRoundState(1, levelIndex = COOP_PRACTICE_INDEX, practiceStep = 5).frame())
        }
    }
}
