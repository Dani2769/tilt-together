package com.danail.tilttogether

import org.junit.Assert.*
import org.junit.Test

class CoopRoundTest {
    @Test fun upgradedCourseCanBeCompletedAtDifferentPatrolPhases() {
        for (wait in listOf(0, 25, 60, 100)) {
            val engine = playing(COOP_LEVEL)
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
            go(0.50f, 0.72f); go(0.50f, 0.50f); go(0.50f, 0.23f)
            go(0.80f, 0.23f); go(0.90f, 0.23f); go(0.90f, 0.50f)
            assertEquals(CoopPhase.WON, engine.state.phase)
            assertEquals(2, engine.state.collectedIds.size)
            assertEquals("relay-mid", engine.state.activeCheckpointId)
            assertEquals(MAX_HEALTH, engine.state.health)
        }
    }

    @Test fun threeSeparateRapidWallHitsSlowBallWithoutDamage() {
        val level = basicLevel.copy(start = BallPosition(0.025f, 0.5f), obstacles = emptyList())
        val engine = playing(level)
        repeat(3) { engine.tick(0.05f, -1f, 0f); engine.tick(0.01f, 0f, 0f) }
        assertEquals(3, engine.state.hits)
        assertTrue(engine.state.slowdownRemaining > 1f)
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
