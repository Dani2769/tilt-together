package com.danail.tilttogether.coop

import org.junit.Assert.*
import org.junit.Test

class CoopResultsTest {
    private val won = CoopRoundState(1, phase = CoopPhase.WON, levelIndex = 0, elapsed = 20f, remaining = 70f)

    @Test fun scoreRewardsTimeAndHealthAndPenalizesCollisions() {
        val result = calculateCoopResult(won)!!
        assertEquals(9500, result.score)
        assertEquals(3, result.stars)
        assertEquals(20, result.elapsedSeconds)
        assertEquals(result.score - 500, calculateCoopResult(won.copy(health = 2))!!.score)
        assertEquals(result.score - 25, calculateCoopResult(won.copy(hits = 1))!!.score)
        assertEquals(result.score - 100, calculateCoopResult(won.copy(remaining = 69f, elapsed = 21f))!!.score)
        assertEquals(0, calculateCoopResult(won.copy(hits = Int.MAX_VALUE))!!.score)
    }

    @Test fun starsRequireSpeedHealthAndAccuracy() {
        assertEquals(3, calculateCoopResult(won.copy(elapsed = 58f, hits = 5))!!.stars)
        assertEquals(2, calculateCoopResult(won.copy(elapsed = 59f))!!.stars)
        assertEquals(2, calculateCoopResult(won.copy(health = 2, hits = 15))!!.stars)
        assertEquals(1, calculateCoopResult(won.copy(health = 1))!!.stars)
        assertEquals(1, calculateCoopResult(won.copy(hits = 16))!!.stars)
        assertEquals(1, calculateCoopResult(won.copy(elapsed = 77f))!!.stars)
    }

    @Test fun onlyCampaignWinsAreScored() {
        assertNull(calculateCoopResult(won.copy(phase = CoopPhase.LOST)))
        assertNull(calculateCoopResult(won.copy(phase = CoopPhase.PLAYING)))
        assertNull(calculateCoopResult(won.copy(levelIndex = COOP_PRACTICE_INDEX)))
    }

    @Test fun recordsKeepIndependentBestsAndRepeatedSavesAreIdempotent() {
        val first = CoopResult(9000, 3, 25, 3, 4)
        val record = updateCoopRecord(null, first)
        assertEquals(record, updateCoopRecord(record, first))
        val updated = updateCoopRecord(record, CoopResult(8000, 2, 20, 2, 2))
        assertEquals(CoopRecord(9000, 3, 20, 2), updated)
        assertEquals(updated, updateCoopRecord(updated, CoopResult(100, 1, 80, 1, 40)))
    }

    @Test fun resultSurvivesWireAndInvalidResultsAreRejected() {
        val scored = won.copy(result = calculateCoopResult(won))
        assertEquals(scored, CoopRoundState.parse(scored.frame()))
        assertThrows(IllegalArgumentException::class.java) { CoopResult.decode("0:4:1:3:0") }
        assertThrows(IllegalArgumentException::class.java) {
            CoopRoundState.parse(scored.copy(phase = CoopPhase.PLAYING).frame())
        }
        assertThrows(IllegalArgumentException::class.java) {
            CoopRoundState.parse(scored.copy(result = scored.result!!.copy(health = 1)).frame())
        }
    }
}
