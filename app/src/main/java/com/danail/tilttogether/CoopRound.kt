package com.danail.tilttogether

import kotlin.math.ceil
import kotlin.math.abs
import kotlin.math.sqrt

internal const val COOP_ASPECT = 2f
val COOP_LEVEL = GameLevel(
    name = "Neon Relay",
    description = "Collect both keys, activate the checkpoint and avoid the patrols.",
    start = BallPosition(0.1f, 0.5f), goal = BallPosition(0.9f, 0.5f),
    timeLimitSeconds = 150,
    obstacles = listOf(Obstacle(0.32f, 0f, 0.37f, 0.65f), Obstacle(0.63f, 0.35f, 0.68f, 1f)),
    movingObstacles = listOf(
        MovingObstacle(Obstacle(0.33f, 0.80f, 0.36f, 0.94f), MovementAxis.HORIZONTAL, 0.13f, 6f),
        MovingObstacle(Obstacle(0.73f, 0.075f, 0.80f, 0.13f), MovementAxis.VERTICAL, 0.035f, 5f)
    ),
    collectibles = listOf(Collectible("relay-a", BallPosition(0.16f, 0.80f)),
        Collectible("relay-b", BallPosition(0.80f, 0.23f))),
    checkpoints = listOf(Checkpoint("relay-mid", BallPosition(0.50f, 0.50f))),
    hazards = listOf(HazardZone("relay-danger", Obstacle(0.76f, 0.40f, 0.84f, 0.70f)))
)

enum class CoopPhase { CALIBRATING, COUNTDOWN, PLAYING, WON, LOST }

data class CoopRoundState(
    val token: Int,
    val phase: CoopPhase = CoopPhase.CALIBRATING,
    val ball: BallPosition = COOP_LEVEL.start,
    val remaining: Float = COOP_LEVEL.timeLimitSeconds.toFloat(),
    val countdown: Float = 3f,
    val health: Int = MAX_HEALTH,
    val hits: Int = 0,
    val hostCalibrated: Boolean = false,
    val guestCalibrated: Boolean = false,
    val elapsed: Float = 0f,
    val collectedIds: Set<String> = emptySet(),
    val activeCheckpointId: String? = null,
    val slowdownRemaining: Float = 0f,
    val damageCooldown: Float = 0f
) {
    val seconds get() = ceil(remaining.toDouble()).toInt()
    fun frame(): String = "ROUND $token ${phase.name} ${ball.x} ${ball.y} $remaining $countdown $health $hits ${if (hostCalibrated) 1 else 0} ${if (guestCalibrated) 1 else 0} $elapsed ${collectedIds.sorted().joinToString(",").ifEmpty { "-" }} ${activeCheckpointId ?: "-"} $slowdownRemaining $damageCooldown"

    companion object {
        fun parse(frame: String): CoopRoundState {
            val p = frame.split(' ')
            require(p.size == 16 && p[0] == "ROUND")
            fun number(i: Int, max: Float): Float = p[i].toFloat().also { require(it.isFinite() && it in 0f..max) }
            require(p[9] in listOf("0", "1") && p[10] in listOf("0", "1"))
            val keys = if (p[12] == "-") emptySet() else p[12].split(',').toSet()
            require(keys.all { id -> COOP_LEVEL.collectibles.any { it.id == id } })
            val checkpoint = p[13].takeUnless { it == "-" }
            require(checkpoint == null || COOP_LEVEL.checkpoints.any { it.id == checkpoint })
            return CoopRoundState(
                p[1].toInt().also { require(it > 0) }, CoopPhase.valueOf(p[2]),
                BallPosition(number(3, 1f), number(4, 1f)), number(5, COOP_LEVEL.timeLimitSeconds.toFloat()), number(6, 3f),
                p[7].toInt().also { require(it in 0..MAX_HEALTH) },
                p[8].toInt().also { require(it >= 0) }, p[9] == "1", p[10] == "1",
                number(11, COOP_LEVEL.timeLimitSeconds + 1f), keys, checkpoint,
                number(14, WALL_SLOWDOWN_SECONDS), number(15, DAMAGE_COOLDOWN_SECONDS)
            )
        }
    }
}

/** Only the host runs this simulation. The guest renders its snapshots. */
internal class CoopRoundEngine(token: Int, private val level: GameLevel = COOP_LEVEL) {
    var state = CoopRoundState(token, ball = level.start, remaining = level.timeLimitSeconds.toFloat())
        private set
    private var touching = false
    private val wallHits = ArrayDeque<Float>()

    fun calibrate(host: Boolean, token: Int) {
        if (token != state.token || state.phase != CoopPhase.CALIBRATING) return
        state = if (host) state.copy(hostCalibrated = true) else state.copy(guestCalibrated = true)
        if (state.hostCalibrated && state.guestCalibrated) state = state.copy(phase = CoopPhase.COUNTDOWN, countdown = 3f)
    }

