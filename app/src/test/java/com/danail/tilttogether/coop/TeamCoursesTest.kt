package com.danail.tilttogether.coop

import com.danail.tilttogether.game.BallPosition
import com.danail.tilttogether.game.MAX_HEALTH
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class TeamCoursesTest {
    @Test fun wrongKeyHintOnlyAppearsForAnUncollectedOutOfSequenceKey() {
        val start = playing(TeamCourse.CROSS_TALK).state
        val right = cornerKey(start.roundId, 0)
        val wrong = cornerKey(start.roundId, 1)
        assertFalse(touchesWrongKey(start.copy(ball = right.position)))
        assertTrue(touchesWrongKey(start.copy(ball = wrong.position)))
        assertFalse(touchesWrongKey(start.copy(ball = wrong.position, phase = CoopPhase.CALIBRATING)))
        assertFalse(touchesWrongKey(start.copy(ball = right.position, collectedIds = setOf(right.id))))
        assertTrue(touchesWrongKey(CoopRoundState(token = 1, phase = CoopPhase.PLAYING,
            levelIndex = COOP_SPLIT_CLUE_INDEX, ball = COOP_SPLIT_CLUE.collectibles.first().position)))
        assertFalse(touchesWrongKey(playing(TeamCourse.FLASH_RUN).state))
    }

    @Test fun eachPlayerCanTellWhenTheirTiltAndReleaseAreAccepted() {
        val start = playing(TeamCourse.SIGNAL_LOCK).state
        val pad = TeamCourse.SIGNAL_LOCK.level.pressureSwitch!!
        val docked = start.copy(ball = pad.position)
        assertNull(signalFeedback(start, true, .5f))
        assertTrue(signalFeedback(docked, true, .1f)!!.startsWith("Tilt RIGHT"))
        assertTrue(signalFeedback(docked, true, .15f)!!.startsWith("Hold RIGHT"))
        assertTrue(signalFeedback(docked, false, -.15f)!!.startsWith("Hold UP"))
        assertTrue(signalFeedback(docked.copy(switchHold = .5f), false, -.15f)!!.startsWith("Both"))
        val charged = docked.copy(switchHold = pad.holdSeconds)
        assertTrue(signalFeedback(charged, true, .08f)!!.contains("neutral"))
        assertTrue(signalFeedback(charged, true, .05f)!!.contains("centered"))
        assertNull(signalFeedback(charged.copy(gateOpen = true), true, .0f))
    }

    private fun playing(course: TeamCourse, roundId: Int = 1): CoopRoundEngine {
        val engine = CoopRoundEngine(roundId, course.level, COOP_LEVELS.indexOf(course.level))
        engine.calibrateAndStart()
        repeat(roundId % 4 * 25) { engine.tick(0.05f, 0f, 0f) }
        return engine
    }

    private fun CoopRoundEngine.calibrateAndStart() {
        calibrate(true, state.token)
        calibrate(false, state.token)
        repeat(62) { if (state.phase == CoopPhase.COUNTDOWN) tick(0.05f, 0f, 0f) }
        assertEquals(CoopPhase.PLAYING, state.phase)
    }

    // Drive the host engine through each route using moderate tilt, never teleport the ball.
    private fun CoopRoundEngine.go(x: Float, y: Float) {
        repeat(600) {
            if (state.phase == CoopPhase.WON) return
            val dx = x - state.ball.x
            val dy = y - state.ball.y
            if (abs(dx) < 0.001f && abs(dy) < 0.001f) return
            tick(0.02f, (dx * 100f).coerceIn(-0.55f, 0.55f), (dy * 100f).coerceIn(-0.55f, 0.55f))
        }
        fail("Unreachable waypoint $x, $y from $state")
    }

    private fun CoopRoundEngine.verifyWin() {
        assertEquals(CoopPhase.WON, state.phase)
        assertEquals(MAX_HEALTH, state.health)
        assertEquals(0, state.hits)
        assertNotNull(state.result)
        assertEquals(COOP_LEVELS[state.levelIndex].collectibles.size, state.collectedIds.size)
        assertEquals(state, CoopRoundState.parse(state.frame()))
    }

    private fun CoopRoundEngine.matchSignal() {
        val dock = COOP_LEVELS[state.levelIndex].pressureSwitch!!
        assertEquals(dock.position, state.ball)
        // Read only the hint on each player's own device.
        fun tilt(role: CoopRole): Float {
            val hint = teamHint(CoopRoundState.parse(state.frame()), role)!!
            return when {
                "RIGHT" in hint || "DOWN" in hint -> 0.5f
                "LEFT" in hint || "UP" in hint -> -0.5f
                else -> error(hint)
            }
        }
        val host = tilt(CoopRole.HOST)
        val guest = tilt(CoopRole.GUEST)
        repeat(22) { tickPlayerInputs(0.05f, host, 0f) }
        repeat(22) { tickPlayerInputs(0.05f, -host, guest) }
        assertEquals(0f, state.switchHold, 0f)
        assertFalse(state.gateOpen)
        repeat(10) { tickPlayerInputs(0.05f, host, guest) }
        assertTrue(state.switchHold in 0.49f..0.51f)
        assertEquals(state, CoopRoundState.parse(state.frame()))
        tickPlayerInputs(0.05f, 0f, 0f)
        assertEquals(0f, state.switchHold, 0f)
        repeat(22) { tickPlayerInputs(0.05f, host, guest) }
        assertEquals(dock.holdSeconds, state.switchHold, 0f)
        assertEquals(dock.position, state.ball)
        assertTrue("neutral" in teamHint(state, CoopRole.HOST)!!)
        tickPlayerInputs(0.05f, host, 0f)
        assertFalse(state.gateOpen)
        tickPlayerInputs(0.05f, 0f, 0f)
        assertTrue(state.gateOpen)
        assertEquals(dock.position, state.ball)
        assertEquals(state, CoopRoundState.parse(state.frame()))
    }

    @Test fun signalPadReadsEachPlayersOwnTiltBeforeLimitingDiagonalSpeed() {
        val level = TeamCourse.SIGNAL_LOCK.level
        val pad = level.pressureSwitch!!
        val e = CoopRoundEngine(1, level.copy(start = pad.position), COOP_LEVELS.indexOf(level))
        e.calibrateAndStart()
        // Both inputs clear 0.12 individually. A speed-limited diagonal would shrink each to 0.106.
        repeat(19) { e.tickPlayerInputs(0.05f, 0.15f, -0.15f) }
        assertTrue(e.state.switchHold < pad.holdSeconds)
        e.tickPlayerInputs(0.05f, 0.15f, -0.15f)
        assertEquals(pad.holdSeconds, e.state.switchHold, 0f)
        // Conversely, two 0.07 tilts must not be mistaken for two neutral inputs.
        e.tickPlayerInputs(0.05f, 0.07f, -0.07f)
        assertFalse(e.state.gateOpen)
        e.tickPlayerInputs(0.05f, 0f, 0f)
        assertTrue(e.state.gateOpen)
        assertEquals(pad.position, e.state.ball)
    }

    @Test fun allSignalDirectionsWorkAfterSwappingAtTheDock() {
        for (roundId in 1..4) {
            val e = playing(TeamCourse.SIGNAL_LOCK, roundId)
            e.go(0.09f, 0.64f)
            e.go(0.49f, 0.64f)
            e.go(0.49f, 0.79f)
            val horizontal = teamHint(e.state, CoopRole.HOST)
            val vertical = teamHint(e.state, CoopRole.GUEST)
            assertNotEquals(horizontal, vertical)
            e.suspendRound()
            assertTrue(e.swapControls(e.state.token))
            assertEquals(horizontal, teamHint(e.state, CoopRole.GUEST))
            assertEquals(vertical, teamHint(e.state, CoopRole.HOST))
            e.calibrateAndStart()
            e.matchSignal()
            e.go(0.80f, 0.73f)
            e.go(0.80f, 0.20f)
            e.go(0.59f, 0.15f)
            e.go(0.59f, 0.34f)
            e.go(0.09f, 0.34f)
            e.go(0.09f, 0.19f)
            e.verifyWin()
        }
    }

    @Test fun everyCrossTalkRouteCanBeSolvedWithOnlyTheTwoPrivateClues() {
        val orders = mutableSetOf<List<BallPosition>>()
        for (id in 1..12) {
            val e = playing(TeamCourse.CROSS_TALK, id)
            fun visit(x: Float, y: Float) {
                val lane = if (x < 0.5f) 0.40f else 0.60f
                e.go(lane, 0.50f)
                e.go(lane, y)
                e.go(x, y)
                e.go(lane, y)
                e.go(lane, 0.50f)
                e.go(0.50f, 0.46f)
            }
            val order = mutableListOf<BallPosition>()
            repeat(4) { step ->
                val host = teamHint(e.state, CoopRole.HOST)!!
                val guest = teamHint(CoopRoundState.parse(e.state.frame()), CoopRole.GUEST)!!
                assertTrue("row" in host && "column" !in host)
                assertTrue("column" in guest && "row" !in guest)
                val x = if ("LEFT" in guest) 0.11f else 0.89f
                val y = if ("TOP" in host) 0.15f else 0.85f
                if (step == 0) {
                    visit(1f - x, y)
                    assertTrue(e.state.collectedIds.isEmpty())
                    assertEquals(CoopPhase.PLAYING, e.state.phase)
                    e.suspendRound(CoopPauseReason.CONNECTION_LOST)
                    e.calibrateAndStart()
                    assertEquals(host, teamHint(e.state, CoopRole.HOST))
                    assertEquals(guest, teamHint(e.state, CoopRole.GUEST))
                }
                visit(x, y)
                order.add(BallPosition(x, y))
                assertEquals(step + 1, e.state.collectedIds.size)
            }
            orders.add(order)
            e.verifyWin()
        }
        assertEquals(12, orders.size)
    }

    private fun CoopRoundEngine.firstFlashKey() {
        go(0.385f, 0.50f)
        go(0.385f, 0.16f)
        go(0.17f, 0.16f)
        assertEquals(1, state.collectedIds.size)
        assertTrue(state.linkRemaining > 0f)
        assertEquals(state, CoopRoundState.parse(state.frame()))
    }

    @Test fun flashRunCanLinkEitherWayAndReachTheGoal() {
        for (id in 1..4) {
            val e = playing(TeamCourse.FLASH_RUN, id)
            if (id % 2 == 0) {
                e.firstFlashKey()
                e.go(0.385f, 0.16f)
                e.go(0.385f, 0.84f)
                e.go(0.83f, 0.84f)
                e.go(0.615f, 0.84f)
                e.go(0.615f, 0.50f)
            } else {
                e.go(0.385f, 0.50f)
                e.go(0.385f, 0.84f)
                e.go(0.83f, 0.84f)
                assertTrue("LEFT" in teamHint(e.state, CoopRole.HOST)!!)
                e.go(0.385f, 0.84f)
                e.go(0.385f, 0.16f)
                e.go(0.17f, 0.16f)
                e.go(0.385f, 0.16f)
                e.go(0.385f, 0.50f)
                e.go(0.385f, 0.70f)
                e.go(0.615f, 0.70f)
                e.go(0.615f, 0.50f)
            }
            assertEquals(0f, e.state.linkRemaining, 0f)
            assertEquals(2, e.state.collectedIds.size)
            e.go(0.91f, 0.50f)
            e.verifyWin()
        }
    }

    @Test fun linkPausesDuringRecoveryAndExpiryOnlyResetsTheKeys() {
        val e = playing(TeamCourse.FLASH_RUN)
        e.firstFlashKey()
        e.go(0.385f, 0.16f)
        val remaining = e.state.linkRemaining
        e.suspendRound(CoopPauseReason.CONNECTION_LOST)
        repeat(400) { e.tick(0.05f, 1f, 0f) }
        assertEquals(e.state, CoopRoundState.parse(e.state.frame()))
        e.calibrateAndStart()
        assertEquals(remaining, e.state.linkRemaining, 0f)
        repeat(320) { e.tick(0.05f, 0f, 0f) }
        assertEquals(0f, e.state.linkRemaining, 0f)
        assertTrue(e.state.collectedIds.isEmpty())
        assertEquals(MAX_HEALTH, e.state.health)
        assertEquals(0, e.state.hits)
        e.go(0.17f, 0.16f)
        assertTrue(e.state.linkRemaining > 0f)
    }

    @Test fun finalCircuitCombinesTheSignalWithALinkAndCheckpoint() {
        for (id in 1..4) {
            val e = playing(TeamCourse.FINAL_CIRCUIT, id)
            e.go(0.09f, 0.75f)
            e.go(0.19f, 0.75f)
            e.matchSignal()
            e.go(0.465f, 0.75f)
            assertNotNull(e.state.activeCheckpointId)
            e.go(0.465f, 0.16f)
            assertTrue(e.state.linkRemaining in 12f..13f)
            assertEquals(e.state, CoopRoundState.parse(e.state.frame()))
            e.go(0.465f, 0.69f)
            e.go(0.89f, 0.69f)
            e.go(0.89f, 0.22f)
            e.go(0.90f, 0.81f)
            e.verifyWin()
        }
    }

    @Test fun wireRejectsImpossibleLinkTimersAndOutOfOrderCorners() {
        fun reject(round: CoopRoundState) {
            assertThrows(IllegalArgumentException::class.java) { CoopRoundState.parse(round.frame()) }
        }
        val e = playing(TeamCourse.FLASH_RUN)
        reject(e.state.copy(linkRemaining = 2f))
        e.firstFlashKey()
        for (bad in listOf(-1f, 0f, Float.NaN, 17f)) reject(e.state.copy(linkRemaining = bad))
        val cross = playing(TeamCourse.CROSS_TALK)
        reject(cross.state.copy(collectedIds = setOf(cornerKey(1, 1).id)))
        reject(cross.state.copy(linkRemaining = 1f))
        reject(playing(TeamCourse.SIGNAL_LOCK).state.copy(switchHold = 0.75f))
    }
}
