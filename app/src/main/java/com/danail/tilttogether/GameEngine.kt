package com.danail.tilttogether

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.sin

internal const val BALL_RADIUS = 0.035f
internal const val GOAL_RADIUS = 0.08f
internal const val COLLECTIBLE_RADIUS = 0.04f
internal const val MAX_HEALTH = 3

internal val GAME_LEVELS = listOf(
    GameLevel(
        name = "Warm-up",
        start = BallPosition(0.18f, 0.18f),
        goal = BallPosition(0.82f, 0.82f),
        timeLimitSeconds = 45,
        obstacles = listOf(
            Obstacle(0.32f, 0.06f, 0.39f, 0.57f),
            Obstacle(0.39f, 0.50f, 0.75f, 0.57f),
            Obstacle(0.68f, 0.28f, 0.75f, 0.57f)
        )
    ),
    GameLevel(
        name = "Zigzag",
        start = BallPosition(0.12f, 0.15f),
        goal = BallPosition(0.86f, 0.84f),
        timeLimitSeconds = 60,
        obstacles = listOf(
            Obstacle(0.00f, 0.30f, 0.60f, 0.37f),
            Obstacle(0.40f, 0.54f, 1.00f, 0.61f),
            Obstacle(0.00f, 0.78f, 0.62f, 0.85f)
        ),
        movingObstacles = listOf(
            MovingObstacle(
                obstacle = Obstacle(0.43f, 0.42f, 0.52f, 0.48f),
                axis = MovementAxis.HORIZONTAL,
                distance = 0.30f,
                periodSeconds = 4.5f
            )
        ),
        collectibles = listOf(
            Collectible("zigzag-key", BallPosition(0.82f, 0.44f))
        )
    ),
    GameLevel(
        name = "Axis Relay",
        start = BallPosition(0.12f, 0.18f),
        goal = BallPosition(0.88f, 0.82f),
        timeLimitSeconds = 70,
        obstacles = listOf(
            Obstacle(0.27f, 0.00f, 0.34f, 0.68f),
            Obstacle(0.47f, 0.32f, 0.54f, 1.00f),
            Obstacle(0.67f, 0.00f, 0.74f, 0.68f)
        ),
        movingObstacles = listOf(
            MovingObstacle(
                obstacle = Obstacle(0.34f, 0.28f, 0.47f, 0.35f),
                axis = MovementAxis.VERTICAL,
                distance = 0.18f,
                periodSeconds = 4.2f
            ),
            MovingObstacle(
                obstacle = Obstacle(0.54f, 0.70f, 0.67f, 0.77f),
                axis = MovementAxis.VERTICAL,
                distance = 0.18f,
                periodSeconds = 3.4f,
                phase = 0.5f
            )
        ),
        collectibles = listOf(
            Collectible("relay-key-left", BallPosition(0.40f, 0.82f)),
            Collectible("relay-key-right", BallPosition(0.60f, 0.18f))
        )
    )
)

fun movingObstaclesAt(level: GameLevel, elapsedSeconds: Float): List<Obstacle> =
    level.movingObstacles.map { moving ->
        val wave = sin((elapsedSeconds / moving.periodSeconds + moving.phase) * 2f * Math.PI).toFloat()
        val offset = moving.distance * wave
        when (moving.axis) {
            MovementAxis.HORIZONTAL -> moving.obstacle.copy(
                left = moving.obstacle.left + offset,
                right = moving.obstacle.right + offset
            )
            MovementAxis.VERTICAL -> moving.obstacle.copy(
                top = moving.obstacle.top + offset,
                bottom = moving.obstacle.bottom + offset
            )
        }
    }

fun obstaclesAt(level: GameLevel, elapsedSeconds: Float): List<Obstacle> =
    level.obstacles + movingObstaclesAt(level, elapsedSeconds)

fun collectibleIdsAt(
    position: BallPosition,
    level: GameLevel,
    boardAspectRatio: Float = 1f
): Set<String> {
    val safeAspectRatio = boardAspectRatio.coerceAtLeast(0.01f)
    val xScale = max(safeAspectRatio, 1f)
    val yScale = max(1f / safeAspectRatio, 1f)
    val pickupDistance = BALL_RADIUS + COLLECTIBLE_RADIUS
    return level.collectibles.filter { collectible ->
        val dx = (position.x - collectible.position.x) * xScale
        val dy = (position.y - collectible.position.y) * yScale
        dx * dx + dy * dy <= pickupDistance * pickupDistance
    }.mapTo(mutableSetOf()) { it.id }
}

fun isGoalUnlocked(level: GameLevel, collectedIds: Set<String>): Boolean =
    level.collectibles.all { it.id in collectedIds }

fun ballIntersectsAnyObstacle(
    position: BallPosition,
    obstacles: List<Obstacle>,
    boardAspectRatio: Float = 1f
): Boolean {
    val (radiusX, radiusY) = normalizedBallRadii(boardAspectRatio)
    return obstacles.any { ellipseIntersectsObstacle(position, it, radiusX, radiusY) }
}

