package com.danail.tilttogether.coop

import com.danail.tilttogether.game.Sensitivity

import com.danail.tilttogether.audio.GameSound
import com.danail.tilttogether.game.BallPosition
import com.danail.tilttogether.game.Checkpoint
import com.danail.tilttogether.game.Collectible
import com.danail.tilttogether.game.GameLevel
import com.danail.tilttogether.game.HazardZone
import com.danail.tilttogether.game.MAX_HEALTH
import com.danail.tilttogether.game.MovementAxis
import com.danail.tilttogether.game.MovingObstacle
import com.danail.tilttogether.game.Obstacle
import com.danail.tilttogether.game.WALL_SLOWDOWN_MULTIPLIER
import com.danail.tilttogether.game.ballIntersectsAnyObstacle
import com.danail.tilttogether.input.TILT_SPEED_PER_SECOND

import org.junit.Assert.*
import org.junit.Test

class CoopRoundTest {
    @Test fun inputGraceFreezesStaleControlsWithoutPrematurePause() {
        val now = 10_000_000_000L
        assertTrue(coopInputsFresh(now, now, now - 200_000_000L))
        assertFalse(coopInputsFresh(now, now, now - 1_500_000_000L))
        assertNull(coopInputPauseReason(now, now, now - 1_500_000_000L))
        assertEquals(CoopPauseReason.HOST_INPUT, coopInputPauseReason(now, now - 3_100_000_000L, now))
        assertEquals(CoopPauseReason.GUEST_INPUT, coopInputPauseReason(now, now, now - 3_100_000_000L))
    }

    @Test fun pauseReasonSurvivesWireAndClearsAfterBothCalibrate() {
        CoopPauseReason.entries.forEach { reason ->
            val engine = CoopRoundEngine(1)
            engine.suspendRound(reason)
            assertEquals(reason, CoopRoundState.parse(engine.state.frame()).pauseReason)
            engine.calibrate(true, engine.state.token)
            assertEquals(reason, engine.state.pauseReason)
            engine.calibrate(false, engine.state.token)
            assertNull(engine.state.pauseReason)
            assertEquals(CoopPhase.COUNTDOWN, engine.state.phase)
        }
    }

    @Test fun campaignProgressionRetryAndFinalLevelWrap() {
        COOP_LEVELS.indices.forEach { index ->
            val won = CoopRoundState(10, phase = CoopPhase.WON, levelIndex = index)
            assertEquals(index, coopRoundDestination(won, false))
            assertEquals((index + 1) % COOP_LEVELS.size, coopRoundDestination(won, true))
            assertEquals(index, coopRoundDestination(won.copy(phase = CoopPhase.LOST), false))
            assertNull(coopRoundDestination(won.copy(phase = CoopPhase.LOST), true))
            assertNull(coopRoundDestination(won.copy(phase = CoopPhase.PLAYING), false))
            val fresh = CoopRoundEngine(20, COOP_LEVELS[index], index).state
            assertEquals(fresh, CoopRoundState.parse(fresh.frame()))
            assertEquals(COOP_LEVELS[index].start, fresh.ball)
            assertEquals(COOP_LEVELS[index].timeLimitSeconds.toFloat(), fresh.remaining, 0f)
            assertTrue(fresh.collectedIds.isEmpty())
            assertNull(fresh.activeCheckpointId)
            assertEquals(MAX_HEALTH, fresh.health)
            assertEquals(CoopPhase.CALIBRATING, fresh.phase)
            assertFalse(fresh.hostCalibrated)
            assertFalse(fresh.guestCalibrated)
        }
    }

    @Test fun countdownFeedbackEmitsOncePerBeatAndStart() {
        val engine = playing()
        assertEquals(listOf(GameSound.COUNTDOWN, GameSound.COUNTDOWN, GameSound.COUNTDOWN, GameSound.GO),
            engine.state.events.map { it.sound })
        val events = engine.state.events
        repeat(10) { engine.tick(0.02f, 0f, 0f) }
        assertEquals(events, engine.state.events)
        assertEquals(engine.state, CoopRoundState.parse(engine.state.frame()))
        engine.suspendRound()
        assertTrue(unseenCoopEvents(engine.state.events, 0, engine.state.token).isEmpty())
        engine.calibrate(true, engine.state.token); engine.calibrate(false, engine.state.token)
        val fresh = unseenCoopEvents(engine.state.events, events.last().id, engine.state.token)
        assertEquals(listOf(GameSound.COUNTDOWN), fresh.map { it.sound })
        assertTrue(unseenCoopEvents(engine.state.events, fresh.last().id, engine.state.token).isEmpty())
    }

