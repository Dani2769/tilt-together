package com.danail.tilttogether.coop

import com.danail.tilttogether.game.Checkpoint
import com.danail.tilttogether.game.Difficulty
import com.danail.tilttogether.game.PressureSwitch

import com.danail.tilttogether.audio.GameSound
import com.danail.tilttogether.game.BALL_RADIUS
import com.danail.tilttogether.game.BallPosition
import com.danail.tilttogether.game.Collectible
import com.danail.tilttogether.game.DAMAGE_COOLDOWN_SECONDS
import com.danail.tilttogether.game.GameLevel
import com.danail.tilttogether.game.HazardZone
import com.danail.tilttogether.game.MAX_HEALTH
import com.danail.tilttogether.game.MovementAxis
import com.danail.tilttogether.game.MovingObstacle
import com.danail.tilttogether.game.Obstacle
import com.danail.tilttogether.game.RAPID_WALL_HIT_THRESHOLD
import com.danail.tilttogether.game.RAPID_WALL_HIT_WINDOW_SECONDS
import com.danail.tilttogether.game.TiltInput
import com.danail.tilttogether.game.WALL_SLOWDOWN_MULTIPLIER
import com.danail.tilttogether.game.WALL_SLOWDOWN_SECONDS
import com.danail.tilttogether.game.ballIntersectsAnyObstacle
import com.danail.tilttogether.game.checkpointAt
import com.danail.tilttogether.game.collectibleIdsAt
import com.danail.tilttogether.game.isGoalUnlocked
import com.danail.tilttogether.game.isInsideGoal
import com.danail.tilttogether.game.movementIntersectsAnyObstacle
import com.danail.tilttogether.game.movingObstaclesAt
import com.danail.tilttogether.game.tryMoveBall
import com.danail.tilttogether.input.TILT_SPEED_PER_SECOND
import com.danail.tilttogether.input.tiltDisplacement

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

internal val ORIGINAL_COOP_LEVELS = listOf(
    COOP_LEVEL.copy(name = "Warm-up", description = "Work together to pass below the first wall and above the second. Reach the green goal.",
        difficulty = Difficulty.EASY, timeLimitSeconds = 90, movingObstacles = emptyList(),
        collectibles = emptyList(), checkpoints = emptyList(), hazards = emptyList()),
    COOP_LEVEL.copy(name = "Relay", description = "Hold the gold switch for 2 seconds to open the gate. Collect both keys, save the checkpoint and dodge the remaining patrol.",
        difficulty = Difficulty.MEDIUM, hazards = emptyList(),
        movingObstacles = COOP_LEVEL.movingObstacles.drop(1),
        pressureSwitch = PressureSwitch(BallPosition(0.20f, 0.68f), Obstacle(0.32f, 0.65f, 0.37f, 1f))),
    COOP_LEVEL.copy(name = "Neon Challenge", description = "Collect both keys and reach the goal in 100 seconds. Faster patrols and red hazard zones demand careful timing.",
        difficulty = Difficulty.HARD, timeLimitSeconds = 100,
        movingObstacles = COOP_LEVEL.movingObstacles.map { it.copy(periodSeconds = it.periodSeconds * 0.7f) },
        hazards = COOP_LEVEL.hazards + HazardZone("challenge-low", Obstacle(0.43f, 0.85f, 0.58f, 0.95f)))
)

val COOP_LEVELS = ORIGINAL_COOP_LEVELS + TeamCourse.entries.map { it.level }

enum class CoopPhase { CALIBRATING, COUNTDOWN, PLAYING, WON, LOST }

enum class CoopPauseReason(val message: String) {
    CONNECTION_LOST("Connection restored. Both players must recalibrate before resuming."),
    CONTROLS_SWAPPED("Controls swapped. Both players must recalibrate for their new axis."),
    REQUESTED("A player opened pause or changed settings."),
    BACKGROUND("A player's app left the foreground."),
    ORIENTATION("A player's screen rotated or needs fresh calibration."),
    HOST_INPUT("The host's tilt updates stopped. Keep both apps open and check Wi-Fi."),
    GUEST_INPUT("The guest's tilt updates stopped. Keep both apps open and check Wi-Fi.")
}