fun movementIntersectsAnyObstacle(
    position: BallPosition,
    dx: Float,
    dy: Float,
    obstacles: List<Obstacle>,
    boardAspectRatio: Float = 1f
): Boolean {
    if (obstacles.isEmpty()) return false
    val (radiusX, radiusY) = normalizedBallRadii(boardAspectRatio)
    val horizontalCandidate = BallPosition(position.x + dx, position.y)
    val finalCandidate = BallPosition(position.x + dx, position.y + dy)
    return obstacles.any { obstacle ->
        (dx != 0f && ellipseIntersectsObstacle(horizontalCandidate, obstacle, radiusX, radiusY)) ||
            (dy != 0f && ellipseIntersectsObstacle(finalCandidate, obstacle, radiusX, radiusY))
    }
}

fun nextLevelIndex(currentIndex: Int, levelCount: Int): Int {
    require(levelCount > 0) { "A game must contain at least one level" }
    return (currentIndex + 1) % levelCount
}

fun shouldRunTimer(status: GameStatus, isCalibrated: Boolean, isPaused: Boolean = false): Boolean =
    status == GameStatus.PLAYING && isCalibrated && !isPaused

fun tickRound(remainingSeconds: Int, status: GameStatus): RoundClock {
    if (status != GameStatus.PLAYING || remainingSeconds <= 0) {
        return RoundClock(remainingSeconds.coerceAtLeast(0), status)
    }
    val nextSeconds = (remainingSeconds - 1).coerceAtLeast(0)
    val nextStatus = if (nextSeconds == 0) GameStatus.LOST else GameStatus.PLAYING
    return RoundClock(nextSeconds, nextStatus)
}

fun takeDamage(remainingHealth: Int, status: GameStatus): DamageResult {
    if (status != GameStatus.PLAYING || remainingHealth <= 0) {
        return DamageResult(remainingHealth.coerceAtLeast(0), status)
    }
    val nextHealth = (remainingHealth - 1).coerceAtLeast(0)
    return DamageResult(
        remainingHealth = nextHealth,
        status = if (nextHealth == 0) GameStatus.LOST else GameStatus.PLAYING
    )
}

fun formatTime(totalSeconds: Int): String {
    val safeSeconds = totalSeconds.coerceAtLeast(0)
    return "%d:%02d".format(safeSeconds / 60, safeSeconds % 60)
}

fun tryMoveBall(
    position: BallPosition,
    dx: Float,
    dy: Float,
    obstacles: List<Obstacle> = GAME_LEVELS.first().obstacles,
    boardAspectRatio: Float = 1f
): MoveResult {
    var nextPosition = position
    var collided = false

    if (dx != 0f) {
        val horizontalCandidate = BallPosition(position.x + dx, position.y)
        if (isValidPosition(horizontalCandidate, obstacles, boardAspectRatio)) {
            nextPosition = horizontalCandidate
        } else {
            collided = true
        }
    }

    if (dy != 0f) {
        val verticalCandidate = BallPosition(nextPosition.x, position.y + dy)
        if (isValidPosition(verticalCandidate, obstacles, boardAspectRatio)) {
            nextPosition = verticalCandidate
        } else {
            collided = true
        }
    }

    return MoveResult(position = nextPosition, collided = collided)
}

private fun isValidPosition(
    candidate: BallPosition,
    obstacles: List<Obstacle>,
    boardAspectRatio: Float
): Boolean {
    val (radiusX, radiusY) = normalizedBallRadii(boardAspectRatio)
    val hitsBoundary = candidate.x - radiusX < 0f ||
        candidate.x + radiusX > 1f ||
        candidate.y - radiusY < 0f ||
        candidate.y + radiusY > 1f
    val hitsObstacle = obstacles.any { ellipseIntersectsObstacle(candidate, it, radiusX, radiusY) }
    return !hitsBoundary && !hitsObstacle
}

private fun normalizedBallRadii(boardAspectRatio: Float): Pair<Float, Float> {
    val safeAspectRatio = boardAspectRatio.coerceAtLeast(0.01f)
    return if (safeAspectRatio >= 1f) {
        BALL_RADIUS / safeAspectRatio to BALL_RADIUS
    } else {
        BALL_RADIUS to BALL_RADIUS * safeAspectRatio
    }
}

private fun ellipseIntersectsObstacle(
    center: BallPosition,
    obstacle: Obstacle,
    radiusX: Float,
    radiusY: Float
): Boolean {
    val closestX = max(obstacle.left, min(center.x, obstacle.right))
    val closestY = max(obstacle.top, min(center.y, obstacle.bottom))
    val normalizedX = (center.x - closestX) / radiusX
    val normalizedY = (center.y - closestY) / radiusY
    return normalizedX * normalizedX + normalizedY * normalizedY <= 1f
}

private fun circleIntersectsObstacle(center: BallPosition, obstacle: Obstacle): Boolean {
    val closestX = max(obstacle.left, min(center.x, obstacle.right))
    val closestY = max(obstacle.top, min(center.y, obstacle.bottom))
    val dx = center.x - closestX
    val dy = center.y - closestY
    return dx * dx + dy * dy <= BALL_RADIUS * BALL_RADIUS
}

fun isInsideGoal(
    position: BallPosition,
    goal: BallPosition = GAME_LEVELS.first().goal,
    boardAspectRatio: Float = 1f
): Boolean {
    val safeAspectRatio = boardAspectRatio.coerceAtLeast(0.01f)
    val xScale = max(safeAspectRatio, 1f)
    val yScale = max(1f / safeAspectRatio, 1f)
    val dx = (position.x - goal.x) * xScale
    val dy = (position.y - goal.y) * yScale
    return sqrt(dx * dx + dy * dy) <= GOAL_RADIUS - BALL_RADIUS
}