    @Test fun feedbackCursorHandlesBatchedEventsAndMutedConsumption() {
        val events = listOf(CoopFeedbackEvent(1, 1, GameSound.KEY), CoopFeedbackEvent(2, 1, GameSound.GOAL_UNLOCKED))
        assertEquals(events, unseenCoopEvents(events, 0, 1))
        val consumedWhileMuted = events.last().id
        assertTrue(unseenCoopEvents(events, consumedWhileMuted, 1).isEmpty())
        assertEquals(listOf(events.last()), unseenCoopEvents(events, 1, 1))
    }

    @Test fun originalRelayLayoutsCanBeCompletedAtDifferentPatrolPhases() {
        for (level in ORIGINAL_COOP_LEVELS) for (wait in listOf(0, 25, 60, 100)) {
            val engine = playing(level)
            repeat(wait) { engine.tick(0.05f, 0f, 0f) }
            fun go(x: Float, y: Float) {
                repeat(600) {
                    val dx = x - engine.state.ball.x
                    val dy = y - engine.state.ball.y
                    if (kotlin.math.abs(dx) < 0.002f && kotlin.math.abs(dy) < 0.002f) return
                    engine.tick(0.02f, (dx * 100f).coerceIn(-1f, 1f), (dy * 100f).coerceIn(-1f, 1f))
                    if (engine.state.phase == CoopPhase.WON) return
                }
                fail("Unreachable waypoint $x,$y: ${engine.state}")
            }
            go(0.16f, 0.5f); go(0.16f, 0.80f); go(0.16f, 0.72f)
            level.pressureSwitch?.let { plate ->
                go(plate.position.x, plate.position.y)
                repeat(41) { engine.tick(0.05f, 0f, 0f) }
                assertTrue(engine.state.gateOpen)
                go(0.20f, 0.72f)
            }
            go(0.50f, 0.72f); go(0.50f, 0.50f); go(0.50f, 0.23f)
            go(0.80f, 0.23f); go(0.90f, 0.23f); go(0.90f, 0.50f)
            assertEquals(CoopPhase.WON, engine.state.phase)
            assertEquals(level.collectibles.size, engine.state.collectedIds.size)
            assertEquals(level.checkpoints.firstOrNull()?.id, engine.state.activeCheckpointId)
            assertEquals(MAX_HEALTH, engine.state.health)
            val sounds = engine.state.events.map { it.sound }
            assertEquals(level.collectibles.size, sounds.count { it == GameSound.KEY })
            assertEquals(level.checkpoints.size, sounds.count { it == GameSound.CHECKPOINT })
            assertEquals(if (level.collectibles.isEmpty()) 0 else 1, sounds.count { it == GameSound.GOAL_UNLOCKED })
            assertEquals(1, sounds.count { it == GameSound.COMPLETE })
        }
    }

    @Test fun threeSeparateRapidWallHitsSlowBallWithoutDamage() {
        val level = basicLevel.copy(start = BallPosition(0.025f, 0.5f), obstacles = emptyList())
        val engine = playing(level)
        repeat(3) { engine.tick(0.05f, -1f, 0f); engine.tick(0.01f, 0f, 0f) }
        assertEquals(3, engine.state.hits)
        assertTrue(engine.state.slowdownRemaining > 1f)
        assertEquals(1, engine.state.events.count { it.sound == GameSound.SLOWDOWN })
        assertEquals(MAX_HEALTH, engine.state.health)
        val before = engine.state.ball.x
        engine.tick(0.05f, 1f, 0f)
        assertEquals(TILT_SPEED_PER_SECOND * 0.05f / COOP_ASPECT * WALL_SLOWDOWN_MULTIPLIER,
            engine.state.ball.x - before, 0.00001f)
        val frozen = engine.state
        engine.suspendRound()
        repeat(40) { engine.tick(0.05f, 1f, 1f) }
        assertEquals(frozen.elapsed, engine.state.elapsed, 0f)
        assertEquals(frozen.slowdownRemaining, engine.state.slowdownRemaining, 0f)
    }

