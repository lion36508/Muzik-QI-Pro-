package org.schabi.newpipe

import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.os.Build
import java.io.Closeable
import kotlin.math.abs

data class AudioFxBand(
    val index: Int,
    val centerFrequencyHz: Int,
    val minimumLevelMb: Int,
    val maximumLevelMb: Int,
    val currentLevelMb: Int
)

enum class AudioFxPreset(val displayName: String, internal val gainsDb: List<Pair<Int, Float>>) {
    FLAT("Flat", emptyList()),
    DEEP_BASS("Deep Bass", listOf(60 to 5f, 230 to 3f, 910 to 0f, 3600 to -1f, 14000 to 1f)),
    CLEAR_VOCALS("Clear Vocals", listOf(60 to -2f, 230 to -1f, 910 to 2f, 3600 to 3f, 14000 to 1f)),
    LO_FI_WARM("Lo-Fi Warm", listOf(60 to 3f, 230 to 2f, 910 to -1f, 3600 to -2f, 14000 to -3f)),
    ANIME_JPOP("Anime / J-Pop", listOf(60 to 2f, 230 to 0f, 910 to 1f, 3600 to 3f, 14000 to 4f)),
    CLUB_PUNCH("Club Punch", listOf(60 to 5f, 230 to 2f, 910 to -1f, 3600 to 2f, 14000 to 2f))
}

/**
 * Hardware DSP facade bound to the active PipePipe ExoPlayer audio session.
 * Every effect is optional because Android devices expose different effect engines.
 */
class AudioFxEngine private constructor(val audioSessionId: Int) : Closeable {
    private val equalizer: Equalizer? = createEffect { Equalizer(0, audioSessionId) }
    private val bassBoost: BassBoost? = createEffect { BassBoost(0, audioSessionId) }
    private val virtualizer: Virtualizer? = createEffect { Virtualizer(0, audioSessionId) }
    private val dynamics: DynamicsProcessing? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        createEffect { DynamicsProcessing(0, audioSessionId, null) }
    } else {
        null
    }

    val hasEqualizer: Boolean get() = equalizer != null && equalizer.hasControl()
    val hasBassBoost: Boolean
        get() = bassBoost?.let { it.hasControl() && it.strengthSupported } == true
    val hasVirtualizer: Boolean
        get() = virtualizer?.let { it.hasControl() && it.strengthSupported } == true
    val hasLimiter: Boolean get() = dynamics != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    fun bands(): List<AudioFxBand> {
        val effect = equalizer ?: return emptyList()
        return runCatching {
            val range = effect.bandLevelRange
            val count = effect.numberOfBands.toInt()
            (0 until count).map { index ->
                val band = index.toShort()
                AudioFxBand(
                    index = index,
                    centerFrequencyHz = (effect.getCenterFreq(band) / 1000).coerceAtLeast(1),
                    minimumLevelMb = range.getOrElse(0) { -1500 }.toInt(),
                    maximumLevelMb = range.getOrElse(1) { 1500 }.toInt(),
                    currentLevelMb = effect.getBandLevel(band).toInt()
                )
            }
        }.getOrDefault(emptyList())
    }

    fun setEnabled(enabled: Boolean) {
        runCatching { equalizer?.enabled = enabled }
        runCatching { bassBoost?.enabled = enabled && hasBassBoost }
        runCatching { virtualizer?.enabled = enabled && hasVirtualizer }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { dynamics?.enabled = enabled && hasLimiter }
        }
    }

    fun setBandLevel(index: Int, levelMb: Int) {
        val effect = equalizer ?: return
        runCatching {
            val range = effect.bandLevelRange
            effect.setBandLevel(
                index.coerceIn(0, effect.numberOfBands.toInt() - 1).toShort(),
                levelMb.coerceIn(range[0].toInt(), range[1].toInt()).toShort()
            )
        }
    }

    fun setBassStrength(percent: Int) {
        val effect = bassBoost ?: return
        runCatching { effect.setStrength((percent.coerceIn(0, 100) * 10).toShort()) }
    }

    fun setVirtualizerStrength(percent: Int) {
        val effect = virtualizer ?: return
        runCatching { effect.setStrength((percent.coerceIn(0, 100) * 10).toShort()) }
    }

    fun applyPreset(preset: AudioFxPreset) {
        val currentBands = bands()
        currentBands.forEach { band ->
            val gainDb = if (preset == AudioFxPreset.FLAT) {
                0f
            } else {
                preset.gainsDb.minByOrNull { (frequency, _) ->
                    abs(frequency - band.centerFrequencyHz)
                }?.second ?: 0f
            }
            setBandLevel(band.index, (gainDb * 100f).toInt())
        }
        when (preset) {
            AudioFxPreset.FLAT -> {
                setBassStrength(0)
                setVirtualizerStrength(0)
            }
            AudioFxPreset.DEEP_BASS -> {
                setBassStrength(68)
                setVirtualizerStrength(18)
            }
            AudioFxPreset.CLEAR_VOCALS -> {
                setBassStrength(8)
                setVirtualizerStrength(12)
            }
            AudioFxPreset.LO_FI_WARM -> {
                setBassStrength(28)
                setVirtualizerStrength(8)
            }
            AudioFxPreset.ANIME_JPOP -> {
                setBassStrength(25)
                setVirtualizerStrength(22)
            }
            AudioFxPreset.CLUB_PUNCH -> {
                setBassStrength(82)
                setVirtualizerStrength(38)
            }
        }
    }

    fun enableLimiter(enabled: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        runCatching {
            dynamics?.enabled = enabled
        }
    }

    override fun close() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { dynamics?.release() }
        }
    }

    private inline fun <T> createEffect(factory: () -> T): T? =
        runCatching(factory).getOrNull()

    companion object {
        fun create(audioSessionId: Int): AudioFxEngine? =
            if (audioSessionId <= 0) null else runCatching {
                AudioFxEngine(audioSessionId)
            }.getOrNull()
    }
}
