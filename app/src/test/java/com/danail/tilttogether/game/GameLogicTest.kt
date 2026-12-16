package com.danail.tilttogether.game

import com.danail.tilttogether.data.recordCompletion
import com.danail.tilttogether.input.averageAngles
import com.danail.tilttogether.input.processTilt
import com.danail.tilttogether.input.smoothAngle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameLogicTest {
    @Test
    fun expertRunAwardsThreeStarsAndCalculatesScore() {
        val level = GAME_LEVELS.first()
        val remaining = level.timeLimitSeconds - level.expertTimeSeconds

        val result = calculateLevelResult(level, remaining, remainingHealth = 2, hits = 1)

        assertEquals(3, result.stars)
        assertEquals(1_000 + remaining * 100 + 2 * 500 - 25, result.score)
    }

    @Test
    fun completionKeepsBestScoreAndStars() {
        val first = recordCompletion(
            GameProgress(), 0,
            LevelResult(2_000, 3, 20, 25, 2, 4)
        )
        val second = recordCompletion(
            first, 0,
            LevelResult(1_500, 1, 30, 15, 1, 2)
        )

        assertEquals(2_000, second.levels[0].bestScore)
        assertEquals(3, second.levels[0].bestStars)
        assertEquals(2, second.levels[0].fewestHits)
    }

    @Test
    fun boundaryCollisionRejectsMovement() {
        val start = BallPosition(0.04f, 0.04f)

        assertEquals(MoveResult(start, collided = true), tryMoveBall(start, -0.05f, 0f))
    }

    @Test
    fun clearMovementIsAccepted() {
        val start = BallPosition(0.18f, 0.18f)

        assertEquals(
            MoveResult(BallPosition(0.23f, 0.18f), collided = false),
            tryMoveBall(start, 0.05f, 0f, obstacles = emptyList())
        )
    }

    @Test
    fun obstacleCollisionRejectsMovement() {
        val obstacle = Obstacle(left = 0.30f, top = 0.10f, right = 0.40f, bottom = 0.30f)
        val start = BallPosition(0.25f, 0.20f)

        assertEquals(
            MoveResult(start, collided = true),
            tryMoveBall(start, 0.02f, 0f, obstacles = listOf(obstacle))
        )
    }

    @Test
    fun goalDetectionRequiresEntireBallToFit() {
        assertTrue(isInsideGoal(BallPosition(0.82f, 0.82f)))
        assertFalse(isInsideGoal(BallPosition(0.74f, 0.82f)))
    }

    @Test
    fun timerContinuesWhileTimeRemains() {
        assertEquals(RoundClock(9, GameStatus.PLAYING), tickRound(10, GameStatus.PLAYING))
    }

    @Test
    fun timerTransitionsToLostAtZero() {
        assertEquals(RoundClock(0, GameStatus.LOST), tickRound(1, GameStatus.PLAYING))
    }

    @Test
    fun timerDoesNotChangeAfterRoundEnds() {
        assertEquals(RoundClock(12, GameStatus.WON), tickRound(12, GameStatus.WON))
    }

    @Test
    fun timeIsFormattedForDisplay() {
        assertEquals("1:05", formatTime(65))
        assertEquals("0:00", formatTime(0))
    }

    @Test
    fun smallTiltIsRemovedByDeadZone() {
        assertEquals(
            TiltInput(0f, 0f),
            processTilt(pitchDelta = 2f, rollDelta = -2f).input
        )
    }

    @Test
    fun diagonalTiltIsLimitedWithoutChangingDirection() {
        val input = processTilt(pitchDelta = 30f, rollDelta = 30f).input
        val magnitude = kotlin.math.sqrt(input.x * input.x + input.y * input.y)

        assertEquals(1f, magnitude, 0.0001f)
        assertEquals(-input.x, input.y, 0.0001f)
        assertTrue(input.x > 0f)
    }

    @Test
    fun mediumTiltUsesFineControlCurve() {
        val input = processTilt(pitchDelta = 12.25f, rollDelta = 0f).input

        assertTrue(input.y < -0.25f)
        assertTrue(input.y > -0.45f)
    }

    @Test
    fun angleSmoothingUsesShortestPathAcrossBoundary() {
        val smoothed = smoothAngle(previous = 179f, current = -179f)

        assertTrue(smoothed > 179f || smoothed < -179f)
    }

    @Test
    fun diagonalMovementSlidesAlongObstacle() {
        val obstacle = Obstacle(left = 0.30f, top = 0.10f, right = 0.40f, bottom = 0.30f)
        val start = BallPosition(0.25f, 0.20f)

        assertEquals(
            MoveResult(BallPosition(0.25f, 0.25f), collided = true),
            tryMoveBall(start, dx = 0.02f, dy = 0.05f, obstacles = listOf(obstacle))
        )
    }

    @Test
    fun hysteresisKeepsMovementActiveUntilLowerStopThreshold() {
        val continuing = processTilt(
            pitchDelta = 2.2f,
            rollDelta = 0f,
            verticalWasActive = true
        )
        val starting = processTilt(pitchDelta = 2.2f, rollDelta = 0f)

        assertTrue(continuing.verticalActive)
        assertTrue(continuing.input.y < 0f)
        assertFalse(starting.verticalActive)
    }

    @Test
    fun calibrationAverageHandlesAngleWraparound() {
        val average = averageAngles(listOf(179f, -179f))

        assertTrue(average > 179f || average < -179f)
    }

    @Test
    fun sensitivityCyclesThroughAllPresets() {
        assertEquals(Sensitivity.HIGH, Sensitivity.MEDIUM.next())
        assertEquals(Sensitivity.LOW, Sensitivity.HIGH.next())
    }

    @Test
    fun gameProvidesEightDistinctLevels() {
        assertEquals(8, GAME_LEVELS.size)
        assertEquals(GAME_LEVELS.size, GAME_LEVELS.map { it.name }.distinct().size)
        assertTrue(GAME_LEVELS.all { it.obstacles.isNotEmpty() })
        assertTrue(GAME_LEVELS.all { it.timeLimitSeconds > 0 })
        assertTrue(GAME_LEVELS.all { it.description.isNotBlank() })
    }

    @Test
    fun goalDetectionUsesTheSelectedLevelsGoal() {
        val secondLevel = GAME_LEVELS[1]

        assertTrue(isInsideGoal(secondLevel.goal, secondLevel.goal))
        assertFalse(isInsideGoal(secondLevel.start, secondLevel.goal))
    }

    @Test
    fun levelProgressionWrapsFromFinalLevelToFirst() {
        assertEquals(1, nextLevelIndex(currentIndex = 0, levelCount = 3))
        assertEquals(2, nextLevelIndex(currentIndex = 1, levelCount = 3))
        assertEquals(0, nextLevelIndex(currentIndex = 2, levelCount = 3))
    }

    @Test
    fun timerOnlyRunsDuringCalibratedGameplay() {
        assertFalse(shouldRunTimer(GameStatus.PLAYING, isCalibrated = false))
        assertTrue(shouldRunTimer(GameStatus.PLAYING, isCalibrated = true))
        assertFalse(shouldRunTimer(GameStatus.PLAYING, isCalibrated = true, isPaused = true))
        assertFalse(shouldRunTimer(GameStatus.WON, isCalibrated = true))
        assertFalse(shouldRunTimer(GameStatus.LOST, isCalibrated = true))
    }

    @Test
    fun movementTowardMovingObstacleIsDetectedBeforeOverlap() {
        val obstacle = Obstacle(0.40f, 0.40f, 0.50f, 0.50f)
        val ball = BallPosition(0.35f, 0.45f)

        assertTrue(
            movementIntersectsAnyObstacle(
                position = ball,
                dx = 0.02f,
                dy = 0f,
                obstacles = listOf(obstacle)
            )
        )
    }

    @Test
    fun movementAwayFromMovingObstacleIsNotDetected() {
        val obstacle = Obstacle(0.40f, 0.40f, 0.50f, 0.50f)
        val ball = BallPosition(0.35f, 0.45f)

        assertFalse(
            movementIntersectsAnyObstacle(
                position = ball,
                dx = -0.02f,
                dy = 0f,
                obstacles = listOf(obstacle)
            )
        )
    }

    @Test
    fun movingObstacleReturnsToItsStartAfterOnePeriod() {
        val level = GAME_LEVELS[1]
        val start = movingObstaclesAt(level, 0f).first()
        val afterPeriod = movingObstaclesAt(level, level.movingObstacles.first().periodSeconds).first()

        assertEquals(start.left, afterPeriod.left, 0.0001f)
        assertEquals(start.top, afterPeriod.top, 0.0001f)
    }

    @Test
    fun movingObstacleChangesPositionDuringItsCycle() {
        val level = GAME_LEVELS[1]
        val movement = level.movingObstacles.first()
        val start = movingObstaclesAt(level, 0f).first()
        val quarterCycle = movingObstaclesAt(level, movement.periodSeconds / 4f).first()

        assertTrue(quarterCycle.left > start.left)
        assertEquals(start.top, quarterCycle.top, 0.0001f)
    }

    @Test
    fun liveObstaclesAreUsedForBallCollision() {
        val level = GAME_LEVELS[1]
        val movingObstacle = movingObstaclesAt(level, 0f).first()
        val center = BallPosition(
            x = (movingObstacle.left + movingObstacle.right) / 2f,
            y = (movingObstacle.top + movingObstacle.bottom) / 2f
        )

        assertTrue(ballIntersectsAnyObstacle(center, obstaclesAt(level, 0f)))
    }

    @Test
    fun landscapeCollisionRadiusMatchesRenderedBall() {
        val wall = Obstacle(0.40f, 0.10f, 0.45f, 0.90f)
        val visibleGapFromWall = BALL_RADIUS / 2f
        val ball = BallPosition(wall.right + visibleGapFromWall + 0.001f, 0.50f)

        val result = tryMoveBall(
            position = ball,
            dx = -0.001f,
            dy = 0f,
            obstacles = listOf(wall),
            boardAspectRatio = 2f
        )

        assertFalse(result.collided)
    }

    @Test
    fun movingObstacleContactIsDetectedInLandscape() {
        val obstacle = Obstacle(0.40f, 0.40f, 0.50f, 0.50f)
        val ballBesideItsVisibleEdge = BallPosition(0.50f + BALL_RADIUS / 2f, 0.45f)

        assertTrue(
            ballIntersectsAnyObstacle(
                position = ballBesideItsVisibleEdge,
                obstacles = listOf(obstacle),
                boardAspectRatio = 2f
            )
        )
    }

    @Test
    fun damageRemovesOneHealthDuringGameplay() {
        assertEquals(DamageResult(2, GameStatus.PLAYING), takeDamage(3, GameStatus.PLAYING))
    }

    @Test
    fun finalHealthPointEndsTheRound() {
        assertEquals(DamageResult(0, GameStatus.LOST), takeDamage(1, GameStatus.PLAYING))
    }

    @Test
    fun damageDoesNotContinueAfterRoundEnds() {
        assertEquals(DamageResult(2, GameStatus.WON), takeDamage(2, GameStatus.WON))
    }

    @Test
    fun zigzagWallsDoNotLeaveUnintendedSideChannels() {
        val obstacles = GAME_LEVELS[1].obstacles

        assertEquals(0f, obstacles[0].left, 0f)
        assertEquals(1f, obstacles[1].right, 0f)
        assertEquals(0f, obstacles[2].left, 0f)
    }

    @Test
    fun axisRelayWallsDoNotLeaveBoundaryShortcuts() {
        val obstacles = GAME_LEVELS[2].obstacles

        assertEquals(0f, obstacles[0].top, 0f)
        assertEquals(1f, obstacles[1].bottom, 0f)
        assertEquals(0f, obstacles[2].top, 0f)
    }

    @Test
    fun axisRelayMovingObstaclesStayInsideBoard() {
        GAME_LEVELS[2].movingObstacles.forEach { moving ->
            when (moving.axis) {
                MovementAxis.HORIZONTAL -> {
                    assertTrue(moving.obstacle.left - moving.distance >= 0f)
                    assertTrue(moving.obstacle.right + moving.distance <= 1f)
                }
                MovementAxis.VERTICAL -> {
                    assertTrue(moving.obstacle.top - moving.distance >= 0f)
                    assertTrue(moving.obstacle.bottom + moving.distance <= 1f)
                }
            }
        }
    }

    @Test
    fun warmUpPillarsOverlapTheFullBaseThickness() {
        val obstacles = GAME_LEVELS[0].obstacles
        val leftPillar = obstacles[0]
        val base = obstacles[1]
        val rightPillar = obstacles[2]

        assertEquals(base.bottom, leftPillar.bottom, 0f)
        assertEquals(base.bottom, rightPillar.bottom, 0f)
        assertTrue(leftPillar.right >= base.left)
        assertTrue(rightPillar.left <= base.right)
    }

    @Test
    fun completingLevelUnlocksTheNextLevel() {
        val updated = recordCompletion(GameProgress(), levelIndex = 0, remainingSeconds = 20, hits = 5)

        assertTrue(updated.levels[0].completed)
        assertEquals(1, updated.unlockedLevelIndex)
    }

    @Test
    fun completionKeepsBestTimeAndFewestHitsIndependently() {
        val firstRun = recordCompletion(GameProgress(), 0, remainingSeconds = 20, hits = 3)
        val fasterButMessierRun = recordCompletion(firstRun, 0, remainingSeconds = 30, hits = 7)

        assertEquals(30, fasterButMessierRun.levels[0].bestRemainingSeconds)
        assertEquals(3, fasterButMessierRun.levels[0].fewestHits)
    }

    @Test
    fun finalLevelCompletionDoesNotUnlockInvalidIndex() {
        val progress = GameProgress(unlockedLevelIndex = GAME_LEVELS.lastIndex)
        val updated = recordCompletion(progress, GAME_LEVELS.lastIndex, remainingSeconds = 10, hits = 2)

        assertEquals(GAME_LEVELS.lastIndex, updated.unlockedLevelIndex)
    }

    @Test
    fun allCollectibleIdsAreUnique() {
        val ids = GAME_LEVELS.flatMap { level -> level.collectibles.map { it.id } }

        assertEquals(ids.size, ids.distinct().size)
    }

    @Test
    fun allTutorialIdsAreUnique() {
        val ids = GAME_LEVELS.flatMap { level -> level.tutorialTips.map { it.id } }

        assertEquals(ids.size, ids.distinct().size)
    }

    @Test
    fun everyMovingObstacleStaysInsideItsBoard() {
        GAME_LEVELS.flatMap { it.movingObstacles }.forEach { moving ->
            when (moving.axis) {
                MovementAxis.HORIZONTAL -> {
                    assertTrue(moving.obstacle.left - moving.distance >= 0f)
                    assertTrue(moving.obstacle.right + moving.distance <= 1f)
                }
                MovementAxis.VERTICAL -> {
                    assertTrue(moving.obstacle.top - moving.distance >= 0f)
                    assertTrue(moving.obstacle.bottom + moving.distance <= 1f)
                }
            }
        }
    }

    @Test
    fun hazardsAreIntroducedOnlyInLaterLevels() {
        assertTrue(GAME_LEVELS.take(3).all { it.hazards.isEmpty() })
        assertEquals(1, GAME_LEVELS[3].hazards.size)
        assertEquals(2, GAME_LEVELS[4].hazards.size)
    }

    @Test
    fun levelFiveCheckpointActivatesOnContact() {
        val level = GAME_LEVELS[4]
        val checkpoint = level.checkpoints.single()

        assertEquals(checkpoint, checkpointAt(checkpoint.position, level))
        assertEquals(null, checkpointAt(level.start, level))
    }

    @Test
    fun hazardBoundsDetectBallContact() {
        val hazard = GAME_LEVELS[3].hazards.single()
        val center = BallPosition(
            (hazard.bounds.left + hazard.bounds.right) / 2f,
            (hazard.bounds.top + hazard.bounds.bottom) / 2f
        )

        assertTrue(ballIntersectsAnyObstacle(center, listOf(hazard.bounds)))
    }

    @Test
    fun goalRemainsLockedUntilEveryKeyIsCollected() {
        val level = GAME_LEVELS[2]

        assertFalse(isGoalUnlocked(level, emptySet()))
        assertFalse(isGoalUnlocked(level, setOf("relay-key-left")))
        assertTrue(isGoalUnlocked(level, level.collectibles.mapTo(mutableSetOf()) { it.id }))
    }

    @Test
    fun keyIsCollectedWhenBallTouchesIt() {
        val level = GAME_LEVELS[1]

        assertEquals(setOf("zigzag-key"), collectibleIdsAt(level.collectibles.first().position, level))
    }

    @Test
    fun keylessTutorialGoalStartsUnlocked() {
        assertTrue(isGoalUnlocked(GAME_LEVELS[0], emptySet()))
    }
}
