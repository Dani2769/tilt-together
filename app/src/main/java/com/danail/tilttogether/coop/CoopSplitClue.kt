package com.danail.tilttogether.coop

import com.danail.tilttogether.game.BallPosition
import com.danail.tilttogether.game.Collectible
import com.danail.tilttogether.game.GameLevel
import com.danail.tilttogether.game.Obstacle

val COOP_SPLIT_CLUE = GameLevel(
    name = "Split Clue",
    description = "Share your hints to cross the safe gate and collect the two keys in order.",
    start = BallPosition(0.50f, 0.19f),
    goal = BallPosition(0.50f, 0.86f),
    timeLimitSeconds = 0,
    obstacles = listOf(
        Obstacle(0f, 0.44f, 0.14f, 0.54f),
        Obstacle(0.30f, 0.44f, 0.70f, 0.54f),
        Obstacle(0.86f, 0.44f, 1f, 0.54f)
    ),
    collectibles = listOf(
        Collectible("split-left", BallPosition(0.20f, 0.72f)),
        Collectible("split-right", BallPosition(0.80f, 0.72f))
    )
)

internal enum class SplitSide(val keyId: String) {
    LEFT("split-left"), RIGHT("split-right");

    fun opposite() = if (this == LEFT) RIGHT else LEFT
}

internal data class SplitCluePuzzle(val safeGate: SplitSide, val firstKey: SplitSide) {
    // Both openings look the same; the host enforces the trap without drawing it on the board.
    val trap: Obstacle = if (safeGate == SplitSide.LEFT) Obstacle(0.69f, 0.47f, 0.87f, 0.51f)
        else Obstacle(0.13f, 0.47f, 0.31f, 0.51f)

    fun clueFor(role: CoopRole): String = when (role) {
        CoopRole.HOST -> "Take the ${safeGate.name} gate. The ${safeGate.opposite().name} gate costs a heart."
        CoopRole.GUEST -> "Collect the ${firstKey.name} key first, then the ${firstKey.opposite().name} key."
    }

    fun availableKeyId(collected: Set<String>): String? = when {
        firstKey.keyId !in collected -> firstKey.keyId
        firstKey.opposite().keyId !in collected -> firstKey.opposite().keyId
        else -> null
    }
}

/** Round ID is shared but stays unchanged when a pause or reconnect issues a new token. */
internal fun splitCluePuzzle(roundId: Int): SplitCluePuzzle {
    val variant = (roundId - 1) % 4
    return SplitCluePuzzle(
        safeGate = if (variant % 2 == 0) SplitSide.LEFT else SplitSide.RIGHT,
        firstKey = if (variant < 2) SplitSide.RIGHT else SplitSide.LEFT
    )
}
