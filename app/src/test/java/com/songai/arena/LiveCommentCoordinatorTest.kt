package com.songai.arena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class LiveCommentCoordinatorTest {
    @Test
    fun firstExactCorrectCommentEmitsWinnerOnce() {
        val winners = mutableListOf<LiveWinner>()
        val coordinator = LiveCommentCoordinator(winners::add)
        coordinator.startQuestion("İstanbul")

        assertFalse(coordinator.onComment(LiveCommentEvent("user1", "İstan")))
        assertTrue(coordinator.onComment(LiveCommentEvent("@user2", "İSTANBUL!")))
        assertFalse(coordinator.onComment(LiveCommentEvent("user3", "İstanbul")))

        assertEquals(1, winners.size)
        assertEquals("user2", winners.single().username)
        assertEquals("İstanbul", winners.single().answer)
    }

    @Test
    fun nextQuestionResetsWinnerSelection() {
        val winners = mutableListOf<LiveWinner>()
        val coordinator = LiveCommentCoordinator(winners::add)
        coordinator.startQuestion("Ankara")
        assertTrue(coordinator.onComment(LiveCommentEvent("first", "Ankara")))

        coordinator.startQuestion("İzmir")
        assertTrue(coordinator.onComment(LiveCommentEvent("second", "İzmir")))
        assertEquals(listOf("first", "second"), winners.map { it.username })
    }

    @Test
    fun stoppedOrBlankQuestionDoesNotAcceptComments() {
        val winners = mutableListOf<LiveWinner>()
        val coordinator = LiveCommentCoordinator(winners::add)
        coordinator.startQuestion("Bursa")
        coordinator.stopQuestion()

        assertFalse(coordinator.onComment(LiveCommentEvent("user", "Bursa")))
        coordinator.startQuestion(" ")
        assertFalse(coordinator.onComment(LiveCommentEvent("user", "Bursa")))
        assertTrue(winners.isEmpty())
    }

    @Test
    fun concurrentCorrectCommentsStillEmitOnlyOneWinner() {
        val emitted = AtomicInteger(0)
        val coordinator = LiveCommentCoordinator { emitted.incrementAndGet() }
        coordinator.startQuestion("İzmir")
        val ready = CountDownLatch(20)
        val start = CountDownLatch(1)
        val workers = (1..20).map { index ->
            Thread {
                ready.countDown()
                start.await()
                coordinator.onComment(LiveCommentEvent("user$index", "İzmir"))
            }
        }
        workers.forEach { it.start() }
        ready.await()
        start.countDown()
        workers.forEach { it.join() }

        assertEquals(1, emitted.get())
    }

    @Test
    fun connectionStateIsTrackedIndependentlyFromQuestionState() {
        val coordinator = LiveCommentCoordinator {}
        coordinator.setConnectionState(LiveConnectionState.CONNECTING)
        assertEquals(LiveConnectionState.CONNECTING, coordinator.connectionState())
        coordinator.setConnectionState(LiveConnectionState.CONNECTED)
        assertEquals(LiveConnectionState.CONNECTED, coordinator.connectionState())
    }
}
