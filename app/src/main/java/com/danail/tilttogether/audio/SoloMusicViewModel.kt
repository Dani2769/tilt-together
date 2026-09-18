package com.danail.tilttogether.audio

import com.danail.tilttogether.R

import android.app.Application
import androidx.lifecycle.AndroidViewModel

class SoloMusicViewModel(application: Application) : AndroidViewModel(application) {
    private val session = SoloMusicSession { scene ->
        GameMusicController(application, if (scene == SoloMusicScene.MENU) R.raw.warm_resolve else R.raw.arcade_euphoria)
    }

    fun select(scene: SoloMusicScene?, enabled: Boolean, volume: Float) = session.select(scene, enabled, volume)
    fun setForeground(value: Boolean) = session.setForeground(value)
    override fun onCleared() { session.close() }
}
