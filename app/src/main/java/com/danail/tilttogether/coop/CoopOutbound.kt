package com.danail.tilttogether.coop

/**
 * Serializes a peer's writes without making producers wait on the socket.
 * Controls keep their order. Real-time updates are replaceable and may expire
 * before writing. A control is a barrier: it supersedes any queued update.
 */
internal class CoopOutbound(
    private val schedule: (Runnable) -> Unit,
    private val send: (String) -> Unit,
    private val onFailure: () -> Unit,
    private val nowNanos: () -> Long = System::nanoTime,
) {
    private data class Frame(
        val text: String,
        val queuedAt: Long = 0L,
        val maxAgeNanos: Long = Long.MAX_VALUE,
        val terminal: Boolean = false,
    )

    private enum class Dispatch { NOTHING, START, CLOSE }

    private val lock = Any()
    private val controls = ArrayDeque<Frame>()
    private var update: Frame? = null
    private var running = false
    private var finishing = false
    private var stopped = false
    private var writeStartedAt: Long? = null

    fun enqueue(frame: String) = offer(Frame(frame), control = true)

    fun latest(frame: String, maxAgeNanos: Long = Long.MAX_VALUE) =
        offer(Frame(frame, nowNanos(), maxAgeNanos), control = false)

    /** Finish is best effort. The owner can close the socket at its deadline. */
    fun finish(frame: String) = offer(Frame(frame, terminal = true), control = true)

    /** Discard pending writes. To abort an in-flight write, also close the socket. */
    fun stop() = synchronized(lock) { stopLocked() }

    fun writeStalled(now: Long, timeoutNanos: Long): Boolean = synchronized(lock) {
        writeStartedAt?.let { now - it >= timeoutNanos } ?: false
    }

    private fun offer(frame: Frame, control: Boolean) {
        val dispatch = synchronized(lock) {
            if (stopped || finishing) return
            if (control) {
                update = null
                if (frame.terminal) {
                    finishing = true
                    controls.clear()
                }
                if (controls.size >= MAX_PENDING_CONTROLS) {
                    stopLocked()
                    return@synchronized Dispatch.CLOSE
                }
                controls.addLast(frame)
            } else {
                update = frame
            }
            if (running) Dispatch.NOTHING else {
                running = true
                Dispatch.START
            }
        }
        when (dispatch) {
            Dispatch.START -> {
                try {
                    schedule(Runnable(::drain))
                } catch (_: Exception) {
                    fail()
                }
            }
            Dispatch.CLOSE -> onFailure()
            Dispatch.NOTHING -> Unit
        }
    }

    private fun drain() {
        while (true) {
            val frame = synchronized(lock) {
                if (stopped) return
                val now = nowNanos()
                val next = controls.removeFirstOrNull() ?: update.also { update = null }
                    ?.takeIf { now - it.queuedAt < it.maxAgeNanos }
                if (next == null) {
                    running = false
                    return
                }
                writeStartedAt = now
                next
            }
            // Socket I/O must stay outside the lock so offers, stop, and the
            // watchdog can proceed even if this peer stops accepting writes.
            val failed = try {
                send(frame.text)
                false
            } catch (_: Exception) {
                true
            } finally {
                synchronized(lock) { writeStartedAt = null }
            }
            if (failed || frame.terminal) {
                fail()
                return
            }
        }
    }

    private fun fail() {
        val notifyOwner = synchronized(lock) {
            if (stopped) false else {
                stopLocked()
                true
            }
        }
        if (notifyOwner) onFailure()
    }

    private fun stopLocked() {
        stopped = true
        running = false
        controls.clear()
        update = null
    }

    private companion object {
        const val MAX_PENDING_CONTROLS = 32
    }
}