/** Brief gaps freeze simulation; only a sustained gap invalidates calibration. */
internal fun coopInputPauseReason(now: Long, hostAt: Long, guestAt: Long): CoopPauseReason? = when {
    now - hostAt > 3_000_000_000L -> CoopPauseReason.HOST_INPUT
    now - guestAt > 3_000_000_000L -> CoopPauseReason.GUEST_INPUT
    else -> null
}

internal fun coopInputsFresh(now: Long, hostAt: Long, guestAt: Long): Boolean =
    now - hostAt <= 250_000_000L && now - guestAt <= 250_000_000L

internal fun coopRoundDestination(round: CoopRoundState, next: Boolean): Int? {
    if (round.levelIndex !in COOP_COURSES.indices || round.phase !in listOf(CoopPhase.WON, CoopPhase.LOST)) return null
    if (next && round.phase != CoopPhase.WON) return null
    if (round.levelIndex == COOP_PRACTICE_INDEX) return if (next) 0 else COOP_PRACTICE_INDEX
    if (round.levelIndex == COOP_SPLIT_CLUE_INDEX) return if (next) null else COOP_SPLIT_CLUE_INDEX
    return if (next) (round.levelIndex + 1) % COOP_LEVELS.size else round.levelIndex
}

data class CoopFeedbackEvent(val id: Int, val token: Int, val sound: GameSound)

