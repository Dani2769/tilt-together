package com.danail.tilttogether

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

internal const val MOVE_STEP = 0.05f
internal const val BALL_RADIUS = 0.035f
internal const val GOAL_RADIUS = 0.08f

internal val GAME_LEVELS = listOf(
    GameLevel(
        name = "Warm-up",
        start = BallPosition(0.18f, 0.18f),
        goal = BallPosition(0.82f, 0.82f),
        timeLimitSeconds = 45,
        obstacles = listOf(
            Obstacle(0.32f, 0.06f, 0.39f, 0.56f),
            Obstacle(0.39f, 0.50f, 0.75f, 0.57f),
            Obstacle(0.68f, 0.28f, 0.75f, 0.50f)
        )
    ),
    GameLevel(
        name = "Zigzag",
        start = BallPosition(0.12f, 0.15f),
        goal = BallPosition(0.86f, 0.84f),
        timeLimitSeconds = 60,
        obstacles = listOf(
            Obstacle(0.05f, 0.30f, 0.68f, 0.37f),
            Obstacle(0.32f, 0.54f, 0.95f, 0.61f),
            Obstacle(0.05f, 0.78f, 0.70f, 0.85f)
        )
    ),
    GameLevel(
        name = "Axis Relay",
        start = BallPosition(0.12f, 0.18f),
        goal = BallPosition(0.88f, 0.82f),
        timeLimitSeconds = 70,
        obstacles = listOf(
            Obstacle(0.27f, 0.05f, 0.34f, 0.68f),
            Obstacle(0.47f, 0.32f, 0.54f, 0.95f),
            Obstacle(0.67f, 0.05f, 0.74f, 0.68f)
        )
    )
)

fun nextLevelIndex(currentIndex: Int, levelCount: Int): Int {
    require(levelCount > 0) { "A game must contain at least one level" }
    return (currentIndex + 1) % levelCount
}

fun shouldRunTimer(status: GameStatus, isCalibrated: Boolean): Boolean =
    status == GameStatus.PLAYING && isCalibrated

fun tickRound(remainingSeconds: Int, status: GameStatus): RoundClock {
    if (status != GameStatus.PLAYING || remainingSeconds <= 0) {
        return RoundClock(remainingSeconds.coerceAtLeast(0), status)
    }
    val nextSeconds = (remainingSeconds - 1).coerceAtLeast(0)
    val nextStatus = if (nextSeconds == 0) GameStatus.LOST else GameStatus.PLAYING
    return RoundClock(nextSeconds, nextStatus)
}

fun formatTime(totalSeconds: Int): String {
    val safeSeconds = totalSeconds.coerceAtLeast(0)
    return "%d:%02d".format(safeSeconds / 60, safeSeconds % 60)
}

fun tryMoveBall(
    position: BallPosition,
    dx: Float,
    dy: Float,
    obstacles: List<Obstacle> = GAME_LEVELS.first().obstacles
): MoveResult {
    var nextPosition = position
    var collided = false

    if (dx != 0f) {
        val horizontalCandidate = BallPosition(position.x + dx, position.y)
        if (isValidPosition(horizontalCandidate, obstacles)) {
            nextPosition = horizontalCandidate
        } else {
            collided = true
        }
    }

    if (dy != 0f) {
        val verticalCandidate = BallPosition(nextPosition.x, position.y + dy)
        if (isValidPosition(verticalCandidate, obstacles)) {
            nextPosition = verticalCandidate
        } else {
            collided = true
        }
    }

    return MoveResult(position = nextPosition, collided = collided)
}

private fun isValidPosition(candidate: BallPosition, obstacles: List<Obstacle>): Boolean {
    val hitsBoundary = candidate.x - BALL_RADIUS < 0f ||
        candidate.x + BALL_RADIUS > 1f ||
        candidate.y - BALL_RADIUS < 0f ||
        candidate.y + BALL_RADIUS > 1f
    val hitsObstacle = obstacles.any { circleIntersectsObstacle(candidate, it) }
    return !hitsBoundary && !hitsObstacle
}

private fun circleIntersectsObstacle(center: BallPosition, obstacle: Obstacle): Boolean {
    val closestX = max(obstacle.left, min(center.x, obstacle.right))
    val closestY = max(obstacle.top, min(center.y, obstacle.bottom))
    val dx = center.x - closestX
    val dy = center.y - closestY
    return dx * dx + dy * dy <= BALL_RADIUS * BALL_RADIUS
}

fun isInsideGoal(position: BallPosition, goal: BallPosition = GAME_LEVELS.first().goal): Boolean {
    val dx = position.x - goal.x
    val dy = position.y - goal.y
    return sqrt(dx * dx + dy * dy) <= GOAL_RADIUS - BALL_RADIUS
}
