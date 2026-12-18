package com.danail.tilttogether.coop

import com.danail.tilttogether.game.BallPosition
import com.danail.tilttogether.game.Checkpoint
import com.danail.tilttogether.game.Collectible
import com.danail.tilttogether.game.Difficulty
import com.danail.tilttogether.game.GameLevel
import com.danail.tilttogether.game.HazardZone
import com.danail.tilttogether.game.MovementAxis
import com.danail.tilttogether.game.MovingObstacle
import com.danail.tilttogether.game.Obstacle
import com.danail.tilttogether.game.PressureSwitch
import com.danail.tilttogether.game.TiltInput
import com.danail.tilttogether.game.collectibleIdsAt
import kotlin.math.abs
import kotlin.math.ceil

/** Appended to the original campaign so existing team records keep their course IDs. */
internal enum class TeamCourse(val level: GameLevel, val linkSeconds: Int = 0) {
    SIGNAL_LOCK(
        GameLevel(
            name = "Signal Lock",
            description = "Dock on the gold pad. Hold your own tilt direction together for one second, then return to neutral.",
            difficulty = Difficulty.MEDIUM,
            start = BallPosition(0.09f, 0.78f),
            goal = BallPosition(0.09f, 0.19f),
            timeLimitSeconds = 95,
            obstacles = listOf(
                Obstacle(0f, 0.46f, 0.69f, 0.53f),
                Obstacle(0.91f, 0.46f, 1f, 0.53f),
                Obstacle(0.25f, 0.76f, 0.30f, 1f),
                Obstacle(0.40f, 0f, 0.45f, 0.22f)
            ),
            pressureSwitch = PressureSwitch(
                BallPosition(0.49f, 0.79f), Obstacle(0.69f, 0.46f, 0.91f, 0.53f),
                radius = 0.11f, holdSeconds = 1f
            ),
            collectibles = listOf(Collectible("signal-key", BallPosition(0.59f, 0.15f))),
            checkpoints = listOf(Checkpoint("signal-save", BallPosition(0.80f, 0.20f))),
            hazards = listOf(HazardZone("signal-low", Obstacle(0.62f, 0.85f, 0.78f, 0.96f))),
            movingObstacles = listOf(
                MovingObstacle(Obstacle(0.25f, 0.16f, 0.29f, 0.23f), MovementAxis.HORIZONTAL, 0.06f, 4.8f)
            )
        )
    ),
    CROSS_TALK(
        GameLevel(
            name = "Cross Talk",
            description = "Call out each key together. The host gets the row, the guest gets the column. Only the right key counts.",
            difficulty = Difficulty.MEDIUM,
            start = BallPosition(0.50f, 0.61f),
            goal = BallPosition(0.50f, 0.46f),
            timeLimitSeconds = 125,
            obstacles = listOf(
                Obstacle(0f, 0.46f, 0.28f, 0.54f),
                Obstacle(0.72f, 0.46f, 1f, 0.54f),
                Obstacle(0.475f, 0f, 0.525f, 0.29f),
                Obstacle(0.475f, 0.71f, 0.525f, 1f)
            ),
            // Row-major ordering is used by cornerKey.
            collectibles = listOf(
                Collectible("top-left", BallPosition(0.11f, 0.15f)),
                Collectible("top-right", BallPosition(0.89f, 0.15f)),
                Collectible("bottom-left", BallPosition(0.11f, 0.85f)),
                Collectible("bottom-right", BallPosition(0.89f, 0.85f))
            ),
            hazards = listOf(
                HazardZone("cross-nw", Obstacle(0.24f, 0.26f, 0.33f, 0.34f)),
                HazardZone("cross-se", Obstacle(0.67f, 0.66f, 0.76f, 0.74f))
            ),
            movingObstacles = listOf(
                MovingObstacle(Obstacle(0.68f, 0.28f, 0.73f, 0.35f), MovementAxis.HORIZONTAL, 0.045f, 4f),
                MovingObstacle(Obstacle(0.27f, 0.65f, 0.32f, 0.72f), MovementAxis.HORIZONTAL, 0.045f, 4f, 0.5f)
            )
        )
    ),
    FLASH_RUN(
        GameLevel(
            name = "Flash Run",
            description = "Take either key first. Reach the other within 16 seconds or both keys return. Plan your crossing together.",
            difficulty = Difficulty.HARD,
            start = BallPosition(0.09f, 0.50f),
            goal = BallPosition(0.91f, 0.50f),
            timeLimitSeconds = 105,
            obstacles = listOf(
                Obstacle(0f, 0.32f, 0.33f, 0.39f),
                Obstacle(0.67f, 0.61f, 1f, 0.68f)
            ),
            collectibles = listOf(
                Collectible("flash-west", BallPosition(0.17f, 0.16f)),
                Collectible("flash-east", BallPosition(0.83f, 0.84f))
            ),
            checkpoints = listOf(Checkpoint("flash-save", BallPosition(0.50f, 0.82f))),
            hazards = listOf(HazardZone("flash-core", Obstacle(0.44f, 0.38f, 0.56f, 0.62f))),
            movingObstacles = listOf(
                MovingObstacle(Obstacle(0.67f, 0.21f, 0.74f, 0.28f), MovementAxis.VERTICAL, 0.10f, 4.6f),
                MovingObstacle(Obstacle(0.26f, 0.72f, 0.33f, 0.79f), MovementAxis.VERTICAL, 0.10f, 4.6f, 0.5f)
            )
        ),
        linkSeconds = 16
    ),
    FINAL_CIRCUIT(
        GameLevel(
            name = "Final Circuit",
            description = "Dock on gold, match your tilt directions and return to neutral. Then link both keys within 13 seconds.",
            difficulty = Difficulty.HARD,
            start = BallPosition(0.09f, 0.15f),
            goal = BallPosition(0.90f, 0.81f),
            timeLimitSeconds = 130,
            obstacles = listOf(
                Obstacle(0.13f, 0.40f, 0.33f, 0.47f),
                Obstacle(0.33f, 0f, 0.375f, 0.59f),
                Obstacle(0.33f, 0.91f, 0.375f, 1f),
                Obstacle(0.65f, 0f, 0.695f, 0.57f)
            ),
            pressureSwitch = PressureSwitch(
                BallPosition(0.19f, 0.75f), Obstacle(0.33f, 0.59f, 0.375f, 0.91f),
                radius = 0.11f, holdSeconds = 1f
            ),
            collectibles = listOf(
                Collectible("final-west", BallPosition(0.465f, 0.16f)),
                Collectible("final-east", BallPosition(0.89f, 0.22f))
            ),
            checkpoints = listOf(Checkpoint("final-save", BallPosition(0.465f, 0.75f))),
            hazards = listOf(
                HazardZone("final-west", Obstacle(0.52f, 0.39f, 0.59f, 0.55f)),
                HazardZone("final-east", Obstacle(0.76f, 0.39f, 0.83f, 0.55f))
            ),
            movingObstacles = listOf(
                MovingObstacle(Obstacle(0.645f, 0.835f, 0.715f, 0.90f), MovementAxis.HORIZONTAL, 0.12f, 4.8f)
            )
        ),
        linkSeconds = 13
    )
}

