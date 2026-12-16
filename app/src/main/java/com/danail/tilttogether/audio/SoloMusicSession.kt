package com.danail.tilttogether.audio

import com.danail.tilttogether.coop.CoopPhase

enum class SoloMusicScene { MENU, GAME }

/** Shared music scenes for co-op; keep countdown beats clear of background music. */
internal fun coopMusicScene(phase: CoopPhase?): SoloMusicScene? = when (phase) {
    CoopPhase.PLAYING -> SoloMusicScene.GAME
    CoopPhase.COUNTDOWN -> null
    else -> SoloMusicScene.MENU
}

interface MusicTrack {
    fun update(enabled: Boolean, volume: Float, paused: Boolean)
    fun release()
}

/** Retains each track when switching screens; pause/start preserves the playback position. */
internal class SoloMusicSession(private val create: (SoloMusicScene) -> MusicTrack) {
    private val tracks = mutableMapOf<SoloMusicScene, MusicTrack>()
    private var scene: SoloMusicScene? = null
    private var enabled = true
    private var volume = 0.45f
    private var foreground = false

    fun select(scene: SoloMusicScene?, enabled: Boolean, volume: Float) {
        // Compose can reselect the scene at every physics update. Only touch MediaPlayer on changes.
        if (scene == this.scene && enabled == this.enabled && volume == this.volume) return
        this.scene = scene
        this.enabled = enabled
        this.volume = volume
        applyPlayback()
    }

    fun setForeground(value: Boolean) { foreground = value; applyPlayback() }

    private fun applyPlayback() {
        val selected = scene
        // Silence the previous track before starting another; never overlap menu/game music.
        tracks.filterKeys { it != selected }.values.forEach { it.update(false, volume, true) }
        if (selected != null) {
            val track = tracks[selected] ?: if (enabled && foreground) create(selected).also { tracks[selected] = it } else null
            track?.update(enabled, volume, paused = !foreground)
        }
    }

    fun close() { tracks.values.forEach { it.release() }; tracks.clear() }
}
