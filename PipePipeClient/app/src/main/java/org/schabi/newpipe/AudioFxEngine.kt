package org.schabi.newpipe

import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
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

enum class AudioFxPreset(
    val displayName: String,
    internal val gainsDb: List<Pair<Int, Float>>,
    val bassBoostPercent: Int,
    val virtualizerPercent: Int
) {
    FLAT("Flat", emptyList(), 0, 0),
    DEEP_BASS("Deep Bass", listOf(60 to 5f, 230 to 3f, 910 to 0f, 3600 to -1f, 14000 to 1f), 68, 18),
    CLEAR_VOCALS("Clear Vocals", listOf(60 to -2f, 230 to -1f, 910 to 2f, 3600 to 3f, 14000 to 1f), 8, 12),
    LO_FI_WARM("Lo-Fi Warm", listOf(60 to 3f, 230 to 2f, 910 to -1f, 3600 to -2f, 14000 to -3f), 28, 8),
    ANIME_JPOP("Anime / J-Pop", listOf(60 to 2f, 230 to 0f, 910 to 1f, 3600 to 3f, 14000 to 4f), 25, 22),
    CLUB_PUNCH("Club Punch", listOf(60 to 5f, 230 to 2f, 910 to -1f, 3600 to 2f, 14000 to 2f), 82, 38),
    EDM_FESTIVAL("EDM Festival", listOf(60 to 4f, 230 to 2f, 910 to -1f, 3600 to 2f, 14000 to 3f), 62, 42),
    DRUM_AND_BASS("Drum & Bass", listOf(60 to 5f, 230 to 1f, 910 to -2f, 3600 to 2f, 14000 to 2f), 76, 24),
    HIP_HOP("Hip-Hop", listOf(60 to 4f, 230 to 3f, 910 to -1f, 3600 to 1f, 14000 to 1f), 58, 12),
    ROCK_LIVE("Rock Live", listOf(60 to 3f, 230 to 1f, 910 to 1f, 3600 to 3f, 14000 to 2f), 28, 18),
    JAZZ("Jazz", listOf(60 to 1f, 230 to 1f, 910 to 2f, 3600 to 1f, 14000 to 2f), 10, 10),
    CLASSICAL("Classical", listOf(60 to 0f, 230 to 0f, 910 to 1f, 3600 to 1f, 14000 to 2f), 0, 8),
    ACOUSTIC("Acoustic", listOf(60 to 1f, 230 to 0f, 910 to 2f, 3600 to 2f, 14000 to 1f), 8, 8),
    NIGHT_LISTENING("Night Listening", listOf(60 to -2f, 230 to 0f, 910 to 1f, 3600 to 0f, 14000 to -2f), 0, 0)
}

/**
 * Hardware DSP facade bound to the active PipePipe ExoPlayer audio session.
 * Every effect is optional because Android devices expose different effect engines.
 */
class AudioFxEngine private constructor(val audioSessionId: Int) : Closeable {
    private val equalizer: Equalizer? = createEffect { Equalizer(0, audioSessionId) }
    private val bassBoost: BassBoost? = createEffect { BassBoost(0, audioSessionId) }
    private val virtualizer: Virtualizer? = createEffect { Virtualizer(0, audioSessionId) }
    private val loudness: LoudnessEnhancer? = createEffect { LoudnessEnhancer(audioSessionId) }