/** Consume even muted/background events so they cannot play later when sound is enabled. */
internal fun unseenCoopEvents(events: List<CoopFeedbackEvent>, lastId: Int, token: Int): List<CoopFeedbackEvent> =
    events.filter { it.id > lastId && it.token == token }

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
    val damageCooldown: Float = 0f,
    val events: List<CoopFeedbackEvent> = emptyList(),
    val levelIndex: Int = 1,
    val roundId: Int = token,
    val pauseReason: CoopPauseReason? = null,
    val switchHold: Float = 0f,
    val gateOpen: Boolean = false,
    val practiceStep: Int = 0,
    val controlsSwapped: Boolean = false,
    val result: CoopResult? = null,
    val linkRemaining: Float = 0f,
    // Latest paired steering in board coordinates, before the diagonal speed cap.
    // Null means we do not have a fresh pair of inputs for the meters.
    val steering: TiltInput? = null
) {
    val seconds get() = ceil(remaining.toDouble()).toInt()
    internal fun controlsHorizontal(role: CoopRole) = (role == CoopRole.HOST) != controlsSwapped
    internal fun partnerTilt(role: CoopRole): Float? =
        if (controlsHorizontal(role)) steering?.y else steering?.x

    fun frame(): String = "ROUND $token ${phase.name} ${ball.x} ${ball.y} $remaining $countdown $health $hits ${if (hostCalibrated) 1 else 0} ${if (guestCalibrated) 1 else 0} $elapsed ${collectedIds.sorted().joinToString(",").ifEmpty { "-" }} ${activeCheckpointId ?: "-"} $slowdownRemaining $damageCooldown " +
        events.joinToString(",") { "${it.id}:${it.token}:${it.sound.name}" }.ifEmpty { "-" } + " $levelIndex $roundId ${pauseReason?.name ?: "-"} $switchHold ${if (gateOpen) 1 else 0} $practiceStep ${if (controlsSwapped) 1 else 0} ${result?.encode() ?: "-"} $linkRemaining " +
        (steering?.let { "${it.x}:${it.y}" } ?: "-")

    companion object {
        fun parse(frame: String): CoopRoundState {
            val p = frame.split(' ')
            require(p.size == 27 && p[0] == "ROUND")
            val phase = CoopPhase.valueOf(p[2])
            val steering = p[26].takeUnless { it == "-" }?.let { pair ->
                require(phase == CoopPhase.PLAYING || phase == CoopPhase.COUNTDOWN)
                val values = pair.split(':')
                require(values.size == 2)
                fun axis(value: String) = value.toFloat().also { require(it in -1.35f..1.35f) }
                TiltInput(axis(values[0]), axis(values[1]))
            }
            val levelIndex = p[17].toInt().also { require(it in COOP_COURSES.indices) }
            val level = COOP_COURSES[levelIndex]
            val result = p[24].takeUnless { it == "-" }?.let(CoopResult::decode)
            require(result == null || (p[2] == "WON" && levelIndex in COOP_LEVELS.indices &&
                result.elapsedSeconds <= level.timeLimitSeconds && result.health == p[7].toInt() && result.hits == p[8].toInt()))
            require(p[23] in listOf("0", "1"))
            require(levelIndex != COOP_PRACTICE_INDEX || p[23] == "0")
            val practiceStep = p[22].toInt().also { require(it in 0..if (levelIndex == COOP_PRACTICE_INDEX) 4 else 0) }
            val roundId = p[18].toInt().also { require(it > 0 && it <= p[1].toInt()) }
            fun number(i: Int, max: Float): Float = p[i].toFloat().also { require(it.isFinite() && it in 0f..max) }
            val ball = BallPosition(number(3, 1f), number(4, 1f))
            require(p[9] in listOf("0", "1") && p[10] in listOf("0", "1"))
            require(p[21] in listOf("0", "1"))
            val switchHold = number(20, level.pressureSwitch?.holdSeconds ?: 0f)
            val gateOpen = p[21] == "1"
            require(!gateOpen || (level.pressureSwitch != null && switchHold == level.pressureSwitch.holdSeconds))
            val keys = if (p[12] == "-") emptySet() else p[12].split(',').toSet()
            require(keys.all { id -> level.collectibles.any { it.id == id } })
            if (levelIndex == COOP_SPLIT_CLUE_INDEX && keys.isNotEmpty()) {
                require(splitCluePuzzle(roundId).firstKey.keyId in keys)
            }
            val checkpoint = p[13].takeUnless { it == "-" }
            require(checkpoint == null || level.checkpoints.any { it.id == checkpoint })
            val team = teamCourseAt(levelIndex)
            val linkRemaining = number(25, team?.linkSeconds?.toFloat() ?: 0f)
            if (team != null) {
                if (team.linkSeconds > 0) require((keys.size == 1) == (linkRemaining > 0f))
                if (team == TeamCourse.CROSS_TALK) {
                    require(keys.indices.all { cornerKey(roundId, it).id in keys })
                }
                if (level.pressureSwitch != null && !gateOpen) {
                    require(keys.isEmpty() && checkpoint == null)
                    if (switchHold > 0f) require(ball == level.pressureSwitch.position)
                }
                if (p[2] == "WON") require(isGoalUnlocked(level, keys))
            }
            val events = if (p[16] == "-") emptyList() else p[16].split(',').map { encoded ->
                val fields = encoded.split(':')
                require(fields.size == 3)
                CoopFeedbackEvent(fields[0].toInt().also { require(it > 0) },
                    fields[1].toInt().also { require(it > 0) }, GameSound.valueOf(fields[2]))
            }
            require(events.size <= 16 && events.zipWithNext().all { (a, b) -> a.id < b.id })
            return CoopRoundState(
                p[1].toInt().also { require(it > 0) }, phase,
                ball, number(5, level.timeLimitSeconds.toFloat()), number(6, 3f),
                p[7].toInt().also { require(it in 0..MAX_HEALTH) },
                p[8].toInt().also { require(it >= 0) }, p[9] == "1", p[10] == "1",
                number(11, if (level.timeLimitSeconds == 0) Float.MAX_VALUE else level.timeLimitSeconds + 1f), keys, checkpoint,
                number(14, WALL_SLOWDOWN_SECONDS), number(15, DAMAGE_COOLDOWN_SECONDS), events, levelIndex, roundId,
                p[19].takeUnless { it == "-" }?.let(CoopPauseReason::valueOf), switchHold, gateOpen, practiceStep, p[23] == "1", result,
                linkRemaining, steering
            )
        }
    }
}