    @Test fun keysLockGoalAndCheckpointRespawnPreservesCollectedKeys() {
        val level = basicLevel.copy(obstacles = emptyList(), goal = BallPosition(0.10f, 0.50f),
            collectibles = listOf(Collectible("relay-a", BallPosition(0.18f, 0.50f))),
            checkpoints = listOf(Checkpoint("relay-mid", BallPosition(0.20f, 0.50f))),
            hazards = listOf(HazardZone("danger", Obstacle(0.30f, 0.40f, 0.35f, 0.60f))))
        val engine = playing(level)
        assertEquals(CoopPhase.PLAYING, engine.state.phase)
        repeat(30) { if (engine.state.health == MAX_HEALTH) engine.tick(0.05f, 1f, 0f) }
        assertEquals(2, engine.state.health)
        assertEquals("relay-mid", engine.state.activeCheckpointId)
        assertEquals(setOf("relay-a"), engine.state.collectedIds)
        assertEquals(0.20f, engine.state.ball.x, 0.01f)
        assertTrue(engine.state.damageCooldown > 0f)
        repeat(40) { engine.tick(0.05f, -1f, 0f) }
        assertEquals(CoopPhase.WON, engine.state.phase)
    }

    @Test fun patrolSweepsStationaryBallAndRepeatedHazardsCanEndRound() {
        val movingLevel = basicLevel.copy(obstacles = emptyList(), movingObstacles = listOf(
            MovingObstacle(Obstacle(0.17f, 0.40f, 0.20f, 0.60f), MovementAxis.HORIZONTAL, 0.09f, 4f, 0.25f)))
        val engine = playing(movingLevel)
        repeat(80) { if (engine.state.health == 3) engine.tick(0.05f, 0f, 0f) }
        assertEquals(2, engine.state.health)
        repeat(8) { engine.tick(0.05f, 0f, 0f) }
        assertEquals(2, engine.state.health)
        val hazard = playing(basicLevel.copy(obstacles = emptyList(), hazards = listOf(
            HazardZone("danger", Obstacle(0.14f, 0.4f, 0.18f, 0.6f)))))
        repeat(120) { hazard.tick(0.05f, 1f, 0f) }
        assertEquals(0, hazard.state.health)
        assertEquals(CoopPhase.LOST, hazard.state.phase)
        assertEquals(2, hazard.state.events.count { it.sound == GameSound.DAMAGE })
        assertEquals(1, hazard.state.events.count { it.sound == GameSound.GAME_OVER })
    }

    @Test fun fullMechanicStateSurvivesNetworkEncodingAndRejectsUnknownKeys() {
        val snapshot = CoopRoundState(4, elapsed = 12f, collectedIds = setOf("relay-b", "relay-a"),
            activeCheckpointId = "relay-mid", slowdownRemaining = 1.2f, damageCooldown = 0.7f)
        assertEquals(snapshot, CoopRoundState.parse(snapshot.frame()))
        assertTrue(snapshot.frame().length < 512)
        assertThrows(IllegalArgumentException::class.java) {
            CoopRoundState.parse(snapshot.frame().replace("relay-a", "unknown"))
        }
    }

    private val basicLevel = COOP_LEVEL.copy(timeLimitSeconds = 90, movingObstacles = emptyList(),
        collectibles = emptyList(), checkpoints = emptyList(), hazards = emptyList())
    private fun playing(level: GameLevel = basicLevel): CoopRoundEngine = CoopRoundEngine(1, level).also {
        it.calibrate(true, 1); it.calibrate(false, 1)
        repeat(62) { _ -> it.tick(0.05f, 0f, 0f) }
    }

    @Test fun waitsForBothCalibrationAndCountdownBeforeMoving() {
        val engine = CoopRoundEngine(1, basicLevel)
        engine.calibrate(true, 1)
        repeat(100) { engine.tick(0.05f, 1f, 1f) }
        assertEquals(CoopPhase.CALIBRATING, engine.state.phase)
        assertEquals(COOP_LEVEL.start, engine.state.ball)
        assertEquals(90f, engine.state.remaining, 0f)
        engine.calibrate(false, 1)
        engine.tick(0.05f, 1f, 1f)
        assertEquals(CoopPhase.COUNTDOWN, engine.state.phase)
        assertEquals(90f, engine.state.remaining, 0f)
    }

    @Test fun splitAxesAndStaticWallBlocking() {
        val engine = playing()
        engine.tick(0.05f, 1f, 0f)
        assertTrue(engine.state.ball.x > COOP_LEVEL.start.x)
        assertEquals(COOP_LEVEL.start.y, engine.state.ball.y, 0f)
        repeat(80) { engine.tick(0.05f, 1f, 0f) }
        assertTrue(engine.state.ball.x < 0.32f)
        assertFalse(ballIntersectsAnyObstacle(engine.state.ball, COOP_LEVEL.obstacles, COOP_ASPECT))
        assertEquals(1, engine.state.hits)
        assertEquals(MAX_HEALTH, engine.state.health)
    }

