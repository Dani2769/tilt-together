package com.danail.tilttogether.data

import com.danail.tilttogether.game.GAME_LEVELS
import com.danail.tilttogether.game.GameProgress
import com.danail.tilttogether.game.LevelProgress
import com.danail.tilttogether.game.LevelResult
import com.danail.tilttogether.game.MAX_HEALTH
import com.danail.tilttogether.game.PlayerSettings
import com.danail.tilttogether.game.Sensitivity
import com.danail.tilttogether.game.calculateLevelResult

import android.content.Context

private const val PREFERENCES_NAME = "solo_progress"

fun recordCompletion(
    progress: GameProgress,
    levelIndex: Int,
    remainingSeconds: Int,
    hits: Int
): GameProgress = recordCompletion(
    progress,
    levelIndex,
    calculateLevelResult(GAME_LEVELS[levelIndex], remainingSeconds, MAX_HEALTH, hits)
)

fun recordCompletion(
    progress: GameProgress,
    levelIndex: Int,
    result: LevelResult
): GameProgress {
    val previous = progress.levels[levelIndex]
    val updatedLevel = previous.copy(
        completed = true,
        bestRemainingSeconds = maxOf(previous.bestRemainingSeconds ?: 0, result.remainingSeconds),
        fewestHits = minOf(previous.fewestHits ?: Int.MAX_VALUE, result.hits),
        bestScore = maxOf(previous.bestScore ?: 0, result.score),
        bestStars = maxOf(previous.bestStars, result.stars)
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
            val bestScore = preferences.getInt("level_${index}_best_score", -1).takeIf { it >= 0 }
            LevelProgress(
                completed = preferences.getBoolean("level_${index}_completed", false),
                bestRemainingSeconds = bestTime,
                fewestHits = fewestHits,
                bestScore = bestScore,
                bestStars = preferences.getInt("level_${index}_best_stars", 0).coerceIn(0, 3)
            )
        }
        val savedUnlockedIndex = preferences.getInt("unlocked_level", 0).coerceIn(GAME_LEVELS.indices)
        val unlockedFromCompletions = levels.indexOfLast { it.completed }
            .takeIf { it >= 0 }
            ?.plus(1)
            ?.coerceAtMost(GAME_LEVELS.lastIndex)
            ?: 0
        return GameProgress(
            unlockedLevelIndex = maxOf(savedUnlockedIndex, unlockedFromCompletions),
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
                level.bestScore?.let { putInt("level_${index}_best_score", it) }
                putInt("level_${index}_best_stars", level.bestStars)
            }
        }.apply()
    }

    fun loadSettings(): PlayerSettings = PlayerSettings(
        sensitivity = runCatching {
            Sensitivity.valueOf(preferences.getString("default_sensitivity", Sensitivity.MEDIUM.name)!!)
        }.getOrDefault(Sensitivity.MEDIUM),
        vibrationEnabled = preferences.getBoolean("vibration_enabled", true),
        soundEnabled = preferences.getBoolean("sound_enabled", true),
        soundVolume = preferences.getFloat("sound_volume", 0.7f).coerceIn(0f, 1f),
        musicEnabled = preferences.getBoolean("music_enabled", true),
        musicVolume = preferences.getFloat("music_volume", 0.45f).coerceIn(0f, 1f),
        keepScreenAwake = preferences.getBoolean("keep_screen_awake", true)
    )

    fun saveSettings(settings: PlayerSettings) {
        preferences.edit()
            .putString("default_sensitivity", settings.sensitivity.name)
            .putBoolean("vibration_enabled", settings.vibrationEnabled)
            .putBoolean("sound_enabled", settings.soundEnabled)
            .putFloat("sound_volume", settings.soundVolume)
            .putBoolean("music_enabled", settings.musicEnabled)
            .putFloat("music_volume", settings.musicVolume)
            .putBoolean("keep_screen_awake", settings.keepScreenAwake)
            .apply()
    }

    fun loadDismissedTutorials(): Set<String> =
        preferences.getStringSet("dismissed_tutorials", emptySet())?.toSet().orEmpty()

    fun saveDismissedTutorials(ids: Set<String>) {
        preferences.edit().putStringSet("dismissed_tutorials", ids).apply()
    }

    fun resetTutorials() {
        preferences.edit().remove("dismissed_tutorials").apply()
    }

    fun resetProgress() {
        preferences.edit().apply {
            remove("unlocked_level")
            remove("last_played_level")
            GAME_LEVELS.indices.forEach { index ->
                remove("level_${index}_completed")
                remove("level_${index}_best_time")
                remove("level_${index}_fewest_hits")
                remove("level_${index}_best_score")
                remove("level_${index}_best_stars")
            }
        }.apply()
    }
}
