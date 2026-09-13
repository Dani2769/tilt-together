package com.danail.tilttogether

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import org.junit.Assert.*
import org.junit.Test

class CoopConnectionTest {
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
                socket.getOutputStream().write(("X".repeat(513) + "\n").toByteArray())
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
