package com.danail.tilttogether

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import org.junit.Assert.*
import org.junit.Test

class CoopConnectionTest {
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
                socket.getOutputStream().write(("X".repeat(129) + "\n").toByteArray())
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
