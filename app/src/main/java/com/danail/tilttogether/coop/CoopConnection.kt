package com.danail.tilttogether.coop

import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class CoopRole { HOST, GUEST }
enum class CoopStatus { IDLE, CONNECTING, WAITING, CONNECTED, RECONNECTING, DISCONNECTED, ERROR }

data class CoopLobbyState(
    val role: CoopRole? = null,
    val status: CoopStatus = CoopStatus.IDLE,
    val address: String = "",
    val port: Int = 0,
    val roomCode: String = "",
    val hostReady: Boolean = false,
    val guestReady: Boolean = false,
    val message: String = "",
    val round: CoopRoundState? = null,
    val selectedLevelIndex: Int = 0,
    val selectionRevision: Int = 0,
    val recoverySeconds: Int = 0
)

fun validLobbyAddress(address: String): Boolean {
    val parts = address.split('.')
    return parts.size == 4 && parts.all { part ->
        part.isNotEmpty() && part.length <= 3 && part.all { it in '0'..'9' } &&
            (part.toIntOrNull() ?: -1) in 0..255
    } && parts.first().toInt() in 1..223
}

/** Two-player LAN lobby. All socket operations run off the Android UI thread. */
class CoopConnection internal constructor(private val recoveryMillis: Long = 30_000L) : Closeable {
    private val mutableState = MutableStateFlow(CoopLobbyState())
    val state = mutableState.asStateFlow()
    private val workers = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "coop-lobby").apply { isDaemon = true }
    }
    private val outgoing = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "coop-controls").apply { isDaemon = true }
    }
    @Volatile private var session: Session? = null

    private class Session {
        @Volatile var closed = false
        @Volatile var peer: Wire? = null
        var engine: CoopRoundEngine? = null
        var tokenCounter = 0
        var hostInput = 0f
        var guestInput = 0f
        var hostInputAt = 0L
        var guestInputAt = 0L
        val guestIdentity = UUID.randomUUID().toString()
        var admittedIdentity: String? = null
        var recoveryDeadline = 0L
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
            while (frame.length < 2048) {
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
                    val wire = Wire(socket)
                    val accepted = synchronized(this) {
                        if (active.closed || session !== active || active.peer != null) false
                        else { active.peer = wire; true }
                    }
                    if (!accepted) {
                        socket.close()
                        active.forget(socket)
                        continue
                    }
                    socket.soTimeout = 8_000
                    socket.tcpNoDelay = true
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
        var leftIntentionally = false
        try {
            val hello = wire.read().split(' ')
            if (hello.size != 4 || hello[0] != "TILT_LOBBY" || hello[1] != "11" || hello[2] != code ||
                !hello[3].matches(Regex("[a-f0-9-]{36}"))) {
                wire.send("ERROR CODE_OR_VERSION")
                return
            }
            val accepted = synchronized(this) {
                if (session !== active || active.closed || active.peer !== wire ||
                    (active.recoveryDeadline != 0L && (System.nanoTime() >= active.recoveryDeadline ||
                        active.admittedIdentity != hello[3]))) false
                else {
                    active.admittedIdentity = hello[3]
                    active.recoveryDeadline = 0L
                    active.hostInput = 0f; active.guestInput = 0f
                    active.hostInputAt = 0L; active.guestInputAt = 0L
                    admitted = true
                    true
                }
            }
            if (!accepted) { wire.send("ERROR RESERVED"); return }
            wire.send("WELCOME 11")
            publish(active) { it.copy(status = CoopStatus.CONNECTED, hostReady = false,
                guestReady = false, recoverySeconds = 0, message = "Second player connected.") }
            synchronized(wire) {
                sendState(active, wire)
                if (active.engine == null) wire.send("LOBBY") else sendRound(active, wire)
            }
            workers.execute {
                try {
                    var previous = System.nanoTime()
                    var heartbeat = previous
                    while (!active.closed && active.peer === wire) {
                        Thread.sleep(33)
                        val now = System.nanoTime()
                        advanceRound(active, wire, (now - previous) / 1_000_000_000f, now)
                        previous = now
                        sendRound(active, wire)
                        if (now - heartbeat >= 2_000_000_000L) {
                            wire.send("PING")
                            heartbeat = now
                        }
                    }
                } catch (_: Exception) { runCatching { wire.socket.close() } }
            }
            while (!active.closed) {
                when (val frame = wire.read()) {
                    "PONG" -> Unit
                    "LEAVE" -> { leftIntentionally = true; break }
                    else -> if (frame.startsWith("READY ")) {
                        val fields = frame.split(' ')
                        require(fields.size == 3 && fields[2] in listOf("0", "1"))
                        val revision = fields[1].toInt()
                        publish(active) { if (it.round == null && it.selectionRevision == revision) it.copy(guestReady = fields[2] == "1") else it }
                        sendState(active, wire)
                    } else receiveControl(active, wire, frame)
                }
            }
        } catch (_: Exception) {
            // Finally distinguishes a transport failure from an explicit departure.
        } finally {
            runCatching { wire.socket.close() }
            active.forget(wire.socket)
            synchronized(this) {
                if (session !== active || active.peer !== wire || active.closed) return
                active.peer = null
                if (admitted && !leftIntentionally && active.engine != null) {
                    active.engine?.suspendRound(CoopPauseReason.CONNECTION_LOST)
                    publishRound(active)
                    active.recoveryDeadline = System.nanoTime() + recoveryMillis * 1_000_000L
                    publish(active) { it.copy(status = CoopStatus.RECONNECTING, hostReady = false, guestReady = false,
                        recoverySeconds = ((recoveryMillis + 999) / 1000).toInt(),
                        message = "Connection lost—waiting for your partner. Keep this app open.") }
                    val deadline = active.recoveryDeadline
                    workers.execute { watchRecovery(active, deadline) }
                } else if (active.recoveryDeadline == 0L) {
                    active.engine = null
                    active.admittedIdentity = null
                    publish(active) { it.copy(status = CoopStatus.WAITING, hostReady = false, round = null,
                        guestReady = false, recoverySeconds = 0, message = if (admitted) "Player left. Waiting for a player."
                        else "Join attempt rejected. Check that both phones use the same room code and app version.") }
                }
            }
        }
    }

    fun join(address: String, port: Int, code: String) {
        require(validLobbyAddress(address)) { "Enter the host's IPv4 address." }
        require(port in 1..65535) { "Enter a port between 1 and 65535." }
        require(code.length == 6 && code.all { it in '0'..'9' }) { "Enter the six-digit room code." }
        val active = start(CoopLobbyState(CoopRole.GUEST, CoopStatus.CONNECTING, address, port, code))
        workers.execute {
            var recoveryUntil = 0L
            var everConnected = false
            while (!active.closed) {
                if (recoveryUntil != 0L && System.nanoTime() >= recoveryUntil) {
                    publish(active) { it.copy(status = CoopStatus.DISCONNECTED, round = null, recoverySeconds = 0,
                        message = "Reconnection timed out. Return to the lobby and join again.") }
                    break
                }
                var socket: Socket? = null
                var intentionalClose = false
                try {
                    socket = Socket()
                    active.track(socket)
                    val remainingMs = if (recoveryUntil == 0L) 5_000L else
                        ((recoveryUntil - System.nanoTime()) / 1_000_000L).coerceIn(1, 2_000)
                    socket.connect(InetSocketAddress(InetAddress.getByName(address), port), remainingMs.toInt())
                    socket.soTimeout = if (recoveryUntil == 0L) 8_000 else remainingMs.toInt()
                    socket.tcpNoDelay = true
                    val wire = Wire(socket)
                    active.peer = wire
                    wire.send("TILT_LOBBY 11 $code ${active.guestIdentity}")
                    if (wire.read() != "WELCOME 11") throw IOException("Room code, version or reserved guest mismatch")
                    var receivedRound = false
                    while (!active.closed) {
                        when (val frame = wire.read()) {
                            "CLOSE" -> { intentionalClose = true; throw IOException("Host closed room") }
                            "PING" -> wire.send("PONG")
                            "LOBBY" -> {
                                recoveryUntil = 0L
                                socket.soTimeout = 8_000
                                publish(active) { it.copy(status = CoopStatus.CONNECTED, recoverySeconds = 0,
                                    hostReady = if (it.round != null) false else it.hostReady,
                                    guestReady = if (it.round != null) false else it.guestReady, round = null) }
                            }
                            else -> {
                                if (frame.startsWith("ROUND ")) {
                                    val round = CoopRoundState.parse(frame)
                                    receivedRound = true
                                    recoveryUntil = 0L
                                    socket.soTimeout = 8_000
                                    publish(active) { it.copy(status = CoopStatus.CONNECTED, recoverySeconds = 0,
                                        round = round, selectedLevelIndex = round.levelIndex) }
                                    continue
                                }
                                val fields = frame.split(' ')
                                require(fields.size == 5 && fields[0] == "STATE" &&
                                    fields[1] in listOf("0", "1") && fields[2] in listOf("0", "1"))
                                everConnected = true
                                val selected = fields[3].toInt().also { require(it in COOP_COURSES.indices) }
                                val revision = fields[4].toInt().also { require(it >= 0) }
                                // During recovery wait for the fresh snapshot before mounting the game.
                                publish(active) { it.copy(status = if (recoveryUntil != 0L && !receivedRound)
                                    CoopStatus.RECONNECTING else CoopStatus.CONNECTED,
                                    hostReady = fields[1] == "1", guestReady = fields[2] == "1",
                                    selectedLevelIndex = selected, selectionRevision = revision,
                                    message = "Connected to the host.") }
                            }
                        }
                    }
                } catch (_: Exception) {
                    if (active.closed || session !== active) break
                    val recoverable = !intentionalClose && everConnected && state.value.round != null
                    if (!recoverable) {
                        publish(active) { it.copy(status = if (everConnected) CoopStatus.DISCONNECTED else CoopStatus.ERROR,
                            round = null, hostReady = false, guestReady = false, recoverySeconds = 0,
                            message = if (intentionalClose) "The host closed the room."
                                else "Could not connect. Check room details, app version and Wi-Fi.") }
                        break
                    }
                    if (recoveryUntil == 0L) recoveryUntil = System.nanoTime() + recoveryMillis * 1_000_000L
                    publish(active) { it.copy(status = CoopStatus.RECONNECTING, hostReady = false, guestReady = false,
                        recoverySeconds = recoverySeconds(recoveryUntil),
                        message = "Connection lost—reconnecting to your partner. Keep this app open.") }
                } finally {
                    socket?.let { runCatching { it.close() }; active.forget(it) }
                    active.peer = null
                }
                if (active.closed) break
                if (System.nanoTime() >= recoveryUntil) {
                    publish(active) { it.copy(status = CoopStatus.DISCONNECTED, round = null, recoverySeconds = 0,
                        message = "Reconnection timed out. Return to the lobby and join again.") }
                    break
                }
                // Bounded retry delay; cancellation closes this session immediately.
                repeat(4) {
                    if (!active.closed) {
                        try { Thread.sleep(250) } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            active.close()
                            return@execute
                        }
                        publish(active) { it.copy(recoverySeconds = recoverySeconds(recoveryUntil)) }
                    }
                }
            }
            active.close()
        }
    }

    private fun recoverySeconds(deadline: Long): Int =
        ((deadline - System.nanoTime()).coerceAtLeast(0L) / 1_000_000_000L + 1).toInt().coerceAtMost(30)

    private fun watchRecovery(active: Session, deadline: Long) {
        while (!active.closed) {
            synchronized(this) {
                if (session !== active || active.recoveryDeadline != deadline) return
                if (System.nanoTime() >= deadline) {
                    endRecovery(active, "Reconnection timed out. Waiting for a player.")
                    return
                }
                publish(active) { it.copy(recoverySeconds = recoverySeconds(deadline)) }
            }
            try { Thread.sleep(250) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }

    private fun endRecovery(active: Session, message: String) {
        active.recoveryDeadline = 0L
        active.engine = null
        active.admittedIdentity = null
        val pending = active.peer
        active.peer = null
        runCatching { pending?.socket?.close() }
        publish(active) { it.copy(status = CoopStatus.WAITING, round = null, hostReady = false, guestReady = false,
            recoverySeconds = 0, selectionRevision = it.selectionRevision + 1, message = message) }
    }

    fun cancelRecovery() {
        val guest = synchronized(this) {
            val active = session ?: return
            if (state.value.status != CoopStatus.RECONNECTING) return
            if (state.value.role == CoopRole.HOST) {
                endRecovery(active, "Recovery cancelled. Waiting for a player.")
                false
            } else true
        }
        if (guest) leave()
    }

    /** Simulates a transport failure in loopback tests without sending an intentional LEAVE. */
    internal fun interruptTransport() { runCatching { session?.peer?.socket?.close() } }
    @Synchronized fun setReady(ready: Boolean) {
        val active = session ?: return
        if (mutableState.value.status != CoopStatus.CONNECTED || mutableState.value.round != null) return
        val wire = active.peer ?: return
        val host = mutableState.value.role == CoopRole.HOST
        val revision = state.value.selectionRevision
        if (host) mutableState.value = mutableState.value.copy(hostReady = ready)
        outgoing.execute {
            try {
                if (host) sendState(active, wire) else wire.send("READY $revision ${if (ready) 1 else 0}")
            } catch (_: Exception) { runCatching { wire.socket.close() } }
        }
    }

    private fun sendState(active: Session, wire: Wire) = synchronized(wire) {
        if (!active.closed && active.peer === wire) {
            val snapshot = state.value
            wire.send("STATE ${if (snapshot.hostReady) 1 else 0} ${if (snapshot.guestReady) 1 else 0} ${snapshot.selectedLevelIndex} ${snapshot.selectionRevision}")
        }
    }

    @Synchronized fun startGame() {
        val s = state.value
        val active = session ?: return
        if (s.role != CoopRole.HOST || s.status != CoopStatus.CONNECTED || !s.hostReady || !s.guestReady || s.round != null) return
        beginRound(active, s.selectedLevelIndex)
    }

    @Synchronized fun selectLevel(index: Int) {
        val active = session ?: return
        val s = state.value
if (index !in COOP_COURSES.indices || s.role != CoopRole.HOST || s.round != null ||
            s.status !in listOf(CoopStatus.WAITING, CoopStatus.CONNECTED) || index == s.selectedLevelIndex) return
        publish(active) { it.copy(selectedLevelIndex = index, selectionRevision = it.selectionRevision + 1,
            hostReady = false, guestReady = false) }
        // A joining peer must receive WELCOME before any room updates.
        if (s.status != CoopStatus.CONNECTED) return
        val wire = active.peer ?: return
        outgoing.execute {
            try { sendState(active, wire) } catch (_: Exception) { runCatching { wire.socket.close() } }
        }
    }

    @Synchronized fun retryGame() = transitionRound(next = false)
    @Synchronized fun nextGame() = transitionRound(next = true)

    private fun transitionRound(next: Boolean) {
        val active = session ?: return
        val s = state.value
        val round = s.round ?: return
        if (s.role != CoopRole.HOST || s.status != CoopStatus.CONNECTED) return
        val destination = coopRoundDestination(round, next) ?: return
        beginRound(active, destination)
    }

    private fun beginRound(active: Session, index: Int) {
        active.tokenCounter++
active.engine = CoopRoundEngine(active.tokenCounter, COOP_COURSES[index], index)
        active.hostInput = 0f
        active.guestInput = 0f
        active.hostInputAt = 0L
        active.guestInputAt = 0L
        publishRound(active)
    }

    @Synchronized private fun publishRound(active: Session) {
        active.engine?.let { engine ->
            active.tokenCounter = maxOf(active.tokenCounter, engine.state.token)
            publish(active) { it.copy(round = engine.state, selectedLevelIndex = engine.state.levelIndex) }
        }
    }

    // Snapshots and lobby transitions share the wire lock, preserving their order.
    private fun sendRound(active: Session, wire: Wire) = synchronized(wire) {
        if (session === active && !active.closed && active.peer === wire) {
            state.value.round?.let { wire.send(it.frame()) }
        }
    }

    @Synchronized private fun advanceRound(active: Session, wire: Wire, dt: Float, now: Long) {
        if (session !== active || active.closed || active.peer !== wire || state.value.status != CoopStatus.CONNECTED) return
        val engine = active.engine ?: return
        if (engine.state.phase in listOf(CoopPhase.PLAYING, CoopPhase.COUNTDOWN)) {
            val reason = coopInputPauseReason(now, active.hostInputAt, active.guestInputAt)
            if (reason != null) engine.suspendRound(reason)
            // Never finish the countdown or move using stale controls. Short startup/UI
            // gaps wait here without throwing away both players' calibration.
            else if (coopInputsFresh(now, active.hostInputAt, active.guestInputAt))
                engine.tickPlayerInputs(dt, active.hostInput, active.guestInput)
        }
        publishRound(active)
    }

    @Synchronized private fun receiveControl(active: Session, wire: Wire, frame: String) {
        val p = frame.split(' ')
        require(p.size in 2..3)
        val token = p[1].toInt()
        require(p[0] in listOf("CAL", "SUSPEND", "INPUT"))
        val value = if (p[0] == "INPUT") {
            require(p.size == 3)
            p[2].toFloat().also { require(it.isFinite() && it in -1.35f..1.35f) }
        } else { require(p.size == if (p[0] == "SUSPEND") 3 else 2); 0f }
        val reason = if (p[0] == "SUSPEND") CoopPauseReason.valueOf(p[2]) else CoopPauseReason.REQUESTED
        require(reason !in listOf(CoopPauseReason.HOST_INPUT, CoopPauseReason.GUEST_INPUT))
        if (session !== active || active.closed || active.peer !== wire || state.value.status != CoopStatus.CONNECTED) return
        val engine = active.engine ?: return
        if (token != engine.state.token) return
        when (p[0]) {
            "CAL" -> { active.guestInputAt = System.nanoTime(); engine.calibrate(false, token) }
            "SUSPEND" -> engine.suspendRound(reason)
            "INPUT" -> { active.guestInput = value; active.guestInputAt = System.nanoTime() }
        }
        publishRound(active)
    }

    fun calibrated(token: Int) = control("CAL", token)
    @Synchronized fun swapControls(token: Int) {
        val active = session ?: return
        if (state.value.role != CoopRole.HOST || state.value.status != CoopStatus.CONNECTED) return
        if (active.engine?.swapControls(token) != true) return
        active.hostInput = 0f
        active.guestInput = 0f
        active.hostInputAt = 0L
        active.guestInputAt = 0L
        publishRound(active)
    }
    fun suspendRound(token: Int, reason: CoopPauseReason = CoopPauseReason.REQUESTED) = control("SUSPEND", token, reason = reason)
    fun input(token: Int, value: Float) {
        if (value.isFinite()) control("INPUT", token, value.coerceIn(-1.35f, 1.35f))
    }

    @Synchronized private fun control(command: String, token: Int, value: Float = 0f,
                                      reason: CoopPauseReason = CoopPauseReason.REQUESTED) {
        val active = session ?: return
        if (state.value.status != CoopStatus.CONNECTED || state.value.round?.token != token) return
        if (state.value.role == CoopRole.HOST) {
            val engine = active.engine ?: return
            when (command) {
                "CAL" -> { active.hostInputAt = System.nanoTime(); engine.calibrate(true, token) }
                "SUSPEND" -> engine.suspendRound(reason)
                "INPUT" -> { active.hostInput = value; active.hostInputAt = System.nanoTime() }
            }
            publishRound(active)
        } else {
            val wire = active.peer ?: return
            outgoing.execute {
                try { wire.send("$command $token" + when (command) {
                    "INPUT" -> " $value"
                    "SUSPEND" -> " ${reason.name}"
                    else -> ""
                }) }
                catch (_: Exception) { runCatching { wire.socket.close() } }
            }
        }
    }

    fun returnToRoom() {
        val active = synchronized(this) { session } ?: return
        val wire = active.peer ?: return
        workers.execute {
            try {
                synchronized(wire) {
                    synchronized(this) {
                        if (session !== active || state.value.role != CoopRole.HOST) return@execute
                        active.engine = null
                        publish(active) { it.copy(round = null, hostReady = false, guestReady = false, selectionRevision = it.selectionRevision + 1) }
                    }
                    wire.send("LOBBY")
                    sendState(active, wire)
                }
            } catch (_: Exception) { runCatching { wire.socket.close() } }
        }
    }

    fun leave() {
        val departing = synchronized(this) {
            val active = session
            val message = if (state.value.role == CoopRole.HOST) "CLOSE" else "LEAVE"
            session = null
            mutableState.value = CoopLobbyState()
            active to message
        }
        // Do not hold the connection lock while acquiring the socket's write lock.
        // This also prevents an old session's callbacks from changing a new room.
        runCatching { departing.first?.peer?.send(departing.second) }
        departing.first?.close()
    }

    override fun close() { leave(); workers.shutdownNow(); outgoing.shutdownNow() }
}