internal fun teamCourseAt(index: Int) = TeamCourse.entries.getOrNull(index - ORIGINAL_COOP_LEVELS.size)

// Both phones derive the same puzzle from the stable round ID, even after a reconnect.
// Each row visits four distinct corners. Reflecting the layout gives 12 sequences.
private val cornerRoutes = listOf(
    intArrayOf(0, 3, 1, 2),
    intArrayOf(0, 1, 3, 2),
    intArrayOf(0, 2, 3, 1)
)

internal fun cornerKey(roundId: Int, step: Int): Collectible {
    val variant = roundId - 1
    val corner = cornerRoutes[variant % cornerRoutes.size][step] xor (variant % 4)
    return TeamCourse.CROSS_TALK.level.collectibles[corner]
}

internal class SignalCommand(roundId: Int) {
    private val x = if ((roundId - 1) % 2 == 0) 1 else -1
    private val y = if ((roundId - 1) % 4 < 2) -1 else 1

    fun direction(horizontal: Boolean) = when {
        horizontal -> if (x > 0) "RIGHT" else "LEFT"
        else -> if (y > 0) "DOWN" else "UP"
    }

    fun matchesDirection(horizontal: Boolean, value: Float): Boolean =
        value * (if (horizontal) x else y) >= 0.12f

