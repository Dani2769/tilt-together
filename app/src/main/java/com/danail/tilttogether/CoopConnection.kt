package com.danail.tilttogether

import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class CoopRole { HOST, GUEST }
enum class CoopStatus { IDLE, CONNECTING, WAITING, CONNECTED, DISCONNECTED, ERROR }

data class CoopLobbyState(
    val role: CoopRole? = null,
    val status: CoopStatus = CoopStatus.IDLE,
    val address: String = "",
    val port: Int = 0,
    val roomCode: String = "",
    val hostReady: Boolean = false,
    val guestReady: Boolean = false,
    val message: String = ""
)

fun validLobbyAddress(address: String): Boolean {
    val parts = address.split('.')
    return parts.size == 4 && parts.all { part ->
        part.isNotEmpty() && part.length <= 3 && part.all { it in '0'..'9' } &&
            (part.toIntOrNull() ?: -1) in 0..255
    } && parts.first().toInt() in 1..223
}

/** Two-player LAN lobby. All socket operations run off the Android UI thread. */
class CoopConnection : Closeable {
    private val mutableState = MutableStateFlow(CoopLobbyState())
    val state = mutableState.asStateFlow()
    private val workers = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "coop-lobby").apply { isDaemon = true }
    }
    private var session: Session? = null

    private class Session {
        @Volatile var closed = false
        @Volatile var peer: Wire? = null
        private val resources = mutableSetOf<Closeable>()
        @Synchronized fun track(resource: Closeable) {
            if (closed) { resource.close(); throw IOException("Lobby closed") }
            resources += resource
        }
        @Synchronized fun forget(resource: Closeable) { resources -= resource }
        @Synchronized fun close() {
            closed = true
            resources.forEach { runCatching { it.close() } }
            resources.clear()
        }
    }

    private class Wire(val socket: Socket) {
        private val input = socket.getInputStream()
        private val output = socket.getOutputStream()
        @Synchronized fun send(frame: String) {
            output.write((frame + "\n").toByteArray(Charsets.US_ASCII))
            output.flush()
        }
        fun read(): String {
            val frame = StringBuilder()
            while (frame.length < 128) {
                val byte = input.read()
                if (byte == -1) throw IOException("Peer disconnected")
                if (byte == 10) return frame.toString()
                if (byte !in 32..126) throw IOException("Invalid lobby message")
                frame.append(byte.toChar())
            }
            throw IOException("Lobby message too long")
        }
    }

    @Synchronized private fun start(initial: CoopLobbyState): Session {
        session?.close()
        return Session().also { session = it; mutableState.value = initial }
    }

    @Synchronized private fun publish(active: Session, change: (CoopLobbyState) -> CoopLobbyState) {
        if (session === active && !active.closed) mutableState.value = change(mutableState.value)
    }

    fun host(address: String) {
        require(validLobbyAddress(address)) { "Select a valid local IPv4 address." }
        val code = "%06d".format(java.util.Locale.ROOT, SecureRandom().nextInt(1_000_000))
        val active = start(CoopLobbyState(CoopRole.HOST, CoopStatus.CONNECTING, address, roomCode = code))
        workers.execute {
            try {
                val server = ServerSocket()
                active.track(server)
                server.reuseAddress = true
                server.bind(InetSocketAddress(InetAddress.getByName(address), 0))
                publish(active) { it.copy(status = CoopStatus.WAITING, port = server.localPort,
                    message = "Waiting for the second player.") }
                while (!active.closed) {
                    val socket = server.accept()
                    active.track(socket)
                    // Limit to one guest, including an in-progress handshake.
                    if (active.peer != null) {
                        socket.close()
                        active.forget(socket)
                        continue
                    }
                    socket.soTimeout = 8_000
                    socket.tcpNoDelay = true
                    val wire = Wire(socket)
                    active.peer = wire
                    workers.execute { hostPeer(active, wire, code) }
                }
            } catch (_: Exception) {
                publish(active) { it.copy(status = CoopStatus.ERROR,
                    message = "Could not host. Check Wi-Fi and local-network permission, then try again.") }
                active.close()
            }
        }
    }

    private fun hostPeer(active: Session, wire: Wire, code: String) {
        var admitted = false
        try {
            if (wire.read() != "TILT_LOBBY 1 $code") {
                wire.send("ERROR CODE_OR_VERSION")
                return
            }
            wire.send("WELCOME 1")
            admitted = true
            publish(active) { it.copy(status = CoopStatus.CONNECTED, hostReady = false,
                guestReady = false, message = "Second player connected.") }
            sendState(active, wire)
            workers.execute {
                try {
                    while (!active.closed && active.peer === wire) {
                        Thread.sleep(2_000)
                        if (active.peer === wire && !active.closed) wire.send("PING")
                    }
                } catch (_: Exception) { runCatching { wire.socket.close() } }
            }
            while (!active.closed) {
                when (val frame = wire.read()) {
                    "PONG" -> Unit
                    "READY 0", "READY 1" -> {
                        publish(active) { it.copy(guestReady = frame == "READY 1") }
                        sendState(active, wire)
                    }
                    else -> throw IOException("Invalid guest message")
                }
            }
        } catch (_: Exception) {
            // Returning to WAITING allows a replacement guest to join the same room.
        } finally {
            runCatching { wire.socket.close() }
            active.forget(wire.socket)
            publish(active) { it.copy(status = CoopStatus.WAITING, hostReady = false,
                guestReady = false, message = if (admitted) "Player left or connection was lost. Waiting for a player."
                else "Join attempt rejected. Check that both phones use the same room code and app version.") }
            active.peer = null
        }
    }

    fun join(address: String, port: Int, code: String) {
        require(validLobbyAddress(address)) { "Enter the host's IPv4 address." }
        require(port in 1..65535) { "Enter a port between 1 and 65535." }
        require(code.length == 6 && code.all { it in '0'..'9' }) { "Enter the six-digit room code." }
        val active = start(CoopLobbyState(CoopRole.GUEST, CoopStatus.CONNECTING, address, port, code))
        workers.execute {
            var connected = false
            var failure = "Could not connect. Check the address, port, and Wi-Fi. The room may already be full."
            try {
                val socket = Socket()
                active.track(socket)
                socket.connect(InetSocketAddress(InetAddress.getByName(address), port), 5_000)
                socket.soTimeout = 8_000
                socket.tcpNoDelay = true
                val wire = Wire(socket)
                active.peer = wire
                wire.send("TILT_LOBBY 1 $code")
                val response = wire.read()
                if (response != "WELCOME 1") {
                    failure = "Room code or app version does not match. Check the host's details."
                    throw IOException("Handshake rejected")
                }
                while (!active.closed) {
                    when (val frame = wire.read()) {
                        "PING" -> wire.send("PONG")
                        else -> {
                            val fields = frame.split(' ')
                            if (fields.size != 3 || fields[0] != "STATE" ||
                                fields[1] !in listOf("0", "1") || fields[2] !in listOf("0", "1")) {
                                throw IOException("Invalid host message")
                            }
                            connected = true
                            publish(active) { it.copy(status = CoopStatus.CONNECTED,
                                hostReady = fields[1] == "1", guestReady = fields[2] == "1",
                                message = "Connected to the host.") }
                        }
                    }
                }
            } catch (_: Exception) {
                publish(active) { it.copy(status = if (connected) CoopStatus.DISCONNECTED else CoopStatus.ERROR,
                    hostReady = false, guestReady = false,
                    message = if (connected) "Host left or connection was lost. Rejoin when the host is available." else failure) }
            } finally { active.close() }
        }
    }

    @Synchronized fun setReady(ready: Boolean) {
        val active = session ?: return
        if (mutableState.value.status != CoopStatus.CONNECTED) return
        val wire = active.peer ?: return
        val host = mutableState.value.role == CoopRole.HOST
        if (host) mutableState.value = mutableState.value.copy(hostReady = ready)
        workers.execute {
            try {
                if (host) sendState(active, wire) else wire.send("READY ${if (ready) 1 else 0}")
            } catch (_: Exception) { runCatching { wire.socket.close() } }
        }
    }

    private fun sendState(active: Session, wire: Wire) = synchronized(wire) {
        if (!active.closed && active.peer === wire) {
            val snapshot = state.value
            wire.send("STATE ${if (snapshot.hostReady) 1 else 0} ${if (snapshot.guestReady) 1 else 0}")
        }
    }

    @Synchronized fun leave() {
        session?.close()
        session = null
        mutableState.value = CoopLobbyState()
    }

    override fun close() { leave(); workers.shutdownNow() }
}
