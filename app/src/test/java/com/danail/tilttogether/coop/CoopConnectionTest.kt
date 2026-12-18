package com.danail.tilttogether.coop

import com.danail.tilttogether.audio.GameSound
import com.danail.tilttogether.game.BallPosition
import com.danail.tilttogether.game.TiltInput

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import org.junit.Assert.*
import org.junit.Test

class CoopConnectionTest {
    @Test fun hostCanStartTheCourseChosenInTheGuideWithoutChangingTheRoom() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1", COOP_PRACTICE_INDEX)
            connect(host, guest)
            awaitState(guest) { it.selectedLevelIndex == COOP_PRACTICE_INDEX }
            host.setReady(true)
            guest.setReady(true)
            awaitState(host) { it.hostReady && it.guestReady }
            host.startGame()
            assertEquals(COOP_PRACTICE_INDEX, awaitState(guest) { it.round != null }.round!!.levelIndex)
        } }
    }

    @Test fun onlyHostCanSwapAndGuestReceivesNewAssignment() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1"); connect(host, guest)
            host.setReady(true); guest.setReady(true)
            awaitState(host) { it.hostReady && it.guestReady }; host.startGame()
            val token = awaitState(guest) { it.round != null }.round!!.token
            host.suspendRound(token)
            val paused = awaitState(guest) { it.round!!.token != token }.round!!
            guest.swapControls(paused.token)
            assertFalse(host.state.value.round!!.controlsSwapped)
            host.calibrated(paused.token)
            host.swapControls(paused.token)
            val swapped = awaitState(guest) { it.round!!.controlsSwapped }.round!!
            assertEquals(CoopPauseReason.CONTROLS_SWAPPED, swapped.pauseReason)
            assertFalse(swapped.hostCalibrated || swapped.guestCalibrated)
            guest.calibrated(paused.token); guest.input(paused.token, 1f)
            assertFalse(host.state.value.round!!.guestCalibrated)
            host.calibrated(swapped.token); guest.calibrated(swapped.token)
            repeat(110) { host.input(swapped.token, 0f); guest.input(swapped.token, 0f); Thread.sleep(33) }
            awaitState(guest) { it.round!!.phase == CoopPhase.PLAYING }
            val start = host.state.value.round!!.ball
            repeat(10) { host.input(swapped.token, 0.5f); guest.input(swapped.token, 0f); Thread.sleep(33) }
            val moved = awaitState(guest) { it.round!!.ball.y > start.y }.round!!
            assertEquals(start.x, moved.ball.x, 0f)
            assertEquals(CoopRole.HOST, host.state.value.role)
            assertEquals(CoopRole.GUEST, guest.state.value.role)
        } }
    }

    @Test fun practiceSelectionAndTutorialStepSynchronize() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1"); connect(host, guest)
            host.selectLevel(COOP_PRACTICE_INDEX)
            awaitState(guest) { it.selectedLevelIndex == COOP_PRACTICE_INDEX }
            host.setReady(true); guest.setReady(true)
            awaitState(host) { it.hostReady && it.guestReady }; host.startGame()
            val token = awaitState(guest) { it.round != null }.round!!.token
            host.calibrated(token); guest.calibrated(token)
            val deadline = System.nanoTime() + 12_000_000_000L
            while (guest.state.value.round!!.practiceStep == 0 && System.nanoTime() < deadline) {
                host.input(token, 1f); guest.input(token, 0f); Thread.sleep(20)
            }
            assertEquals(1, guest.state.value.round!!.practiceStep)
            assertEquals(0f, guest.state.value.round!!.remaining, 0f)
            guest.suspendRound(token)
            val paused = awaitState(guest) { it.round!!.phase == CoopPhase.CALIBRATING }.round!!
            assertEquals(1, paused.practiceStep)
            host.returnToRoom()
            awaitState(guest) { it.round == null }
            assertEquals(COOP_PRACTICE_INDEX, guest.state.value.selectedLevelIndex)
        } }
    }

    @Test fun relaySwitchProgressAndOpenGateReachGuest() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1"); connect(host, guest)
            host.selectLevel(1)
            awaitState(guest) { it.selectedLevelIndex == 1 }
            host.setReady(true); guest.setReady(true)
            awaitState(host) { it.hostReady && it.guestReady }; host.startGame()
            val token = awaitState(guest) { it.round != null }.round!!.token
            host.calibrated(token); guest.calibrated(token)
            val plate = COOP_LEVELS[1].pressureSwitch!!
            val deadline = System.nanoTime() + 12_000_000_000L
            var sawProgress = false
            while (!guest.state.value.round!!.gateOpen && System.nanoTime() < deadline) {
                val r = host.state.value.round!!
                host.input(token, ((plate.position.x - r.ball.x) * 100f).coerceIn(-1f, 1f))
                guest.input(token, ((plate.position.y - r.ball.y) * 100f).coerceIn(-1f, 1f))
                val received = guest.state.value.round!!
                if (received.switchHold > 0f && !received.gateOpen) sawProgress = true
                Thread.sleep(20)
            }
            assertTrue(sawProgress)
            assertTrue(guest.state.value.round!!.gateOpen)
            assertTrue(host.state.value.round!!.gateOpen)
            guest.suspendRound(token)
            val paused = awaitState(guest) { it.round!!.phase == CoopPhase.CALIBRATING }.round!!
            assertTrue(paused.gateOpen)
        } }
    }

    @Test fun startupInputDelayKeepsCalibrationAndCountdownWaitsForBothPhones() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1"); connect(host, guest)
            host.setReady(true); guest.setReady(true)
            awaitState(host) { it.hostReady && it.guestReady }; host.startGame()
            val token = awaitState(guest) { it.round != null }.round!!.token
            host.calibrated(token); guest.calibrated(token)
            awaitState(guest) { it.round?.phase == CoopPhase.COUNTDOWN }
            // Simulate guest UI startup taking longer than the old one-second limit.
            repeat(40) { host.input(token, 0f); Thread.sleep(33) }
            val waiting = host.state.value.round!!
            assertEquals(token, waiting.token)
            assertTrue(waiting.hostCalibrated && waiting.guestCalibrated)
            assertEquals(CoopPhase.COUNTDOWN, waiting.phase)
            assertEquals(0f, waiting.elapsed, 0f)
            assertTrue(waiting.countdown > 2.5f)
            repeat(110) { host.input(token, 0f); guest.input(token, 0f); Thread.sleep(33) }
            awaitState(guest) { it.round?.phase == CoopPhase.PLAYING }
            // A short gap after GO freezes gameplay too; it must not move on stale input.
            repeat(40) { host.input(token, 0f); Thread.sleep(33) }
            val stalled = host.state.value.round!!
            assertEquals(token, stalled.token)
            assertEquals(CoopPhase.PLAYING, stalled.phase)
            repeat(10) { host.input(token, 0f); Thread.sleep(33) }
            assertEquals(stalled.remaining, host.state.value.round!!.remaining, 0f)
            // A sustained gap still pauses, and the guest receives the same reason.
            val deadline = System.nanoTime() + 5_000_000_000L
            while (host.state.value.round!!.token == token && System.nanoTime() < deadline) {
                host.input(token, 0f); Thread.sleep(33)
            }
            val paused = awaitState(guest) { it.round!!.token != token }.round!!
            assertEquals(CoopPauseReason.GUEST_INPUT, paused.pauseReason)
            assertFalse(paused.hostCalibrated || paused.guestCalibrated)
        } }
    }

    @Test fun hostSelectionClearsReadyAndGuestReceivesSelectedMap() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1"); connect(host, guest)
            host.setReady(true); guest.setReady(true)
            awaitState(host) { it.hostReady && it.guestReady }
            guest.selectLevel(2)
            assertEquals(0, guest.state.value.selectedLevelIndex)
            host.selectLevel(2)
            val selected = awaitState(guest) { it.selectedLevelIndex == 2 }
            assertFalse(selected.hostReady); assertFalse(selected.guestReady)
            host.startGame()
            assertNull(host.state.value.round)
            host.setReady(true); guest.setReady(true)
            awaitState(host) { it.hostReady && it.guestReady }; host.startGame()
            val round = awaitState(guest) { it.round != null }.round!!
            assertEquals(2, round.levelIndex)
            assertEquals(100f, round.remaining, 0f)
            host.selectLevel(0); guest.nextGame(); host.nextGame(); host.retryGame()
            assertEquals(round.roundId, host.state.value.round!!.roundId)
            assertEquals(2, host.state.value.selectedLevelIndex)
        } }
    }

    @Test fun warmupWinAndRetrySynchronizeFreshRound() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1"); connect(host, guest)
            host.setReady(true); guest.setReady(true)
            awaitState(host) { it.hostReady && it.guestReady }; host.startGame()
            val token = awaitState(guest) { it.round != null }.round!!.token
            host.calibrated(token); guest.calibrated(token)
            val targets = listOf(BallPosition(0.1f, 0.75f), BallPosition(0.5f, 0.75f),
                BallPosition(0.5f, 0.23f), BallPosition(0.9f, 0.23f), BallPosition(0.9f, 0.5f))
            var target = 0
            val deadline = System.nanoTime() + 30_000_000_000L
            while (host.state.value.round!!.phase != CoopPhase.WON && System.nanoTime() < deadline) {
                val r = host.state.value.round!!
                val aim = targets[target]
                val dx = aim.x - r.ball.x; val dy = aim.y - r.ball.y
                if (kotlin.math.abs(dx) < 0.005f && kotlin.math.abs(dy) < 0.005f && target < targets.lastIndex) target++
                host.input(token, (dx * 100).coerceIn(-1f, 1f))
                guest.input(token, (dy * 100).coerceIn(-1f, 1f))
                Thread.sleep(20)
            }
            val won = awaitState(guest) { it.round!!.phase == CoopPhase.WON }.round!!
            assertNotNull(won.result)
            assertEquals(host.state.value.round!!.result, won.result)
            guest.retryGame()
            assertEquals(won.roundId, guest.state.value.round!!.roundId)
            host.retryGame()
            val retry = awaitState(guest) { it.round!!.roundId != won.roundId }.round!!
            assertEquals(0, retry.levelIndex)
            assertEquals(CoopPhase.CALIBRATING, retry.phase)
            assertEquals(COOP_LEVELS[0].start, retry.ball)
            assertEquals(90f, retry.remaining, 0f)
            assertEquals(0, retry.hits)
            assertTrue(retry.events.isEmpty())
            assertNull(retry.result)
            assertFalse(retry.hostCalibrated); assertFalse(retry.guestCalibrated)
            host.calibrated(token); guest.input(token, 1f)
            assertFalse(host.state.value.round!!.hostCalibrated)
        } }
    }

    @Test fun sharedRoundStartsCalibratesMovesPausesAndReturnsToRoom() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1")
            connect(host, guest)
            host.startGame()
            assertNull(host.state.value.round)
            host.setReady(true); guest.setReady(true)
            awaitState(host) { it.hostReady && it.guestReady }
            guest.startGame()
            assertNull(guest.state.value.round)
            host.startGame()
            val token = awaitState(guest) { it.round != null }.round!!.token
            host.calibrated(token)
            guest.calibrated(token)
            awaitState(host) { it.round?.phase == CoopPhase.COUNTDOWN }
            // Inputs are refreshed by each foreground phone, including during the countdown.
            repeat(110) {
                host.input(token, 0f); guest.input(token, 0f); Thread.sleep(33)
            }
            awaitState(guest) { it.round?.phase == CoopPhase.PLAYING }
            val feedback = guest.state.value.round!!.events
            assertEquals(3, feedback.count { it.sound == GameSound.COUNTDOWN })
            assertEquals(1, feedback.count { it.sound == GameSound.GO })
            assertEquals(feedback.size, feedback.map { it.id }.toSet().size)
            repeat(10) {
                host.input(token, 0.8f); guest.input(token, 0.8f); Thread.sleep(33)
            }
            val moved = awaitState(guest) { it.round!!.ball.x > COOP_LEVEL.start.x && it.round.ball.y > COOP_LEVEL.start.y }
            assertTrue(moved.round!!.remaining < COOP_LEVEL.timeLimitSeconds)
            guest.suspendRound(token)
            val paused = awaitState(guest) { it.round?.phase == CoopPhase.CALIBRATING }.round!!
            assertTrue(paused.token > token)
            assertFalse(paused.hostCalibrated)
            host.calibrated(paused.token)
            awaitState(guest) { it.round!!.hostCalibrated }
            // Changing the guest's sensitivity must invalidate the host's completed calibration too.
            guest.suspendRound(paused.token)
            val reset = awaitState(guest) { it.round!!.token > paused.token }.round!!
            assertFalse(reset.hostCalibrated)
            assertFalse(reset.guestCalibrated)
            assertEquals(paused.ball, reset.ball)
            assertEquals(paused.remaining, reset.remaining, 0f)
            assertEquals(paused.elapsed, reset.elapsed, 0f)
            host.calibrated(paused.token); guest.calibrated(paused.token)
            guest.calibrated(reset.token)
            awaitState(host) { it.round!!.guestCalibrated }
            assertEquals(CoopPhase.CALIBRATING, host.state.value.round!!.phase)
            host.calibrated(reset.token)
            awaitState(guest) { it.round!!.phase == CoopPhase.COUNTDOWN }
            repeat(110) {
                host.input(reset.token, 0f); guest.input(reset.token, 0f); Thread.sleep(33)
            }
            awaitState(guest) { it.round!!.phase == CoopPhase.PLAYING }
            host.suspendRound(reset.token)
            val hostPaused = awaitState(guest) { it.round!!.token > reset.token }.round!!
            assertEquals(CoopPhase.CALIBRATING, hostPaused.phase)
            assertFalse(hostPaused.hostCalibrated)
            assertFalse(hostPaused.guestCalibrated)
            host.returnToRoom()
            awaitState(guest) { it.round == null }
            assertFalse(guest.state.value.hostReady)
            assertEquals(CoopStatus.CONNECTED, guest.state.value.status)
        } }
    }

    @Test fun aMissingGuestSampleClearsBothMetersBeforeTheRoundPauses() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1")
            connect(host, guest)
            host.setReady(true)
            guest.setReady(true)
            awaitState(host) { it.hostReady && it.guestReady }
            host.startGame()
            val token = awaitState(guest) { it.round != null }.round!!.token
            host.calibrated(token)
            guest.calibrated(token)
            awaitState(guest) { it.round?.phase == CoopPhase.COUNTDOWN }
            val expected = TiltInput(.45f, -.85f)
            val fresh = awaitState(guest) {
                host.input(token, expected.x)
                guest.input(token, expected.y)
                it.round?.steering == expected
            }.round!!
            assertEquals(expected.x, fresh.partnerTilt(CoopRole.GUEST)!!, 0f)
            assertEquals(expected.y, host.state.value.round!!.partnerTilt(CoopRole.HOST)!!, 0f)
            // Continue sending just the host input. The guest must see the gap before the pause watchdog.
            val stale = awaitState(guest) {
                host.input(token, expected.x)
                it.round?.phase == CoopPhase.COUNTDOWN && it.round.steering == null
            }.round!!
            assertEquals(token, stale.token)
            assertNull(host.state.value.round!!.steering)
        } }
    }

    @Test fun staleControlsPauseAndDisconnectClearsRound() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1"); connect(host, guest)
            host.setReady(true); guest.setReady(true)
            awaitState(host) { it.hostReady && it.guestReady }; host.startGame()
            val token = awaitState(guest) { it.round != null }.round!!.token
            host.calibrated(token); guest.calibrated(token)
            awaitState(guest) { it.round?.phase == CoopPhase.COUNTDOWN }
            awaitState(host) { it.round?.token != token }
            assertEquals(CoopPhase.CALIBRATING, host.state.value.round!!.phase)
            guest.leave()
            awaitState(host) { it.status == CoopStatus.WAITING }
            assertNull(host.state.value.round)
        } }
    }

    private fun awaitState(connection: CoopConnection, condition: (CoopLobbyState) -> Boolean): CoopLobbyState {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadline) {
            val state = connection.state.value
            if (condition(state)) return state
            Thread.sleep(10)
        }
        throw AssertionError("Timed out: ${connection.state.value}")
    }

    private fun connect(host: CoopConnection, guest: CoopConnection) {
        val room = awaitState(host) { it.status == CoopStatus.WAITING }
        guest.join(room.address, room.port, room.roomCode)
        awaitState(guest) { it.status == CoopStatus.CONNECTED }
        awaitState(host) { it.status == CoopStatus.CONNECTED }
    }

    @Test fun splitClueSelectionAndRoundIdSynchronize() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1")
            connect(host, guest)
            host.selectLevel(COOP_SPLIT_CLUE_INDEX)
            awaitState(guest) { it.selectedLevelIndex == COOP_SPLIT_CLUE_INDEX }
            host.setReady(true)
            guest.setReady(true)
            awaitState(host) { it.hostReady && it.guestReady }
            host.startGame()
            val guestRound = awaitState(guest) { it.round?.levelIndex == COOP_SPLIT_CLUE_INDEX }.round!!
            assertEquals(host.state.value.round!!.roundId, guestRound.roundId)
            assertEquals(COOP_SPLIT_CLUE.start, guestRound.ball)
            assertEquals(0f, guestRound.remaining, 0f)
        } }
    }

    @Test fun oneRoomCanStartEveryTeamCourseWithMatchingSnapshotsAndPrivateHints() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1")
            connect(host, guest)
            for (course in TeamCourse.entries) {
                val index = COOP_LEVELS.indexOf(course.level)
                host.selectLevel(index)
                val selected = awaitState(guest) { it.selectedLevelIndex == index && it.round == null }
                host.setReady(true)
                guest.setReady(true)
                awaitState(host) { it.hostReady && it.guestReady }
                host.startGame()
                val received = awaitState(guest) { it.round?.levelIndex == index }.round!!
                val sent = host.state.value.round!!
                assertEquals(sent, received)
                assertEquals(course.level.start, received.ball)
                val hostHint = teamHint(sent, CoopRole.HOST)
                val guestHint = teamHint(received, CoopRole.GUEST)
                assertNotNull(hostHint)
                assertNotNull(guestHint)
                if (course == TeamCourse.CROSS_TALK) assertNotEquals(hostHint, guestHint)
                host.returnToRoom()
                awaitState(guest) { it.round == null && it.selectionRevision > selected.selectionRevision }
            }
        } }
    }

    @Test fun twoPlayersSynchronizeReadyAndCanUnready() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1")
            connect(host, guest)
            host.setReady(true)
            guest.setReady(true)
            awaitState(host) { it.hostReady && it.guestReady }
            awaitState(guest) { it.hostReady && it.guestReady }
            guest.setReady(false)
            awaitState(host) { !it.guestReady }
            awaitState(guest) { !it.guestReady }
            assertTrue(guest.state.value.hostReady)
        } }
    }

    @Test fun incorrectCodeDoesNotOccupyTheRoom() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1")
            val room = awaitState(host) { it.status == CoopStatus.WAITING }
            guest.join(room.address, room.port, if (room.roomCode == "000000") "111111" else "000000")
            awaitState(guest) { it.status == CoopStatus.ERROR }
            awaitState(host) { it.status == CoopStatus.WAITING && it.message.contains("rejected") }
            connect(host, guest)
        } }
    }

    @Test fun guestLeaveClearsReadinessAndAllowsRejoin() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1")
            connect(host, guest)
            host.setReady(true)
            guest.setReady(true)
            awaitState(host) { it.hostReady && it.guestReady }
            guest.leave()
            awaitState(host) { it.status == CoopStatus.WAITING }
            assertFalse(host.state.value.hostReady)
            assertFalse(host.state.value.guestReady)
            connect(host, guest)
            assertFalse(guest.state.value.hostReady)
            assertFalse(guest.state.value.guestReady)
        } }
    }

    @Test fun thirdPlayerCannotReplaceConnectedGuest() {
        CoopConnection().use { host -> CoopConnection().use { guest -> CoopConnection().use { third ->
            host.host("127.0.0.1")
            connect(host, guest)
            val room = host.state.value
            third.join(room.address, room.port, room.roomCode)
            awaitState(third) { it.status == CoopStatus.ERROR }
            assertEquals(CoopStatus.CONNECTED, host.state.value.status)
            host.setReady(true)
            awaitState(guest) { it.hostReady }
        } } }
    }

    @Test fun closingHostNotifiesGuestAndReleasesPort() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1")
            connect(host, guest)
            val port = host.state.value.port
            host.leave()
            awaitState(guest) { it.status == CoopStatus.DISCONNECTED }
            assertEquals(CoopStatus.IDLE, host.state.value.status)
            ServerSocket().use { server ->
                server.reuseAddress = true
                server.bind(java.net.InetSocketAddress("127.0.0.1", port))
            }
        } }
    }

    @Test fun malformedHandshakeIsRejectedWithoutClosingHost() {
        CoopConnection().use { host ->
            host.host("127.0.0.1")
            val room = awaitState(host) { it.status == CoopStatus.WAITING }
            Socket(InetAddress.getLoopbackAddress(), room.port).use { socket ->
                socket.getOutputStream().write(("X".repeat(2049) + "\n").toByteArray())
                socket.getOutputStream().flush()
                awaitState(host) { it.message.contains("rejected") }
            }
            CoopConnection().use { guest -> connect(host, guest) }
        }
    }

    @Test fun invalidInputDoesNotStartNetworkSession() {
        assertFalse(validLobbyAddress("192.168.1.999"))
        assertFalse(validLobbyAddress("some-host.example"))
        assertTrue(validLobbyAddress("192.168.1.24"))
        CoopConnection().use { guest ->
            assertThrows(IllegalArgumentException::class.java) { guest.join("192.168.1.2", 0, "123456") }
            assertThrows(IllegalArgumentException::class.java) { guest.join("192.168.1.2", 1234, "wrong") }
            assertEquals(CoopStatus.IDLE, guest.state.value.status)
        }
    }
}
