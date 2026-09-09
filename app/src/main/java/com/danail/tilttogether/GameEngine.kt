package com.danail.tilttogether

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

internal const val MOVE_STEP = 0.05f
internal const val ROUND_DURATION_SECONDS = 45
internal const val BALL_RADIUS = 0.035f
internal const val GOAL_X = 0.82f
internal const val GOAL_Y = 0.82f
internal const val GOAL_RADIUS = 0.08f
internal val START_POSITION = BallPosition(0.18f, 0.18f)

internal val COURSE_OBSTACLES = listOf(
    Obstacle(left = 0.32f, top = 0.06f, right = 0.39f, bottom = 0.56f),
    Obstacle(left = 0.39f, top = 0.50f, right = 0.75f, bottom = 0.57f),
    Obstacle(left = 0.68f, top = 0.28f, right = 0.75f, bottom = 0.50f)
)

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
    obstacles: List<Obstacle> = COURSE_OBSTACLES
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

fun isInsideGoal(position: BallPosition): Boolean {
    val dx = position.x - GOAL_X
    val dy = position.y - GOAL_Y
    return sqrt(dx * dx + dy * dy) <= GOAL_RADIUS - BALL_RADIUS
}