    @Test fun diagonalSpeedMatchesStraightSpeedAtEverySensitivity() {
        Sensitivity.entries.forEach { sensitivity ->
            val straight = playing()
            val diagonal = playing()
            straight.tick(0.05f, sensitivity.speedMultiplier, 0f)
            diagonal.tick(0.05f, sensitivity.speedMultiplier, sensitivity.speedMultiplier)
            fun distance(state: CoopRoundState): Float {
                val dx = (state.ball.x - COOP_LEVEL.start.x) * COOP_ASPECT
                val dy = state.ball.y - COOP_LEVEL.start.y
                return kotlin.math.sqrt(dx * dx + dy * dy)
            }
            assertEquals(distance(straight.state), distance(diagonal.state), 0.00001f)
        }
    }

    @Test fun suspensionPreservesProgressAndRejectsOldCalibration() {
        val engine = playing()
        engine.tick(0.05f, 1f, 0f)
        val before = engine.state
        engine.suspendRound()
        engine.calibrate(true, 1); engine.calibrate(false, 1)
        engine.tick(0.05f, 1f, 1f)
        assertEquals(before.ball, engine.state.ball)
        assertEquals(before.remaining, engine.state.remaining, 0f)
        assertEquals(CoopPhase.CALIBRATING, engine.state.phase)
        assertFalse(engine.state.hostCalibrated)
    }

    @Test fun levelHasAPlayableRouteToGoalAndEndsOnce() {
        val engine = playing()
        fun travel(x: Float, y: Float, frames: Int) = repeat(frames) { engine.tick(0.05f, x, y) }
        travel(0f, 1f, 15) // Below first wall.
        travel(1f, 0f, 38) // Between the walls.
        travel(0f, -1f, 30) // Above second wall.
        travel(1f, 0f, 38) // Right-hand area.
        travel(0f, 1f, 15)
        assertEquals(CoopPhase.WON, engine.state.phase)
        val won = engine.state
        engine.tick(0.05f, -1f, -1f)
        assertEquals(won, engine.state)
    }

    @Test fun respawnStopsTheCurrentMoveWithoutFreezingTheClock() {
        val level = basicLevel.copy(hazards = listOf(
            HazardZone("edge", Obstacle(0.120f, 0.4f, 0.18f, 0.6f))))
        val engine = playing(level)
        val before = engine.state
        engine.tick(0.05f, 1f, 0f)
        assertEquals(MAX_HEALTH - 1, engine.state.health)
        assertEquals(level.start, engine.state.ball)
        assertEquals(before.elapsed + 0.05f, engine.state.elapsed, 0.00001f)
    }

    @Test fun timeoutWinsOverAMoveIntoTheGoalOnTheLastStep() {
        val level = basicLevel.copy(timeLimitSeconds = 1, goal = BallPosition(0.123f, 0.50f))
        val engine = CoopRoundEngine(1, level)
        engine.calibrate(true, 1)
        engine.calibrate(false, 1)
        repeat(62) { if (engine.state.phase == CoopPhase.COUNTDOWN) engine.tick(0.05f, 0f, 0f) }
        repeat(199) { engine.tick(0.005f, 0f, 0f) }
        assertEquals(CoopPhase.PLAYING, engine.state.phase)
        engine.tick(0.005f, 1f, 0f)
        assertEquals(CoopPhase.LOST, engine.state.phase)
        assertEquals(0f, engine.state.remaining, 0f)
        assertEquals(1f, engine.state.elapsed, 0f)
        assertEquals(level.start, engine.state.ball)
        assertEquals(GameSound.GAME_OVER, engine.state.events.last().sound)
        assertNull(engine.state.result)
    }

    @Test fun timeoutAndWireValidation() {
        val engine = playing()
        repeat(2000) { engine.tick(0.05f, 0f, 0f) }
        assertEquals(CoopPhase.LOST, engine.state.phase)
        assertEquals(engine.state, CoopRoundState.parse(engine.state.frame()))
        assertThrows(IllegalArgumentException::class.java) {
            CoopRoundState.parse("ROUND 1 PLAYING NaN 0.5 90 0 3 0 1 1 0 - - 0 0")
        }
    }
}
