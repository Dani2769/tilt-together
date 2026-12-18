package com.danail.tilttogether.coop

import com.danail.tilttogether.game.MAX_HEALTH

import kotlin.math.ceil

data class CoopResult(val score: Int, val stars: Int, val elapsedSeconds: Int, val health: Int, val hits: Int) {
    fun encode() = "$score:$stars:$elapsedSeconds:$health:$hits"
    companion object {
        fun decode(value: String): CoopResult {
            val p = value.split(':').map { it.toInt() }
            require(p.size == 5 && p[0] >= 0 && p[1] in 1..3 && p[2] >= 0 && p[3] in 1..MAX_HEALTH && p[4] >= 0)
            return CoopResult(p[0], p[1], p[2], p[3], p[4])
        }
    }
}

internal fun teamExpertTime(limit: Int) = (limit * 65) / 100

internal fun calculateCoopResult(round: CoopRoundState): CoopResult? {
    if (round.phase != CoopPhase.WON || round.levelIndex !in COOP_LEVELS.indices) return null
    val limit = COOP_LEVELS[round.levelIndex].timeLimitSeconds
    val elapsed = ceil(round.elapsed.toDouble()).toInt().coerceIn(0, limit)
    val stars = when {
        elapsed <= teamExpertTime(limit) && round.health == MAX_HEALTH && round.hits <= 5 -> 3
        elapsed <= limit * 0.85f && round.health >= 2 && round.hits <= 15 -> 2
        else -> 1
    }
    val score = (1000L + round.remaining.toInt().coerceIn(0, limit) * 100L +
        round.health * 500L - round.hits * 25L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    return CoopResult(score, stars, elapsed, round.health, round.hits)
}

data class CoopRecord(val bestScore: Int, val bestStars: Int, val fastestSeconds: Int, val fewestHits: Int)

internal fun updateCoopRecord(previous: CoopRecord?, result: CoopResult): CoopRecord = CoopRecord(
    maxOf(previous?.bestScore ?: 0, result.score), maxOf(previous?.bestStars ?: 0, result.stars),
    minOf(previous?.fastestSeconds ?: Int.MAX_VALUE, result.elapsedSeconds),
    minOf(previous?.fewestHits ?: Int.MAX_VALUE, result.hits)
)