    fun isNeutral(value: Float): Boolean = abs(value) < 0.06f

    fun charge(state: CoopRoundState, input: TiltInput, plate: PressureSwitch, dt: Float): CoopRoundState {
        val charged = state.switchHold >= plate.holdSeconds
        val hold = when {
            charged -> plate.holdSeconds
            matchesDirection(true, input.x) && matchesDirection(false, input.y) ->
                plate.advanceHold(state.switchHold, dt)
            else -> 0f
        }
        // Release only after both ease off, so the charging gesture can't launch the ball into danger.
        val release = charged && isNeutral(input.x) && isNeutral(input.y)
        return state.copy(ball = plate.position, switchHold = hold, gateOpen = release)
    }
}

/** Show both players that they touched a key out of sequence, without revealing the answer. */
internal fun touchesWrongKey(round: CoopRoundState): Boolean {
    if (round.phase != CoopPhase.PLAYING) return false
    val level = COOP_COURSES[round.levelIndex]
    if (round.collectedIds.size >= level.collectibles.size) return false
    val wanted = when {
        teamCourseAt(round.levelIndex) == TeamCourse.CROSS_TALK ->
            cornerKey(round.roundId, round.collectedIds.size).id
        round.levelIndex == COOP_SPLIT_CLUE_INDEX ->
            splitCluePuzzle(round.roundId).availableKeyId(round.collectedIds)
        else -> return false
    }
    return collectibleIdsAt(round.ball, level, COOP_ASPECT).any { it != wanted && it !in round.collectedIds }
}

/** Confirm the local gesture as soon as it matches, even before the partner is ready. */
internal fun signalFeedback(round: CoopRoundState, horizontal: Boolean, value: Float): String? {
    val plate = teamCourseAt(round.levelIndex)?.level?.pressureSwitch ?: return null
    if (round.gateOpen || round.ball != plate.position || round.phase != CoopPhase.PLAYING) return null
    val signal = SignalCommand(round.roundId)
    return when {
        round.switchHold >= plate.holdSeconds ->
            if (signal.isNeutral(value)) "You're centered • Wait for your partner" else "Charged! Return to neutral"
        !signal.matchesDirection(horizontal, value) -> "Tilt ${signal.direction(horizontal)} • Hold for 1s"
        round.switchHold > 0f -> "Both on target • Keep holding"
        else -> "Hold ${signal.direction(horizontal)} • Waiting for your partner"
    }
}

/** One contextual line for this screen. The host simulates both halves of the task. */
internal fun teamHint(round: CoopRoundState, role: CoopRole): String? {
    val course = teamCourseAt(round.levelIndex) ?: return null
    val plate = course.level.pressureSwitch
    if (plate != null && !round.gateOpen) {
        if (round.ball != plate.position) return "Dock the ball on the gold pad"
        if (round.switchHold >= plate.holdSeconds) return "Charged! Both return to neutral"
        val horizontal = (role == CoopRole.HOST) != round.controlsSwapped
        val direction = SignalCommand(round.roundId).direction(horizontal)
        return "You tilt $direction • Hold together 1s"
    }
    val keys = round.collectedIds
    if (keys.size == course.level.collectibles.size) return "Reach the green goal"
    if (course == TeamCourse.CROSS_TALK) {
        val target = cornerKey(round.roundId, keys.size).position
        val clue = when (role) {
            CoopRole.HOST -> if (target.y < 0.5f) "TOP row" else "BOTTOM row"
            CoopRole.GUEST -> if (target.x < 0.5f) "LEFT column" else "RIGHT column"
        }
        return "Key ${keys.size + 1} • Say $clue"
    }
    if (course.linkSeconds > 0) {
        if (keys.isEmpty()) return "Link both keys in ${course.linkSeconds}s • Either first"
        val side = if (course.level.collectibles.first().id in keys) "RIGHT" else "LEFT"
        return "Link • ${ceil(round.linkRemaining).toInt()}s to the $side key"
    }
    return "Gate open • Collect the key"
}
