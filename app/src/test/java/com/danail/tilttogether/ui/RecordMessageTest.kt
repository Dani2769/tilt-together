package com.danail.tilttogether.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RecordMessageTest {
    @Test fun firstWinsAndTiesAreNotScoreImprovements() {
        assertEquals("First clear!", recordMessage(950, -1, team = false))
        assertEquals("First team record on this device!", recordMessage(950, -1, team = true))
        assertEquals("Matched your personal best!", recordMessage(950, 950, team = false))
        assertEquals("Team best on this device   960 pts", recordMessage(950, 960, team = true))
    }

    @Test fun replayShowsOnlyThePointsGainedOverThePreviousBest() {
        assertEquals("New personal best!   +40 pts", recordMessage(950, 910, team = false))
        assertEquals("New team best!   +10 pts", recordMessage(960, 950, team = true))
    }
}
