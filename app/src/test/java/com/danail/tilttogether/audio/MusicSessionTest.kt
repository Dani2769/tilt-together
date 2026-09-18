package com.danail.tilttogether.audio

import com.danail.tilttogether.coop.CoopPhase

import org.junit.Assert.*
import org.junit.Test

class MusicSessionTest {
    private class Track : MusicTrack {
        var playing = false
        var volume = 0f
        var released = false
        override fun update(enabled: Boolean, volume: Float, paused: Boolean) {
            playing = enabled && !paused
            this.volume = volume
        }
        override fun release() { released = true }
    }

    @Test fun coopPauseUsesMenuTrackAndResumeReusesGameTrack() {
        val tracks = mutableMapOf<SoloMusicScene, Track>()
        var created = 0
        val session = SoloMusicSession { scene -> Track().also { tracks[scene] = it; created++ } }
        session.setForeground(true)
        session.select(coopMusicScene(CoopPhase.PLAYING), true, 0.4f)
        val game = tracks.getValue(SoloMusicScene.GAME)
        assertTrue(game.playing)
        session.select(coopMusicScene(CoopPhase.CALIBRATING), true, 0.4f)
        val menu = tracks.getValue(SoloMusicScene.MENU)
        assertTrue(menu.playing)
        assertFalse(game.playing)
        session.select(coopMusicScene(CoopPhase.CALIBRATING), true, 0.2f)
        assertEquals(0.2f, menu.volume, 0f)
        session.setForeground(false)
        assertFalse(menu.playing)
        session.setForeground(true)
        assertTrue(menu.playing)
        session.select(coopMusicScene(CoopPhase.COUNTDOWN), true, 0.2f)
        assertFalse(menu.playing)
        assertFalse(game.playing)
        session.select(coopMusicScene(CoopPhase.PLAYING), true, 0.2f)
        assertTrue(game.playing)
        assertFalse(menu.playing)
        assertEquals(2, created)
        session.select(coopMusicScene(CoopPhase.CALIBRATING), false, 0.2f)
        assertFalse(menu.playing)
        assertFalse(game.playing)
        session.close()
        assertTrue(menu.released && game.released)
    }

    @Test fun lobbyAndResultsSelectMenuMusic() {
        assertEquals(SoloMusicScene.MENU, coopMusicScene(null))
        assertEquals(SoloMusicScene.MENU, coopMusicScene(CoopPhase.WON))
        assertEquals(SoloMusicScene.MENU, coopMusicScene(CoopPhase.LOST))
    }
}
