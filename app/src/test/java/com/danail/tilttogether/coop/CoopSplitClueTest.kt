package com.danail.tilttogether.coop

import com.danail.tilttogether.game.BallPosition
import com.danail.tilttogether.game.MAX_HEALTH
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class CoopSplitClueTest {
    @Test fun eachRoleGetsOnlyItsPartOfTheClue() {
        val expected = listOf(
            SplitSide.LEFT to SplitSide.RIGHT,
            SplitSide.RIGHT to SplitSide.RIGHT,
            SplitSide.LEFT to SplitSide.LEFT,
            SplitSide.RIGHT to SplitSide.LEFT
        )
        expected.forEachIndexed { offset, (safeGate, firstKey) ->
            val puzzle = splitCluePuzzle(offset + 1)
            assertEquals(safeGate, puzzle.safeGate)
            assertEquals(firstKey, puzzle.firstKey)
            assertEquals("Take the ${safeGate.name} gate. The ${other(safeGate).name} gate costs a heart.",
                puzzle.clueFor(CoopRole.HOST))
            assertEquals("Collect the ${firstKey.name} key first, then the ${other(firstKey).name} key.",
                puzzle.clueFor(CoopRole.GUEST))
        }
    }

    @Test fun everyVariantIsWinnableAndEnforcesKeyOrder() {
        for (roundId in 1..4) {
            val e = playing(roundId)
            val puzzle = splitCluePuzzle(roundId)
            val gateX = gateX(puzzle.safeGate)
            e.moveTo(BallPosition(gateX, COOP_SPLIT_CLUE.start.y))
            e.moveTo(BallPosition(gateX, 0.63f))

            // Leaving the wrong key uncollected must not prevent reaching it later.
            val secondKey = key(other(puzzle.firstKey))
            val firstKey = key(puzzle.firstKey)
            e.moveTo(secondKey.position)
            assertTrue(e.state.collectedIds.isEmpty())
            e.moveTo(COOP_SPLIT_CLUE.goal)
            assertEquals(CoopPhase.PLAYING, e.state.phase)
            e.moveTo(firstKey.position)
            assertEquals(setOf(firstKey.id), e.state.collectedIds)
            assertEquals(e.state, CoopRoundState.parse(e.state.frame()))
            e.moveTo(secondKey.position)
            assertEquals(setOf(firstKey.id, secondKey.id), e.state.collectedIds)
            e.moveTo(COOP_SPLIT_CLUE.goal)
            assertEquals(CoopPhase.WON, e.state.phase)
            assertEquals(MAX_HEALTH, e.state.health)
            assertNull(e.state.result)
            assertEquals(e.state, CoopRoundState.parse(e.state.frame()))
        }
    }

    @Test fun theUnmarkedWrongGateCostsAHeartAndRespawnsTheBall() {
        for (roundId in 1..2) {
            val e = playing(roundId)
            val unsafeGate = other(splitCluePuzzle(roundId).safeGate)
            e.moveTo(BallPosition(gateX(unsafeGate), COOP_SPLIT_CLUE.start.y))
            // Use a single physics step so no remaining steps steer after respawn.
            repeat(300) {
                if (e.state.health == MAX_HEALTH) e.tick(0.005f, 0f, 1f)
            }
            assertEquals(MAX_HEALTH - 1, e.state.health)
            assertEquals(COOP_SPLIT_CLUE.start, e.state.ball)
            assertEquals(CoopPhase.PLAYING, e.state.phase)
            assertTrue(e.state.collectedIds.isEmpty())
        }
    }

    @Test fun noTimerAndRecalibrationKeepsTheSamePuzzleOnBothScreens() {
        val e = playing(3)
        repeat(6000) { e.tick(0.05f, 0f, 0f) }
        assertEquals(CoopPhase.PLAYING, e.state.phase)
        assertEquals(0f, e.state.remaining, 0f)
        assertTrue(e.state.elapsed > 290f)
        assertEquals(e.state, CoopRoundState.parse(e.state.frame()))

        e.suspendRound(CoopPauseReason.CONNECTION_LOST)
        val decoded = CoopRoundState.parse(e.state.frame())
        assertEquals(CoopPhase.CALIBRATING, decoded.phase)
        assertFalse(decoded.hostCalibrated || decoded.guestCalibrated)
        assertNotEquals(decoded.roundId, decoded.token)
        assertEquals(3, decoded.roundId)
        for (role in CoopRole.entries) {
            assertEquals(splitCluePuzzle(3).clueFor(role), splitCluePuzzle(decoded.roundId).clueFor(role))
        }
    }

    private fun playing(roundId: Int) =
        CoopRoundEngine(roundId, COOP_SPLIT_CLUE, COOP_SPLIT_CLUE_INDEX).also { engine ->
            engine.calibrate(true, roundId)
            engine.calibrate(false, roundId)
            repeat(62) { engine.tick(0.05f, 0f, 0f) }
            assertEquals(CoopPhase.PLAYING, engine.state.phase)
        }

    private fun CoopRoundEngine.moveTo(target: BallPosition) {
        repeat(600) {
            if (state.phase == CoopPhase.WON) return
            val dx = target.x - state.ball.x
            val dy = target.y - state.ball.y
            if (abs(dx) < 0.002f && abs(dy) < 0.002f) return
            tick(0.02f, (dx * 100f).coerceIn(-1f, 1f), (dy * 100f).coerceIn(-1f, 1f))
        }
        fail("Could not reach $target: $state")
    }

    private fun other(side: SplitSide) = if (side == SplitSide.LEFT) SplitSide.RIGHT else SplitSide.LEFT

    private fun gateX(side: SplitSide) = if (side == SplitSide.LEFT) 0.22f else 0.78f

    private fun key(side: SplitSide) = COOP_SPLIT_CLUE.collectibles.single { it.id == "split-${side.name.lowercase()}" }
}