    fun suspendRound() {
        if (state.phase == CoopPhase.WON || state.phase == CoopPhase.LOST) return
        state = state.copy(token = state.token + 1, phase = CoopPhase.CALIBRATING,
            hostCalibrated = false, guestCalibrated = false, countdown = 3f)
        touching = false
    }

    fun tick(seconds: Float, horizontal: Float, vertical: Float) {
        if (!seconds.isFinite() || !horizontal.isFinite() || !vertical.isFinite()) return
        val dt = seconds.coerceIn(0f, 0.05f)
        if (state.phase == CoopPhase.COUNTDOWN) {
            val left = (state.countdown - dt).coerceAtLeast(0f)
            state = state.copy(countdown = left, phase = if (left == 0f) CoopPhase.PLAYING else CoopPhase.COUNTDOWN)
            return
        }
        if (state.phase != CoopPhase.PLAYING) return
        // Combine the independently controlled axes, then cap diagonal speed.
        val x = horizontal.coerceIn(-1.35f, 1.35f)
        val y = vertical.coerceIn(-1.35f, 1.35f)
        val strength = maxOf(abs(x), abs(y), 0.0001f)
        val scale = maxOf(1f, sqrt(x * x + y * y) / strength)
        // Small steps also catch moving walls sweeping across a stationary ball.
        val steps = ceil((dt / 0.005f).toDouble()).toInt().coerceAtLeast(1)
        repeat(steps) { if (state.phase == CoopPhase.PLAYING) step(dt / steps, TiltInput(x / scale, y / scale)) }
    }

    private fun step(dt: Float, input: TiltInput) {
        val previousMoving = movingObstaclesAt(level, state.elapsed)
        state = state.copy(elapsed = state.elapsed + dt, remaining = (state.remaining - dt).coerceAtLeast(0f),
            slowdownRemaining = (state.slowdownRemaining - dt).coerceAtLeast(0f),
            damageCooldown = (state.damageCooldown - dt).coerceAtLeast(0f))
        val moving = movingObstaclesAt(level, state.elapsed)
        val swept = previousMoving.zip(moving) { a, b -> Obstacle(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
        val speed = TILT_SPEED_PER_SECOND * if (state.slowdownRemaining > 0f) WALL_SLOWDOWN_MULTIPLIER else 1f
        val delta = tiltDisplacement(input, speed, dt, COOP_ASPECT)
        val movingContact = ballIntersectsAnyObstacle(state.ball, swept, COOP_ASPECT) ||
            movementIntersectsAnyObstacle(state.ball, delta.x, delta.y, swept, COOP_ASPECT)
        if (movingContact) {
            damageAndRespawn()
        } else {
            val move = tryMoveBall(state.ball, delta.x, delta.y, level.obstacles + moving, COOP_ASPECT)
            val hazards = level.hazards.map { it.bounds }
            if (ballIntersectsAnyObstacle(move.position, hazards, COOP_ASPECT)) {
                damageAndRespawn()
            } else {
                state = state.copy(ball = move.position)
                if (move.collided && !touching) {
                    while (wallHits.isNotEmpty() && state.elapsed - wallHits.first() > RAPID_WALL_HIT_WINDOW_SECONDS) wallHits.removeFirst()
                    wallHits.addLast(state.elapsed)
                    state = state.copy(hits = state.hits + 1)
                    if (wallHits.size >= RAPID_WALL_HIT_THRESHOLD) {
                        state = state.copy(slowdownRemaining = WALL_SLOWDOWN_SECONDS)
                        wallHits.clear()
                    }
                }
                touching = move.collided
                val checkpoint = checkpointAt(state.ball, level, COOP_ASPECT)
                state = state.copy(collectedIds = state.collectedIds + collectibleIdsAt(state.ball, level, COOP_ASPECT),
                    activeCheckpointId = checkpoint?.id ?: state.activeCheckpointId)
                if (isGoalUnlocked(level, state.collectedIds) && isInsideGoal(state.ball, level.goal, COOP_ASPECT)) {
                    state = state.copy(phase = CoopPhase.WON)
                }
            }
        }
        if (state.remaining == 0f && state.phase == CoopPhase.PLAYING) state = state.copy(phase = CoopPhase.LOST)
    }

    private fun damageAndRespawn() {
        val respawn = level.checkpoints.firstOrNull { it.id == state.activeCheckpointId }?.position ?: level.start
        // Immunity prevents repeated damage, not respawning or physical contact handling.
        if (state.damageCooldown > 0f) {
            state = state.copy(ball = respawn)
            touching = false
            return
        }
        val health = (state.health - 1).coerceAtLeast(0)
        state = state.copy(ball = respawn, health = health, hits = state.hits + 1,
            phase = if (health == 0) CoopPhase.LOST else CoopPhase.PLAYING,
            damageCooldown = DAMAGE_COOLDOWN_SECONDS, slowdownRemaining = 0f)
        touching = false
        wallHits.clear()
    }
}
