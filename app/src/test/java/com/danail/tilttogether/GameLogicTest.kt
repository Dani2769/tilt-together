package com.danail.tilttogether

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameLogicTest {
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
}