    /**
     * Real 12-band EQ via DynamicsProcessing pre-EQ (Android 9+). The system
     * Equalizer only exposes ~5 hardware bands, so 12 bands need this DSP.
     * On older Android the panel falls back to the hardware bands honestly.
     */
    private val dynamics: DynamicsProcessing? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        createEffect {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2, // stereo channels
                true, EQ12_FREQUENCIES_HZ.size, // pre-EQ in use, 12 bands
                false, 0, // multiband compressor unused
                false, 0, // post-EQ unused
                true // limiter in use
            ).build()
            DynamicsProcessing(0, audioSessionId, config)
        }
    } else {
        null
    }
    private var masterOn = false
    private var limiterOn = false

    val hasEqualizer: Boolean get() = equalizer != null && equalizer.hasControl()
    val hasBassBoost: Boolean
        get() = bassBoost?.let { it.hasControl() && it.strengthSupported } == true
    val hasVirtualizer: Boolean
        get() = virtualizer?.let { it.hasControl() && it.strengthSupported } == true
    val hasLimiter: Boolean get() = dynamics != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
    val has12BandEq: Boolean get() = hasLimiter
    val hasLevel: Boolean get() = loudness != null

    /** The 12 log-spaced EQ bands (31 Hz to ~15.7 kHz), real DSP bands. */
    fun eq12Bands(): List<AudioFxBand> = EQ12_FREQUENCIES_HZ.mapIndexed { index, hz ->
        AudioFxBand(index, hz, -1200, 1200, 0)
    }

    fun setEq12BandLevel(index: Int, levelMb: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val effect = dynamics ?: return
        val hz = EQ12_FREQUENCIES_HZ.getOrNull(index) ?: return
        runCatching {
            effect.setPreEqBandAllChannelsTo(
                index,
                DynamicsProcessing.EqBand(true, hz.toFloat(), levelMb / 100f)
            )
        }
    }

    /** Level control: overall loudness gain in dB (-12..+12), 0 = unity. */
    fun setLevelDb(db: Float) {
        val effect = loudness ?: return
        runCatching { effect.setTargetGain((db.coerceIn(-12f, 12f) * 100f).toInt()) }
    }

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
        masterOn = enabled
        runCatching { equalizer?.enabled = enabled }
        runCatching { bassBoost?.enabled = enabled && hasBassBoost }
        runCatching { virtualizer?.enabled = enabled && hasVirtualizer }
        runCatching { loudness?.enabled = enabled && hasLevel }
        updateDynamicsEnabled()
    }

    private fun updateDynamicsEnabled() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // DynamicsProcessing carries both the 12-band EQ and the limiter.
            runCatching { dynamics?.enabled = masterOn && hasLimiter }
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
        setBassStrength(preset.bassBoostPercent)
        setVirtualizerStrength(preset.virtualizerPercent)
    }

    fun enableLimiter(enabled: Boolean) {
        limiterOn = enabled
        // The limiter lives inside DynamicsProcessing with the 12-band EQ;
        // the effect stays on while the master DSP is on.
        updateDynamicsEnabled()
    }

    override fun close() {
        synchronized(lock) {
            if (activeEngine === this) activeEngine = null
            releaseEffects()
        }
    }

    private fun releaseEffects() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        runCatching { loudness?.release() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { dynamics?.release() }
        }
    }

    private inline fun <T> createEffect(factory: () -> T): T? =
        runCatching(factory).getOrNull()

    companion object {
        /** 12 log-spaced centre frequencies, 31 Hz to ~15.7 kHz. */
        val EQ12_FREQUENCIES_HZ = listOf(
            31, 55, 96, 169, 298, 525, 925, 1630, 2870, 5055, 8900, 15680
        )
        private val lock = Any()
        private var activeEngine: AudioFxEngine? = null

        /** The panel is a controller; the ExoPlayer audio session owns the DSP lifetime. */
        @JvmStatic
        fun create(audioSessionId: Int): AudioFxEngine? = synchronized(lock) {
            if (audioSessionId <= 0) return@synchronized null
            val current = activeEngine
            if (current?.audioSessionId == audioSessionId) {
                return@synchronized current
            }
            current?.releaseEffects()
            activeEngine = runCatching { AudioFxEngine(audioSessionId) }.getOrNull()
            activeEngine
        }

        /** Release effects only when PlayerService releases its ExoPlayer session. */
        @JvmStatic
        fun releaseActive() {
            synchronized(lock) {
                val current = activeEngine
                activeEngine = null
                current?.releaseEffects()
            }
        }
    }
}
