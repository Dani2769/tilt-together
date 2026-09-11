package com.danail.tilttogether

import android.content.Context

private const val PREFERENCES_NAME = "solo_progress"

fun recordCompletion(
    progress: GameProgress,
    levelIndex: Int,
    remainingSeconds: Int,
    hits: Int
): GameProgress {
    val previous = progress.levels[levelIndex]
    val updatedLevel = previous.copy(
        completed = true,
        bestRemainingSeconds = maxOf(previous.bestRemainingSeconds ?: 0, remainingSeconds),
        fewestHits = minOf(previous.fewestHits ?: Int.MAX_VALUE, hits)
    )
    val updatedLevels = progress.levels.toMutableList().also { it[levelIndex] = updatedLevel }
    return progress.copy(
        unlockedLevelIndex = maxOf(
            progress.unlockedLevelIndex,
            (levelIndex + 1).coerceAtMost(GAME_LEVELS.lastIndex)
        ),
        lastPlayedLevelIndex = levelIndex,
        levels = updatedLevels
    )
}

class ProgressRepository(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun load(): GameProgress {
        val levels = GAME_LEVELS.indices.map { index ->
            val bestTime = preferences.getInt("level_${index}_best_time", -1).takeIf { it >= 0 }
            val fewestHits = preferences.getInt("level_${index}_fewest_hits", -1).takeIf { it >= 0 }
            LevelProgress(
                completed = preferences.getBoolean("level_${index}_completed", false),
                bestRemainingSeconds = bestTime,
                fewestHits = fewestHits
            )
        }
        return GameProgress(
            unlockedLevelIndex = preferences.getInt("unlocked_level", 0).coerceIn(GAME_LEVELS.indices),
            lastPlayedLevelIndex = preferences.getInt("last_played_level", 0).coerceIn(GAME_LEVELS.indices),
            levels = levels
        )
    }

    fun save(progress: GameProgress) {
        preferences.edit().apply {
            putInt("unlocked_level", progress.unlockedLevelIndex)
            putInt("last_played_level", progress.lastPlayedLevelIndex)
            progress.levels.forEachIndexed { index, level ->
                putBoolean("level_${index}_completed", level.completed)
                level.bestRemainingSeconds?.let { putInt("level_${index}_best_time", it) }
                level.fewestHits?.let { putInt("level_${index}_fewest_hits", it) }
            }
        }.apply()
    }
}
