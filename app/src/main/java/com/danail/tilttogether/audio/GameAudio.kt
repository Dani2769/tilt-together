package com.danail.tilttogether.audio

import com.danail.tilttogether.R

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

enum class GameSound { COLLISION, DAMAGE, KEY, CHECKPOINT, GOAL_UNLOCKED, COMPLETE, GAME_OVER, COUNTDOWN, GO, SLOWDOWN }

private data class SoundSpec(val frequencies: List<Double>, val durationMs: Int)

class GameAudioController(context: Context) {
    private val soundPool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val soundIds = mutableMapOf<GameSound, Int>()
    private val loadedIds = mutableSetOf<Int>()

    init {
        soundPool.setOnLoadCompleteListener { _, soundId, status ->
            if (status == 0) loadedIds += soundId
        }
        val cache = File(context.cacheDir, "game_sounds").apply { mkdirs() }
        specs.forEach { (sound, spec) ->
            val bundledResource = when (sound) {
                GameSound.GAME_OVER -> R.raw.game_over
                GameSound.COMPLETE -> R.raw.level_complete
                GameSound.GOAL_UNLOCKED -> R.raw.goal_unlocked
                else -> null
            }
            soundIds[sound] = if (bundledResource != null) {
                soundPool.load(context, bundledResource, 1)
            } else {
                val file = File(cache, "${sound.name.lowercase()}.wav")
                if (!file.exists()) writeTone(file, spec)
                soundPool.load(file.absolutePath, 1)
            }
        }
    }

    fun play(sound: GameSound, volume: Float) {
        val soundId = soundIds[sound] ?: return
        if (soundId !in loadedIds) return
        val safeVolume = volume.coerceIn(0f, 1f)
        soundPool.play(soundId, safeVolume, safeVolume, 1, 0, 1f)
    }

    fun release() = soundPool.release()

    private fun writeTone(file: File, spec: SoundSpec) {
        val sampleRate = 22_050
        val sampleCount = sampleRate * spec.durationMs / 1_000
        val pcm = ByteBuffer.allocate(sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
        val segmentSize = (sampleCount / spec.frequencies.size).coerceAtLeast(1)
        repeat(sampleCount) { index ->
            val frequency = spec.frequencies[(index / segmentSize).coerceAtMost(spec.frequencies.lastIndex)]
            val edgeFade = minOf(index / 180.0, (sampleCount - index) / 180.0, 1.0)
            val sample = (sin(2.0 * PI * frequency * index / sampleRate) * 0.34 * edgeFade * Short.MAX_VALUE).toInt()
            pcm.putShort(sample.toShort())
        }
        val data = pcm.array()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + data.size)
            put("WAVEfmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(data.size)
        }.array()
        FileOutputStream(file).use { output ->
            output.write(header)
            output.write(data)
        }
    }

    private companion object {
        val specs = mapOf(
            GameSound.COLLISION to SoundSpec(listOf(150.0), 55),
            GameSound.DAMAGE to SoundSpec(listOf(260.0, 130.0), 180),
            GameSound.KEY to SoundSpec(listOf(700.0, 1_050.0), 120),
            GameSound.CHECKPOINT to SoundSpec(listOf(520.0, 780.0), 160),
            GameSound.GOAL_UNLOCKED to SoundSpec(listOf(550.0, 820.0, 1_100.0), 210),
            GameSound.COMPLETE to SoundSpec(listOf(660.0, 880.0, 1_320.0), 300),
            GameSound.GAME_OVER to SoundSpec(listOf(360.0, 240.0, 120.0), 360),
            GameSound.COUNTDOWN to SoundSpec(listOf(620.0), 80),
            GameSound.GO to SoundSpec(listOf(880.0, 1320.0), 150),
            GameSound.SLOWDOWN to SoundSpec(listOf(440.0, 280.0, 170.0), 200)
        )
    }
}

class GameMusicController(context: Context, resource: Int = R.raw.arcade_euphoria) : MusicTrack {
    private val player = MediaPlayer.create(context, resource)?.apply {
        isLooping = true
    }

    override fun update(enabled: Boolean, volume: Float, paused: Boolean) {
        val safeVolume = volume.coerceIn(0f, 1f)
        player?.setVolume(safeVolume, safeVolume)
        if (enabled && !paused) {
            if (player?.isPlaying == false) player.start()
        } else if (player?.isPlaying == true) {
            player.pause()
        }
    }

    override fun release() { player?.release() }
}
