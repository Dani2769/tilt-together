package com.danail.tilttogether.solo

import com.danail.tilttogether.audio.GameSound
import com.danail.tilttogether.data.recordCompletion
import com.danail.tilttogether.data.restoredUnlock
import com.danail.tilttogether.game.*
import com.danail.tilttogether.input.TILT_SPEED_PER_SECOND
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sign

class SoloRoundTest {
    @Test fun previousFinaleUnlocksTheNewChapterWithoutLosingStars() {
        val levels = List(GAME_LEVELS.size) { LevelProgress(completed = it < 5, bestStars = if (it < 5) 3 else 0) }
        val old = GameProgress(unlockedLevelIndex = restoredUnlock(4, levels), levels = levels)
        assertEquals(5, old.unlockedLevelIndex)
        val next = recordCompletion(old, 5, remainingSeconds = 43, hits = 1)
        assertEquals(6, next.unlockedLevelIndex)
        assertEquals(levels.take(5), next.levels.take(5))
        assertEquals(4, restoredUnlock(4, levels.map { LevelProgress() }))
        assertEquals(7, restoredUnlock(99, levels))
    }

    @Test fun everySoloCourseCanBeWonAtLowSensitivityWithoutDamageOrWallHits() {
        // All paths start at spawn. Each leg uses only ordinary tilt, never a teleport or invulnerability.
        route(0) { y(.82f); x(.82f) }
        route(1) { x(.85f); y(.41f); x(.09f); y(.70f); x(.86f); y(.84f) }
        route(2) { y(.82f); x(.435f); y(.18f); x(.575f); y(.75f); waitFor(3.4, 2.1); x(.88f); y(.82f) }
        route(3) {
            y(.85f); x(.355f); waitFor(4.6, .35); y(.50f); x(.50f)
            waitFor(3.8, 2.0); y(.15f); x(.90f); y(.85f)
        }
        route(4) {
            x(.78f); x(.50f); waitFor(4.8, .50); y(.50f); x(.42f); y(.82f)
            waitFor(4.0, .83); x(.25f); x(.42f); y(.50f); x(.62f); y(.88f); x(.90f)
        }
        route(5) {
            y(.16f); x(.38f); y(.35f); hold(); x(.42f); y(.84f); x(.63f); y(.52f)
            waitFor(4.2, 1.8); x(.91f); y(.15f)
        }
        route(6) {
            y(.06f); x(.50f); y(.14f); hold(); x(.91f); y(.91f); x(.50f); y(.48f)
        }
        route(7) {
            x(.70f); y(.335f); x(.29f); y(.51f); hold(); y(.92f); x(.94f)
            y(.12f); x(.92f); y(.06f); x(.33f); y(.11f); x(.12f); y(.535f); x(.055f); y(.88f); x(.09f)
        }
    }

    @Test fun switchRequiresUninterruptedContactAndUnlocksPermanently() {
        val level = GAME_LEVELS[5]
        val plate = requireNotNull(level.pressureSwitch)
        val hold = SoloRound(5, ball = plate.position)
        val partial = hold.advance(.20f, still, Sensitivity.MEDIUM)
        assertTrue(partial.hold > 0f)
        assertFalse(partial.gateOpen)
        assertEquals(0f, partial.interrupted().hold, 0f)
        assertEquals(0f, partial.advance(.20f, TiltInput(0f, -1f), Sensitivity.MEDIUM).hold, 0f)

        var open = partial
        repeat(10) { open = open.advance(.2f, still, Sensitivity.MEDIUM) }
        assertTrue(open.gateOpen)
        assertTrue(open.interrupted().gateOpen)
        assertFalse(open.unlocked) // The key still matters.
        val entry = BallPosition(.46f, .84f)
        val closed = hold.copy(ball = entry).advance(.2f, right, Sensitivity.MEDIUM)
        assertTrue(closed.touching)
        assertTrue(closed.ball.x < plate.gate.left)
        assertTrue(open.copy(ball = entry).advance(.2f, right, Sensitivity.MEDIUM).ball.x > plate.gate.left)
    }

    @Test fun aSlowFrameAfterDamageDoesNotSteerAwayFromTheRespawn() {
        val hit = SoloRound(5, ball = BallPosition(.31f, .60f), checkpoint = "stillwater-crossing")
        val reset = hit.advance(.25f, right, Sensitivity.HIGH)
        assertEquals(2, reset.health)
        assertEquals(.25, reset.elapsed, .00001)
        assertEquals(hit.level.checkpoints.single().position, reset.ball)
        assertTrue(reset.advance(.02f, right, Sensitivity.HIGH).ball.x > reset.ball.x)
    }

