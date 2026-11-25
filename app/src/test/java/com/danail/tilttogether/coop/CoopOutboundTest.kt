package com.danail.tilttogether.coop

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

class CoopOutboundTest {
    private class Harness(
        val send: (String) -> Unit = {},
    ) {
        var now = 0L
        var closes = 0
        val scheduled = ArrayDeque<Runnable>()
        val sent = mutableListOf<String>()
        val outbound = CoopOutbound(
            schedule = { scheduled.addLast(it) },
            send = { send(it); sent += it },
            onFailure = { closes++ },
            nowNanos = { now },
        )

        fun drain() = scheduled.removeFirst().run()
    }

    @Test fun newestUpdateReplacesOlderUpdatesWithOneScheduledDrain() {
        val h = Harness()
        repeat(1000) { h.outbound.latest("INPUT 1 $it") }
        assertEquals(1, h.scheduled.size)
        h.drain()
        assertEquals(listOf("INPUT 1 999"), h.sent)
        assertTrue(h.scheduled.isEmpty())

        h.outbound.latest("INPUT 1 0")
        h.drain()
        assertEquals(listOf("INPUT 1 999", "INPUT 1 0"), h.sent)
    }

    @Test fun staleUpdateExpiresBeforeSendButControlDoesNot() {
        val h = Harness()
        h.outbound.enqueue("CAL 1")
        h.outbound.latest("INPUT 1 1", maxAgeNanos = 10L)
        h.now = 11L
        h.drain()
        assertEquals(listOf("CAL 1"), h.sent)
    }

    @Test fun controlsStayInOrderAndSupersedePendingUpdates() {
        val h = Harness()
        h.outbound.enqueue("STATE A")
        h.outbound.latest("ROUND 1")
        h.outbound.enqueue("LOBBY")
        h.outbound.enqueue("STATE B")
        h.outbound.latest("ROUND 2")
        h.drain()
        assertEquals(listOf("STATE A", "LOBBY", "STATE B", "ROUND 2"), h.sent)
    }

    @Test fun producersAndWatchdogCanProceedWhileWriteIsBlocked() {
        val sending = CountDownLatch(1)
        val release = CountDownLatch(1)
        val offered = CountDownLatch(1)
        val h = Harness {
            if (it == "first") {
                sending.countDown()
                check(release.await(3, TimeUnit.SECONDS))
            }
        }
        h.outbound.latest("first")
        val writer = Thread(h::drain).apply { isDaemon = true; start() }
        try {
            assertTrue(sending.await(1, TimeUnit.SECONDS))
            val producer = Thread {
                check(h.outbound.writeStalled(now = 11L, timeoutNanos = 10L))
                h.outbound.latest("second")
                h.outbound.latest("third")
                offered.countDown()
            }.apply { isDaemon = true; start() }
            assertTrue(offered.await(1, TimeUnit.SECONDS))
            producer.join(1000)
        } finally {
            release.countDown()
            writer.join(1000)
        }
        assertFalse(writer.isAlive)
        assertEquals(listOf("first", "third"), h.sent)
        assertFalse(h.outbound.writeStalled(now = 11L, timeoutNanos = 10L))
    }

    @Test fun finishPrioritizesTerminalMessageAndStopsSubsequentWrites() {
        val h = Harness()
        h.outbound.enqueue("READY 1 1")
        h.outbound.latest("INPUT 1 1")
        h.outbound.finish("LEAVE")
        h.outbound.enqueue("CAL 1")
        h.outbound.latest("INPUT 1 0")
        assertEquals(0, h.closes)
        h.drain()
        assertEquals(listOf("LEAVE"), h.sent)
        assertEquals(1, h.closes)
        assertTrue(h.scheduled.isEmpty())
    }

    @Test fun stopClearsPendingFramesWithoutSendingOrClosingTwice() {
        val h = Harness()
        h.outbound.enqueue("CAL 1")
        h.outbound.latest("INPUT 1 1")
        h.outbound.stop()
        h.outbound.finish("LEAVE")
        h.drain()
        assertTrue(h.sent.isEmpty())
        assertEquals(0, h.closes)
    }

    @Test fun sendAndScheduleFailuresNotifyOwnerOnce() {
        val h = Harness { throw IOException("connection closed") }
        h.outbound.enqueue("READY 1 1")
        h.drain()
        h.outbound.latest("INPUT 1 1")
        assertEquals(1, h.closes)
        assertTrue(h.scheduled.isEmpty())

        var closes = 0
        val rejected = CoopOutbound(
            schedule = { throw RejectedExecutionException("closed") },
            send = { fail("Must not send after rejection") },
            onFailure = { closes++ },
        )
        rejected.enqueue("READY 1 1")
        rejected.latest("INPUT 1 1")
        assertEquals(1, closes)
    }

    @Test fun controlQueueCannotGrowWithoutBound() {
        val h = Harness()
        repeat(1000) { h.outbound.enqueue("PONG") }
        assertEquals(1, h.closes)
        assertEquals(1, h.scheduled.size)
        h.drain()
        assertTrue(h.sent.isEmpty())
    }
}