/** Only the host runs this simulation. The guest renders its snapshots. */
internal class CoopRoundEngine(token: Int, private val level: GameLevel = COOP_LEVEL, levelIndex: Int = 1) {
    private val practice = levelIndex == COOP_PRACTICE_INDEX
    private val splitClue = if (levelIndex == COOP_SPLIT_CLUE_INDEX) splitCluePuzzle(token) else null
    private val team = teamCourseAt(levelIndex)
    private val signal = if (team?.level?.pressureSwitch != null) SignalCommand(token) else null
    private val hazards = level.hazards.map { it.bounds } + listOfNotNull(splitClue?.trap)
    var state = CoopRoundState(token, ball = level.start, remaining = level.timeLimitSeconds.toFloat(), levelIndex = levelIndex)
        private set
    private var touching = false
    // Keep a single clock for scoring, patrols and the deadline. Two Float accumulators
    // drift apart over the thousands of physics steps in a timed round.
    private var elapsedSeconds = 0.0
    private val wallHits = ArrayDeque<Float>()
    private var nextEventId = 0
    private fun emit(sound: GameSound) {
        state = state.copy(events = (state.events + CoopFeedbackEvent(++nextEventId, state.token, sound)).takeLast(16))
    }

    fun calibrate(host: Boolean, token: Int) {
        if (token != state.token || state.phase != CoopPhase.CALIBRATING) return
        state = if (host) state.copy(hostCalibrated = true) else state.copy(guestCalibrated = true)
        if (state.hostCalibrated && state.guestCalibrated) {
            state = state.copy(phase = CoopPhase.COUNTDOWN, countdown = 3f, pauseReason = null)
            emit(GameSound.COUNTDOWN)
        }
    }

    fun suspendRound(reason: CoopPauseReason = CoopPauseReason.REQUESTED) {
        if (state.phase == CoopPhase.WON || state.phase == CoopPhase.LOST) return
        val fullyCharged = signal != null && state.switchHold == level.pressureSwitch?.holdSeconds
        state = state.copy(token = state.token + 1, phase = CoopPhase.CALIBRATING,
            hostCalibrated = false, guestCalibrated = false, countdown = 3f, pauseReason = reason, steering = null,
            switchHold = if (state.gateOpen || fullyCharged) state.switchHold else 0f)
        touching = false
    }

    fun swapControls(token: Int): Boolean {
        if (token != state.token || practice || state.phase != CoopPhase.CALIBRATING || state.pauseReason == null) return false
        state = state.copy(controlsSwapped = !state.controlsSwapped)
        suspendRound(CoopPauseReason.CONTROLS_SWAPPED)
        return true
    }

    fun clearSteering() {
        if (state.steering != null) state = state.copy(steering = null)
    }

    fun tickPlayerInputs(seconds: Float, host: Float, guest: Float) {
        if (state.controlsSwapped) tick(seconds, guest, host) else tick(seconds, host, guest)
    }