    @Test fun damageReturnsToCheckpointWithoutLosingEarnedProgress() {
        val start = SoloRound(5, ball = BallPosition(.31f, .60f), keys = setOf("stillwater-key"),
            checkpoint = "stillwater-crossing", hold = 2f)
        val hurt = start.advance(.02f, still, Sensitivity.MEDIUM)
        assertEquals(start.level.checkpoints.single().position, hurt.ball)
        assertEquals(2, hurt.health)
        assertTrue(hurt.unlocked)
        val immune = hurt.copy(ball = start.ball).advance(.02f, still, Sensitivity.MEDIUM)
        assertEquals(2, immune.health)
        assertEquals(hurt.ball, immune.ball)
        assertEquals(GameStatus.LOST, start.copy(health = 1).advance(.02f, still, Sensitivity.MEDIUM).status)
    }

    @Test fun twoSecondsOnThePadOpensTheGateAtCommonFrameRates() {
        val plate = requireNotNull(GAME_LEVELS[5].pressureSwitch)
        for (fps in listOf(50, 60, 90, 120)) {
            var round = SoloRound(5, ball = plate.position)
            repeat(2 * fps - 1) { round = round.advance(1f / fps, still, Sensitivity.MEDIUM) }
            assertFalse("Opened early at $fps fps", round.gateOpen)
            round = round.advance(1f / fps, still, Sensitivity.MEDIUM)
            assertTrue("Still locked at $fps fps", round.gateOpen)
            assertEquals(plate.holdSeconds, round.interrupted().hold, 0f)
        }
    }

    @Test fun timeoutIsTerminalAndCannotBeResetByInterruptions() {
        val sounds = mutableListOf<GameSound>()
        var round = SoloRound(0, elapsed = GAME_LEVELS[0].timeLimitSeconds - .09)
        repeat(10) {
            round = round.interrupted().advance(.02f, still, Sensitivity.MEDIUM) { sounds += it }
        }
        assertEquals(GameStatus.LOST, round.status)
        assertEquals(0, round.seconds)
        assertEquals(listOf(GameSound.GAME_OVER), sounds)
        assertEquals(round, round.advance(.1f, right, Sensitivity.MEDIUM))
    }

    @Test fun starDeadlinesUseActualFinishTimeWhileTheHudShowsTheLastPlayableSecond() {
        val win = SoloRound(0, status = GameStatus.WON)
        val expert = win.level.expertTimeSeconds.toDouble()
        val par = win.level.parTimeSeconds.toDouble()
        assertEquals(3, win.copy(elapsed = expert).result.stars)
        assertEquals(2, win.copy(elapsed = expert + .01).result.stars)
        assertEquals(2, win.copy(elapsed = par).result.stars)
        assertEquals(1, win.copy(elapsed = par + .01).result.stars)
        val lastMoment = win.copy(elapsed = win.level.timeLimitSeconds - .01)
        assertEquals(1, lastMoment.seconds)
        assertEquals(0, lastMoment.result.remainingSeconds)
        assertEquals(win.level.timeLimitSeconds, lastMoment.result.elapsedSeconds)
    }

    private val still = TiltInput(0f, 0f)
    private val right = TiltInput(1f, 0f)

    private fun route(index: Int, drive: Pilot.() -> Unit) {
        val finish = Pilot(index).apply(drive).round
        assertEquals(finish.toString(), GameStatus.WON, finish.status)
        assertEquals(MAX_HEALTH, finish.health)
        assertEquals(0, finish.hits)
        assertTrue(finish.unlocked)
        assertTrue(finish.seconds > 0)
    }

    private class Pilot(index: Int) {
        var round = SoloRound(index)
        private val speed = TILT_SPEED_PER_SECOND * Sensitivity.LOW.speedMultiplier
        fun x(target: Float) {
            val dx = target - round.ball.x
            drive(abs(dx) * SOLO_ASPECT / speed, TiltInput(sign(dx), 0f))
        }
        fun y(target: Float) {
            val dy = target - round.ball.y
            drive(abs(dy) / speed, TiltInput(0f, sign(dy)))
        }
        fun hold() = drive(2.10f)
        fun waitFor(period: Double, offset: Double) =
            drive(((offset + period - round.elapsed % period) % period).toFloat())

        private fun drive(seconds: Float, input: TiltInput = TiltInput(0f, 0f)) {
            var left = seconds
            while (left > .000001f && round.status == GameStatus.PLAYING) {
                val frame = minOf(.016f, left)
                round = round.advance(frame, input, Sensitivity.LOW)
                if (round.hits > 0) fail("Route collided after ${round.elapsed} on ${round.level.name}, ${round.ball}")
                left -= frame
            }
        }
    }
}
