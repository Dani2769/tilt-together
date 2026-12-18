package com.danail.tilttogether.game

data class BallPosition(val x: Float, val y: Float)

data class Obstacle(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

enum class MovementAxis { HORIZONTAL, VERTICAL }

data class MovingObstacle(
    val obstacle: Obstacle,
    val axis: MovementAxis,
    val distance: Float,
    val periodSeconds: Float,
    val phase: Float = 0f
)

data class Collectible(
    val id: String,
    val position: BallPosition
)

data class HazardZone(val id: String, val bounds: Obstacle)

data class Checkpoint(val id: String, val position: BallPosition)

data class PressureSwitch(val position: BallPosition, val gate: Obstacle,
                          val radius: Float = 0.085f, val holdSeconds: Float = 2f) {
    // Repeated small physics steps can leave the timer a few microseconds
    // short, causing a release at exactly one second to cancel a valid signal.
    internal fun advanceHold(previous: Float, dt: Float): Float {
        val next = previous + dt
        return if (next >= holdSeconds - .00001f) holdSeconds else next
    }
}

data class TutorialTip(val id: String, val title: String, val message: String)

enum class Difficulty { EASY, MEDIUM, HARD }

data class GameLevel(
    val name: String,
    val description: String = "",
    val difficulty: Difficulty = Difficulty.EASY,
    val start: BallPosition,
    val goal: BallPosition,
    val timeLimitSeconds: Int,
    val parTimeSeconds: Int = timeLimitSeconds,
    val expertTimeSeconds: Int = parTimeSeconds,
    val obstacles: List<Obstacle>,
    val movingObstacles: List<MovingObstacle> = emptyList(),
    val collectibles: List<Collectible> = emptyList(),
    val hazards: List<HazardZone> = emptyList(),
    val checkpoints: List<Checkpoint> = emptyList(),
    val tutorialTips: List<TutorialTip> = emptyList(),
    val pressureSwitch: PressureSwitch? = null
)

data class MoveResult(val position: BallPosition, val collided: Boolean)

data class TiltInput(val x: Float, val y: Float)

data class ProcessedTilt(
    val input: TiltInput,
    val horizontalActive: Boolean,
    val verticalActive: Boolean
)

enum class Sensitivity(val label: String, val speedMultiplier: Float) {
    LOW("Low", 0.7f),
    MEDIUM("Medium", 1f),
    HIGH("High", 1.35f);

    fun next(): Sensitivity = entries[(ordinal + 1) % entries.size]
}

enum class GameStatus {
    PLAYING,
    WON,
    LOST
}

data class RoundClock(val remainingSeconds: Int, val status: GameStatus)

data class DamageResult(val remainingHealth: Int, val status: GameStatus)

data class LevelResult(
    val score: Int,
    val stars: Int,
    val elapsedSeconds: Int,
    val remainingSeconds: Int,
    val remainingHealth: Int,
    val hits: Int
)

data class LevelProgress(
    val completed: Boolean = false,
    val bestRemainingSeconds: Int? = null,
    val fewestHits: Int? = null,
    val bestScore: Int? = null,
    val bestStars: Int = 0
)

data class GameProgress(
    val unlockedLevelIndex: Int = 0,
    val lastPlayedLevelIndex: Int = 0,
    val levels: List<LevelProgress> = List(GAME_LEVELS.size) { LevelProgress() }
)

data class PlayerSettings(
    val sensitivity: Sensitivity = Sensitivity.MEDIUM,
    val vibrationEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val soundVolume: Float = 0.7f,
    val musicEnabled: Boolean = true,
    val musicVolume: Float = 0.45f,
    val keepScreenAwake: Boolean = true
)
