package com.danail.tilttogether.coop

import org.junit.Assert.*
import org.junit.Test
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class CoopRecoveryTest {
    @Test fun losingFirstSnapshotAfterReadyRecoversTheStartedRound() {
        val drop = AtomicBoolean(true)
        CoopConnection(writeFrame = { socket, frame ->
            if (frame.startsWith("ROUND ") && drop.compareAndSet(true, false)) socket.close()
            else writeCoopFrame(socket, frame)
        }).use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1")
            val room = await(host) { it.status == CoopStatus.WAITING }
            guest.join(room.address, room.port, room.roomCode)
            await(guest) { it.status == CoopStatus.CONNECTED }
            host.setReady(true)
            guest.setReady(true)
            await(guest) { it.hostReady && it.guestReady }
            host.startGame()
            val started = host.state.value.round!!
            val restored = await(guest) {
                it.status == CoopStatus.CONNECTED && it.round?.pauseReason == CoopPauseReason.CONNECTION_LOST
            }.round!!
            assertEquals(started.roundId, restored.roundId)
            assertEquals(started.ball, restored.ball)
            assertEquals(CoopPhase.CALIBRATING, restored.phase)
            assertFalse(restored.hostCalibrated || restored.guestCalibrated)
        } }
    }

    @Test fun guestStopsSteeringWhenOnlyTheBoardStreamStalls() {
        // Keep the socket, heartbeat and guest-to-host direction alive. Only the
        // countdown is hidden from the guest, so it must never reach gameplay.
        CoopConnection(writeFrame = { socket, frame ->
            if (!frame.startsWith("ROUND ") || CoopRoundState.parse(frame).phase != CoopPhase.COUNTDOWN)
                writeCoopFrame(socket, frame)
        }).use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1")
            connect(host, guest)
            val start = guest.state.value.round!!
            host.calibrated(start.token)
            guest.calibrated(start.token)
            await(host) { it.round?.phase == CoopPhase.COUNTDOWN }
            val deadline = System.nanoTime() + 5_000_000_000L
            while (host.state.value.round!!.phase == CoopPhase.COUNTDOWN && System.nanoTime() < deadline) {
                host.input(start.token, 0f)
                guest.input(start.token, 1f)
                Thread.sleep(25)
            }
            assertEquals(CoopPauseReason.GUEST_INPUT, host.state.value.round!!.pauseReason)
            val paused = await(guest) { it.round?.pauseReason == CoopPauseReason.GUEST_INPUT }.round!!
            assertEquals(start.ball, paused.ball)
            assertEquals(0f, paused.elapsed, 0f)
            assertEquals(start.remaining, paused.remaining, 0f)
        } }
    }

    private fun await(c: CoopConnection, predicate: (CoopLobbyState) -> Boolean): CoopLobbyState {
        val until = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < until) {
            if (predicate(c.state.value)) return c.state.value
            Thread.sleep(10)
        }
        error("Timed out: ${c.state.value}")
    }
    private fun connect(host: CoopConnection, guest: CoopConnection) {
        val room = await(host) { it.status == CoopStatus.WAITING }
        guest.join(room.address, room.port, room.roomCode)
        await(guest) { it.status == CoopStatus.CONNECTED }
        await(host) { it.status == CoopStatus.CONNECTED }
        host.setReady(true); guest.setReady(true)
        await(host) { it.hostReady && it.guestReady }; host.startGame()
        await(guest) { it.round != null }
    }

    @Test fun repeatedTransportLossPreservesRoundAndRequiresBothCalibrations() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1"); connect(host, guest)
            var token = host.state.value.round!!.token
            repeat(2) {
                host.calibrated(token); guest.calibrated(token)
                repeat(110) { host.input(token, 0.1f); guest.input(token, 0f); Thread.sleep(33) }
                host.suspendRound(token)
                val before = await(guest) { it.round!!.token > token }.round!!
                guest.interruptTransport()
                val frozen = await(host) { it.status == CoopStatus.RECONNECTING }.round!!
                assertEquals(before.ball, frozen.ball)
                assertEquals(before.remaining, frozen.remaining, 0f)
                assertEquals(before.health, frozen.health)
                assertEquals(before.collectedIds, frozen.collectedIds)
                assertEquals(before.activeCheckpointId, frozen.activeCheckpointId)
                assertEquals(before.gateOpen, frozen.gateOpen)
                assertEquals(before.roundId, frozen.roundId)
                Thread.sleep(150)
                assertEquals(frozen, host.state.value.round)
                val restored = await(guest) { it.status == CoopStatus.CONNECTED && it.round!!.token > before.token }.round!!
                assertEquals(CoopPhase.CALIBRATING, restored.phase)
                assertFalse(restored.hostCalibrated || restored.guestCalibrated)
                assertEquals(CoopPauseReason.CONNECTION_LOST, restored.pauseReason)
                guest.calibrated(before.token)
                assertFalse(host.state.value.round!!.guestCalibrated)
                token = restored.token
            }
        } }
    }

    private fun rawRound(host: CoopConnection): Socket {
        host.host("127.0.0.1")
        val room = await(host) { it.status == CoopStatus.WAITING }
        val socket = Socket(room.address, room.port).apply { soTimeout = 2000 }
        val writer = socket.getOutputStream().bufferedWriter()
        writer.write("TILT_LOBBY $COOP_PROTOCOL_VERSION ${room.roomCode} ${UUID.randomUUID()}\n"); writer.flush()
        assertEquals("WELCOME $COOP_PROTOCOL_VERSION", socket.getInputStream().bufferedReader().readLine())
        await(host) { it.status == CoopStatus.CONNECTED }
        host.setReady(true)
        writer.write("READY ${host.state.value.selectionRevision} 1\n"); writer.flush()
        await(host) { it.guestReady }; host.startGame()
        await(host) { it.round != null }
        return socket
    }

    @Test fun reservedGuestCannotBeReplacedAndTimeoutReleasesRoom() {
        CoopConnection(1800).use { host ->
            rawRound(host).close()
            val lost = await(host) { it.status == CoopStatus.RECONNECTING }
            CoopConnection().use { stranger ->
                stranger.join(lost.address, lost.port, lost.roomCode)
                await(stranger) { it.status == CoopStatus.ERROR }
                assertEquals(lost.round, host.state.value.round)
                assertEquals(CoopStatus.RECONNECTING, host.state.value.status)
            }
            await(host) { it.status == CoopStatus.WAITING && it.round == null }
            CoopConnection().use { replacement -> connect(host, replacement) }
        }
    }

    @Test fun hostCanCancelRecoveryWithoutClosingRoom() {
        CoopConnection().use { host ->
            rawRound(host).close()
            val lost = await(host) { it.status == CoopStatus.RECONNECTING }
            host.cancelRecovery()
            assertEquals(CoopStatus.WAITING, host.state.value.status)
            assertNull(host.state.value.round)
            assertEquals(lost.port, host.state.value.port)
            CoopConnection().use { replacement -> connect(host, replacement) }
        }
    }

    @Test fun guestCanCancelRetryAndDoesNotRejoinLater() {
        CoopConnection().use { host -> CoopConnection().use { guest ->
            host.host("127.0.0.1"); connect(host, guest)
            guest.interruptTransport()
            await(guest) { it.status == CoopStatus.RECONNECTING }
            guest.cancelRecovery()
            assertEquals(CoopStatus.IDLE, guest.state.value.status)
            Thread.sleep(1200)
            assertEquals(CoopStatus.IDLE, guest.state.value.status)
            assertEquals(CoopStatus.RECONNECTING, host.state.value.status)
        } }
    }

    @Test fun missingHostEventuallyEndsGuestRetry() {
        CoopConnection().use { host -> CoopConnection(600).use { guest ->
            host.host("127.0.0.1"); connect(host, guest)
            guest.interruptTransport()
            await(host) { it.status == CoopStatus.RECONNECTING }
            host.leave()
            val ended = await(guest) { it.status == CoopStatus.DISCONNECTED }
            assertNull(ended.round)
            assertTrue(ended.message.contains("timed out"))
        } }
    }
}