    fun tick(seconds: Float, horizontal: Float, vertical: Float) {
        if (!seconds.isFinite() || seconds <= 0f || !horizontal.isFinite() || !vertical.isFinite()) return
        if (state.phase != CoopPhase.COUNTDOWN && state.phase != CoopPhase.PLAYING) return
        val steering = TiltInput(horizontal.coerceIn(-1.35f, 1.35f), vertical.coerceIn(-1.35f, 1.35f))
        val dt = seconds.coerceAtMost(0.05f)
        if (state.phase == CoopPhase.COUNTDOWN) {
            val previous = ceil(state.countdown.toDouble()).toInt()
            val left = (state.countdown - dt).coerceAtLeast(0f)
            state = state.copy(countdown = left, steering = steering,
                phase = if (left == 0f) CoopPhase.PLAYING else CoopPhase.COUNTDOWN)
            if (left == 0f) emit(GameSound.GO)
            else if (ceil(left.toDouble()).toInt() < previous) emit(GameSound.COUNTDOWN)
            return
        }
        // Combine the independently controlled axes, then cap diagonal speed.
        val x = if (practice && state.practiceStep == 1) 0f else steering.x
        val y = if (practice && state.practiceStep == 0) 0f else steering.y
        val strength = maxOf(abs(x), abs(y), 0.0001f)
        val scale = maxOf(1f, sqrt(x * x + y * y) / strength)
        // Signal pads read each player's own tilt. Diagonal speed limiting applies only to travel.
        val gesture = TiltInput(x, y)
        var travel = TiltInput(x / scale, y / scale)
        // Small steps also catch moving walls sweeping across a stationary ball.
        val steps = ceil((dt / 0.005f).toDouble()).toInt().coerceAtLeast(1)
        repeat(steps) {
            if (state.phase != CoopPhase.PLAYING) return@repeat
            val before = state
            step(dt / steps, travel, gesture)
            // Don't carry a stale move past a respawn or into the next practice lesson.
            if (state.health < before.health || state.practiceStep != before.practiceStep) travel = TiltInput(0f, 0f)
        }
        state = state.copy(steering = steering.takeIf { state.phase == CoopPhase.PLAYING })
        if (state.phase == CoopPhase.WON && state.result == null) state = state.copy(result = calculateCoopResult(state))
    }

