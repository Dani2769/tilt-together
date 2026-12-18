package com.danail.tilttogether.solo

import com.danail.tilttogether.audio.GameSound
import com.danail.tilttogether.game.*
import com.danail.tilttogether.input.TILT_SPEED_PER_SECOND
import com.danail.tilttogether.input.tiltDisplacement
import kotlin.math.ceil
import kotlin.math.sign

// All solo devices use the same playable area. The HUD and the frame are outside it.
internal const val SOLO_ASPECT = 2f

/** The round survives rotation. Neutral angles and sensor samples belong to the current display. */
internal data class SoloRound(
    val levelIndex: Int,
    val ball: BallPosition = GAME_LEVELS[levelIndex].start,
    val elapsed: Double = 0.0,
    val health: Int = MAX_HEALTH,
    val hits: Int = 0,
    val keys: Set<String> = emptySet(),
    val checkpoint: String? = null,
    val hold: Float = 0f,
    val damageCooldown: Float = 0f,
    val slowdown: Float = 0f,
    val touching: Boolean = false,
    val recentHits: List<Double> = emptyList(),
    val status: GameStatus = GameStatus.PLAYING
) {
    val level get() = GAME_LEVELS[levelIndex]
    val seconds get() = ceil(level.timeLimitSeconds - elapsed).toInt().coerceAtLeast(0)
    val gateOpen get() = level.pressureSwitch?.let { hold >= it.holdSeconds } == true
    val unlocked get() = (level.pressureSwitch == null || gateOpen) && isGoalUnlocked(level, keys)
    // The HUD rounds up to show the last playable second. Score only full seconds
    // left, so finishing just after an expert or par deadline cannot earn that star.
    val result get() = calculateLevelResult(level, (level.timeLimitSeconds - elapsed).toInt(), health, hits)

    fun interrupted() = copy(hold = if (gateOpen) hold else 0f, touching = false)

    // One clock for the timer, patrols, wall penalties and switch. Small steps handle slower screens.
    fun advance(
        dt: Float,
        input: TiltInput,
        sensitivity: Sensitivity,
        sound: (GameSound) -> Unit = {}
    ): SoloRound {
        if (status != GameStatus.PLAYING || !dt.isFinite() || dt <= 0f ||
            !input.x.isFinite() || !input.y.isFinite()) return this
        val duration = dt.coerceAtMost(0.25f)
        val steps = ceil(duration / 0.02f).toInt()
        var next = this
        var travel = input
        repeat(steps) {
            val time = next.elapsed + duration / steps
            if (time >= level.timeLimitSeconds) {
                sound(GameSound.GAME_OVER)
                return next.copy(elapsed = level.timeLimitSeconds.toDouble(), status = GameStatus.LOST)
            }
            val previousHealth = next.health
            next = next.copy(
                elapsed = time,
                slowdown = (next.slowdown - duration / steps).coerceAtLeast(0f),
                damageCooldown = (next.damageCooldown - duration / steps).coerceAtLeast(0f)
            ).move(duration / steps, travel, sensitivity, sound)
            if (next.status != GameStatus.PLAYING) return next
            // Consume the rest of a slow frame without replaying a pre-impact
            // steering command at the new spawn point.
            if (next.health < previousHealth) travel = TiltInput(0f, 0f)
        }
        return next
    }

    private fun move(dt: Float, input: TiltInput, sensitivity: Sensitivity, sound: (GameSound) -> Unit): SoloRound {
        val speed = TILT_SPEED_PER_SECOND * sensitivity.speedMultiplier *
            if (slowdown > 0f) WALL_SLOWDOWN_MULTIPLIER else 1f
        val (dx, dy) = tiltDisplacement(input, speed, dt, SOLO_ASPECT)
        val patrols = movingObstaclesAt(level, elapsed.toFloat())
        val plate = level.pressureSwitch
        val walls = if (plate == null || gateOpen) level.obstacles else level.obstacles + plate.gate
        val move = tryMoveBall(ball, dx, dy, walls, SOLO_ASPECT)
        // Only test travel the walls allowed. A diagonal slide never touches the blocked side.
        val liveHazards = patrols + level.hazards.map { it.bounds }
        if (ballIntersectsAnyObstacle(ball, liveHazards, SOLO_ASPECT) ||
            movementIntersectsAnyObstacle(ball, move.position.x - ball.x, move.position.y - ball.y,
                liveHazards, SOLO_ASPECT)) {
            return respawn(sound)
        }
        var next = copy(ball = move.position, touching = move.collided)
        if (!touching && move.collided) {
            sound(GameSound.COLLISION)
            val recent = recentHits.filter { elapsed - it <= RAPID_WALL_HIT_WINDOW_SECONDS } + elapsed
            next = next.copy(hits = hits + 1, recentHits = recent)
            if (recent.size >= RAPID_WALL_HIT_THRESHOLD) {
                val rebound = tryMoveBall(move.position, -sign(dx) * 0.025f / SOLO_ASPECT,
                    -sign(dy) * 0.025f, walls + liveHazards, SOLO_ASPECT)
                next = next.copy(ball = rebound.position, slowdown = WALL_SLOWDOWN_SECONDS, recentHits = emptyList())
                sound(GameSound.SLOWDOWN)
            }
        }
        if (plate != null && !gateOpen) {
            val x = (next.ball.x - plate.position.x) * SOLO_ASPECT
            val y = next.ball.y - plate.position.y
            val radius = plate.radius - BALL_RADIUS
            val inside = x * x + y * y <= radius * radius
            next = next.copy(hold = if (inside) plate.advanceHold(hold, dt) else 0f)
            if (next.gateOpen && !next.unlocked) sound(GameSound.GO)
        }

        val save = checkpointAt(next.ball, level, SOLO_ASPECT)
        if (save != null && save.id != checkpoint) {
            next = next.copy(checkpoint = save.id)
            sound(GameSound.CHECKPOINT)
        }
        val found = collectibleIdsAt(next.ball, level, SOLO_ASPECT) - keys
        if (found.isNotEmpty()) {
            next = next.copy(keys = keys + found)
            sound(GameSound.KEY)
        }
        if (!unlocked && next.unlocked) sound(GameSound.GOAL_UNLOCKED)
        if (next.unlocked && isInsideGoal(next.ball, level.goal, SOLO_ASPECT)) {
            sound(GameSound.COMPLETE)
            next = next.copy(status = GameStatus.WON)
        }
        return next
    }

    private fun respawn(sound: (GameSound) -> Unit): SoloRound {
        val point = level.checkpoints.firstOrNull { it.id == checkpoint }?.position ?: level.start
        // A cooldown protects hearts, but it must never let players drive through a patrol.
        val reset = interrupted().copy(ball = point, recentHits = emptyList(), slowdown = 0f)
        if (damageCooldown > 0f) return reset
        val damage = takeDamage(health, status)
        sound(if (damage.status == GameStatus.LOST) GameSound.GAME_OVER else GameSound.DAMAGE)
        return reset.copy(health = damage.remainingHealth, hits = hits + 1, status = damage.status,
            damageCooldown = DAMAGE_COOLDOWN_SECONDS)
    }
}
