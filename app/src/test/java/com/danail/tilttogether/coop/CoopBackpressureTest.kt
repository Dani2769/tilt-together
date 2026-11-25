package com.danail.tilttogether.coop

import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoopBackpressureTest {
    private class BlockedCountdownWrite {
        private val armed = AtomicBoolean(true)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)

        fun write(socket: Socket, frame: String) {
            if (frame.startsWith("ROUND ") && CoopRoundState.parse(frame).phase == CoopPhase.COUNTDOWN &&
                armed.compareAndSet(true, false)
            ) {
                entered.countDown()
                // Never strand a writer if the test fails before releasing the latch.
                check(release.await(10, TimeUnit.SECONDS))
            }
            writeCoopFrame(socket, frame)
        }
    }

    @Test fun blockedSnapshotDoesNotStopHostCountdownOrBlockLeave() {
        val blocked = BlockedCountdownWrite()
        CoopConnection(writeFrame = blocked::write, writeTimeoutMillis = 5_000).use { host ->
            CoopConnection().use { guest ->
                try {
                    val round = startRound(host, guest)
                    host.calibrated(round.token)
                    guest.calibrated(round.token)
                    assertTrue("Host never attempted the countdown snapshot", blocked.entered.await(5, TimeUnit.SECONDS))
                    val before = host.state.value.round!!.countdown
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
                    while (host.state.value.round!!.countdown >= before - 0.2f && System.nanoTime() < deadline) {
                        host.input(round.token, 0f)
                        guest.input(round.token, 0f)
                        Thread.sleep(25)
                    }
                    assertTrue("Host countdown stalled behind the blocked write",
                        host.state.value.round!!.countdown < before - 0.2f)
                    assertEquals(1L, blocked.release.count)

                    val leaving = FutureTask { host.leave() }
                    Thread(leaving, "test-coop-leave").apply { isDaemon = true }.start()
                    leaving.get(1, TimeUnit.SECONDS)
                    assertEquals(CoopStatus.IDLE, host.state.value.status)
                    assertEquals(1L, blocked.release.count)
                } finally {
                    blocked.release.countDown()
                }
            }
        }
    }

    @Test fun stalledWriteWatchdogAllowsSameGuestToRecoverOnANewSocket() {
        val blocked = BlockedCountdownWrite()
        CoopConnection(writeFrame = blocked::write, writeTimeoutMillis = 500).use { host ->
            CoopConnection().use { guest ->
                try {
                    val round = startRound(host, guest)
                    host.calibrated(round.token)
                    guest.calibrated(round.token)
                    assertTrue("Host never attempted the countdown snapshot", blocked.entered.await(5, TimeUnit.SECONDS))

                    val restored = await(guest) {
                        it.status == CoopStatus.CONNECTED && (it.round?.token ?: 0) > round.token
                    }.round!!
                    assertEquals(1L, blocked.release.count)
                    assertEquals(round.roundId, restored.roundId)
                    assertEquals(round.ball, restored.ball)
                    assertEquals(round.remaining, restored.remaining, 0f)
                    assertEquals(CoopPhase.CALIBRATING, restored.phase)
                    assertEquals(CoopPauseReason.CONNECTION_LOST, restored.pauseReason)
                    assertFalse(restored.hostCalibrated || restored.guestCalibrated)
                } finally {
                    blocked.release.countDown()
                }
            }
        }
    }

    private fun startRound(host: CoopConnection, guest: CoopConnection): CoopRoundState {
        host.host("127.0.0.1")
        val room = await(host) { it.status == CoopStatus.WAITING }
        guest.join(room.address, room.port, room.roomCode)
        await(host) { it.status == CoopStatus.CONNECTED }
        await(guest) { it.status == CoopStatus.CONNECTED }
        host.setReady(true)
        guest.setReady(true)
        await(host) { it.hostReady && it.guestReady }
        host.startGame()
        return await(guest) { it.round != null }.round!!
    }

    private fun await(connection: CoopConnection, condition: (CoopLobbyState) -> Boolean): CoopLobbyState {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < deadline) {
            val state = connection.state.value
            if (condition(state)) return state
            Thread.sleep(10)
        }
        throw AssertionError("Timed out: ${connection.state.value}")
    }
}