    private fun step(dt: Float, travel: TiltInput, gesture: TiltInput) {
        elapsedSeconds += dt
        val elapsed = elapsedSeconds.toFloat()
        // As in solo, reaching zero ends the round before any move or pickup on that step.
        if (level.timeLimitSeconds > 0 && elapsed >= level.timeLimitSeconds) {
            state = state.copy(phase = CoopPhase.LOST, elapsed = level.timeLimitSeconds.toFloat(), remaining = 0f)
            emit(GameSound.GAME_OVER)
            return
        }
        val previousMoving = movingObstaclesAt(level, state.elapsed)
        val link = (state.linkRemaining - dt).coerceAtLeast(0f)
        val expired = state.linkRemaining > 0f && link == 0f
        if (expired) emit(GameSound.COLLISION)
        else if (link > 0f && link <= 3f && ceil(link) < ceil(state.linkRemaining)) emit(GameSound.COUNTDOWN)
        state = state.copy(elapsed = elapsed, remaining = (level.timeLimitSeconds - elapsed).coerceAtLeast(0f),
            linkRemaining = link, collectedIds = if (expired) emptySet() else state.collectedIds,
            slowdownRemaining = (state.slowdownRemaining - dt).coerceAtLeast(0f),
            damageCooldown = (state.damageCooldown - dt).coerceAtLeast(0f))
        val moving = movingObstaclesAt(level, state.elapsed)
        val swept = previousMoving.zip(moving) { a, b -> Obstacle(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
        val speed = TILT_SPEED_PER_SECOND * if (state.slowdownRemaining > 0f) WALL_SLOWDOWN_MULTIPLIER else 1f
        val docked = signal != null && !state.gateOpen && state.ball == level.pressureSwitch?.position
        val delta = tiltDisplacement(travel, if (docked) 0f else speed, dt, COOP_ASPECT)
        val movingContact = ballIntersectsAnyObstacle(state.ball, swept, COOP_ASPECT) ||
            movementIntersectsAnyObstacle(state.ball, delta.x, delta.y, swept, COOP_ASPECT)
        if (movingContact) {
            damageAndRespawn()
        } else {
            val gate = level.pressureSwitch?.gate?.takeUnless { state.gateOpen }
            val move = tryMoveBall(state.ball, delta.x, delta.y, level.obstacles + moving + listOfNotNull(gate), COOP_ASPECT)
            if (ballIntersectsAnyObstacle(move.position, hazards, COOP_ASPECT)) {
                damageAndRespawn()
            } else {
                state = state.copy(ball = move.position)
                updateSwitch(dt, gesture, docked)
                if (practice) {
                    val target = PRACTICE_TARGETS.getOrNull(state.practiceStep)
                    if (target != null) {
                        val dx = (state.ball.x - target.x) * COOP_ASPECT
                        val dy = state.ball.y - target.y
                        if (sqrt(dx * dx + dy * dy) < 0.06f) {
                            // Center each completed target so the following single-axis
                            // lesson cannot become unreachable due to lateral drift.
                            state = state.copy(ball = target, practiceStep = state.practiceStep + 1)
                            emit(GameSound.KEY)
                        }
                    } else if (state.practiceStep == 3 && state.gateOpen) {
                        state = state.copy(practiceStep = 4)
                        emit(GameSound.GOAL_UNLOCKED)
                    }
                }
                if (move.collided && !touching) {
                    while (wallHits.isNotEmpty() && state.elapsed - wallHits.first() > RAPID_WALL_HIT_WINDOW_SECONDS) wallHits.removeFirst()
                    wallHits.addLast(state.elapsed)
                    state = state.copy(hits = state.hits + 1)
                    emit(GameSound.COLLISION)
                    if (!practice && wallHits.size >= RAPID_WALL_HIT_THRESHOLD) {
                        state = state.copy(slowdownRemaining = WALL_SLOWDOWN_SECONDS)
                        wallHits.clear()
                        emit(GameSound.SLOWDOWN)
                    }
                }
                touching = move.collided
                collectTargets()
                if ((!practice || state.practiceStep == 4) && (level.pressureSwitch == null || state.gateOpen) &&
                    isGoalUnlocked(level, state.collectedIds) && isInsideGoal(state.ball, level.goal, COOP_ASPECT)) {
                    state = state.copy(phase = CoopPhase.WON)
                    emit(GameSound.COMPLETE)
                }
            }
        }
    }

    private fun updateSwitch(dt: Float, input: TiltInput, docked: Boolean) {
        val plate = level.pressureSwitch ?: return
        if (state.gateOpen || (practice && state.practiceStep < 3)) return
        // Require the whole ball on the plate, using the same aspect ratio as rendering.
        val dx = (state.ball.x - plate.position.x) * COOP_ASPECT
        val dy = state.ball.y - plate.position.y
        val inside = sqrt(dx * dx + dy * dy) <= plate.radius - BALL_RADIUS
        if (signal == null) {
            val hold = if (inside) plate.advanceHold(state.switchHold, dt) else 0f
            state = state.copy(switchHold = hold, gateOpen = hold >= plate.holdSeconds)
        } else if (inside) {
            if (!docked) emit(GameSound.CHECKPOINT)
            val wasCharging = state.switchHold < plate.holdSeconds
            state = signal.charge(state, input, plate, dt)
            if (wasCharging && state.switchHold >= plate.holdSeconds) emit(GameSound.GO)
        }
    }

    private fun collectTargets() {
        val checkpoint = checkpointAt(state.ball, level, COOP_ASPECT)
        if (checkpoint != null && checkpoint.id != state.activeCheckpointId) {
            state = state.copy(activeCheckpointId = checkpoint.id)
            emit(GameSound.CHECKPOINT)
        }
        if (isGoalUnlocked(level, state.collectedIds)) return
        val touched = collectibleIdsAt(state.ball, level, COOP_ASPECT)
        if (touched.isEmpty()) return
        val newKeys = when {
            splitClue != null -> setOfNotNull(splitClue.availableKeyId(state.collectedIds)?.takeIf { it in touched })
            team == TeamCourse.CROSS_TALK ->
                setOfNotNull(cornerKey(state.roundId, state.collectedIds.size).id.takeIf { it in touched })
            else -> touched - state.collectedIds
        }
        if (newKeys.isEmpty()) return
        val collected = state.collectedIds + newKeys
        val link = if (collected.size == 1 && team != null) team.linkSeconds.toFloat() else 0f
        state = state.copy(collectedIds = collected, linkRemaining = link)
        emit(GameSound.KEY)
        if (isGoalUnlocked(level, collected)) emit(GameSound.GOAL_UNLOCKED)
    }

    private fun damageAndRespawn() {
        if (practice) return
        if (!state.gateOpen) state = state.copy(switchHold = 0f)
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
        emit(if (health == 0) GameSound.GAME_OVER else GameSound.DAMAGE)
    }
}
