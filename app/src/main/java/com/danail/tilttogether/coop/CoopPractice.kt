package com.danail.tilttogether.coop

import com.danail.tilttogether.game.BallPosition
import com.danail.tilttogether.game.GameLevel
import com.danail.tilttogether.game.Obstacle
import com.danail.tilttogether.game.PressureSwitch

val COOP_PRACTICE = GameLevel(
    name = "Practice together",
    description = "Learn horizontal, vertical and diagonal steering, then hold a switch together. No timer or health loss.",
    start = BallPosition(0.12f, 0.30f), goal = BallPosition(0.88f, 0.70f),
    timeLimitSeconds = 0,
    obstacles = listOf(Obstacle(0.72f, 0f, 0.76f, 0.55f), Obstacle(0.72f, 0.85f, 0.76f, 1f)),
    pressureSwitch = PressureSwitch(BallPosition(0.60f, 0.68f), Obstacle(0.72f, 0.55f, 0.76f, 0.85f))
)

// Optional courses are selectable but not part of the campaign's Next Level cycle.
val COOP_COURSES = COOP_LEVELS + listOf(COOP_PRACTICE, COOP_SPLIT_CLUE)
val COOP_PRACTICE_INDEX = COOP_LEVELS.size
val COOP_SPLIT_CLUE_INDEX = COOP_PRACTICE_INDEX + 1
internal val PRACTICE_TARGETS = listOf(
    BallPosition(0.38f, 0.30f), BallPosition(0.38f, 0.65f), BallPosition(0.58f, 0.45f)
)
internal fun practiceInstruction(step: Int): String = when (step) {
    0 -> "1/5 • HOST: tilt left/right to the blue target. Guest's axis is temporarily locked."
    1 -> "2/5 • GUEST: tilt up/down to the blue target. Host's axis is temporarily locked."
    2 -> "3/5 • BOTH: combine your axes to move diagonally to the blue target."
    3 -> "4/5 • BOTH: hold the ball on the gold switch for 2 seconds."
    else -> "5/5 • Gate open! BOTH: guide the ball through to the green goal."
}
