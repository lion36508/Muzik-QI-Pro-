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
    /** Short Hindi line under the mode name (Yuki wording) so a new user
     *  understands the sound without hearing it first. */
    val description: String,
    /** True for the 7 names a new user cannot guess (Flat, Fog, Treble,
     *  Loudness, Lo-Fi Warm, EDM, Acoustic): their line must always stay
     *  visible next to the name, never hidden behind selection/expansion. */
    val alwaysShowDescription: Boolean,
    internal val gainsDb: List<Pair<Int, Float>>,
    val bassBoostPercent: Int,
    val virtualizerPercent: Int
) {
    FLAT("Flat", "जैसी आवाज़, वैसी ही", true, emptyList(), 0, 0),
    // Party/Dance/Club Punch/EDM deliberately differ in sound, not just name:
    // Party=warm broad V+sparkle, Dance=tight kick/scooped mid, Club=deepest
    // chest thump+presence snap, EDM=sub+hollow mid+bright synth/wide.
    // Peak anchor stays <=5 dB so existing auto-headroom/limiter margin holds.
    PARTY("Party", "तेज़ bass, full मस्ती", false, listOf(60 to 3.5f, 230 to 2f, 910 to 0f, 3600 to 2f, 14000 to 3f), 40, 30),
    FOG("Fog", "नरम, धुंधली आवाज़", true, listOf(60 to 2f, 230 to 2f, 910 to 0f, 3600 to -2f, 14000 to -4f), 20, 25),
    FOLK("Folk", "लोक गीत, साफ़ आवाज़", false, listOf(60 to 1f, 230 to 1f, 910 to 2f, 3600 to 1f, 14000 to 0f), 10, 8),
    BASS_BOOST("Bass Boost", "bass और ज़्यादा", false, listOf(60 to 5f, 230 to 2f, 910 to 0f, 3600 to 0f, 14000 to 0f), 50, 10),
    TREBLE_SPARKLE("Treble", "ऊपर की आवाज़ तेज़", true, listOf(60 to -1f, 230 to 0f, 910 to 1f, 3600 to 3f, 14000 to 3f), 0, 10),
    POP("Pop", "गाना साफ़, bass हल्का", false, listOf(60 to 2f, 230 to 0f, 910 to 2f, 3600 to 2f, 14000 to 1f), 20, 15),
    DANCE("Dance", "beat पर ज़ोर", false, listOf(60 to 4.5f, 230 to 0.5f, 910 to -1.5f, 3600 to 1f, 14000 to 1.5f), 48, 20),
    METAL("Metal", "guitar तेज़, आवाज़ भारी", false, listOf(60 to 3f, 230 to 0f, 910 to -2f, 3600 to 3f, 14000 to 2f), 30, 12),
    CHILL("Chill", "हल्की, सुकून वाली आवाज़", false, listOf(60 to 2f, 230 to 1f, 910 to 1f, 3600 to 0f, 14000 to -1f), 15, 18),
    MOVIE("Movie", "dialogue साफ़, धमाका गहरा", false, listOf(60 to 4f, 230 to 1f, 910 to 2f, 3600 to 1f, 14000 to 1f), 40, 35),
    GAMING("Gaming", "कदम और गोली साफ़ सुनें", false, listOf(60 to 2f, 230 to 0f, 910 to 2f, 3600 to 3f, 14000 to 2f), 25, 35),
    LOUDNESS("Loudness", "धीमी आवाज़ भी भारी लगे", true, listOf(60 to 3f, 230 to 1f, 910 to 0f, 3600 to 1f, 14000 to 2f), 35, 15),
    DEEP_BASS("Deep Bass", "पेट तक bass की गूँज", false, listOf(60 to 5f, 230 to 3f, 910 to 0f, 3600 to -1f, 14000 to 1f), 50, 18),
    CLEAR_VOCALS("Vocal", "गायक की आवाज़ आगे", false, listOf(60 to -2f, 230 to -1f, 910 to 2f, 3600 to 3f, 14000 to 1f), 8, 12),
    LO_FI_WARM("Lo-Fi Warm", "पुरानी tape जैसी नरम आवाज़", true, listOf(60 to 3f, 230 to 2f, 910 to -1f, 3600 to -2f, 14000 to -3f), 28, 8),
    ANIME_JPOP("Anime / J-Pop", "आवाज़ मीठी, ऊपर चमक", false, listOf(60 to 2f, 230 to 0f, 910 to 1f, 3600 to 3f, 14000 to 3f), 25, 22),
    CLUB_PUNCH("Club Punch", "हर beat पर धक्का", false, listOf(60 to 5f, 230 to 2.5f, 910 to -2f, 3600 to 2.5f, 14000 to 1f), 50, 35),
    EDM_FESTIVAL("EDM", "electronic beat, तेज़ bass", true, listOf(60 to 4f, 230 to -0.5f, 910 to -2f, 3600 to 3f, 14000 to 3.5f), 42, 40),
    DRUM_AND_BASS("Drum & Bass", "तेज़ drum, गहरी bass", false, listOf(60 to 5f, 230 to 1f, 910 to -2f, 3600 to 2f, 14000 to 2f), 50, 24),
    HIP_HOP("Hip-Hop", "rap साफ़, bass भारी", false, listOf(60 to 4f, 230 to 3f, 910 to -1f, 3600 to 1f, 14000 to 1f), 45, 12),
    ROCK_LIVE("Rock", "guitar और drum आगे", false, listOf(60 to 3f, 230 to 1f, 910 to 1f, 3600 to 3f, 14000 to 2f), 28, 18),
    JAZZ("Jazz", "नरम, साफ़, खुली आवाज़", false, listOf(60 to 1f, 230 to 1f, 910 to 2f, 3600 to 1f, 14000 to 2f), 10, 10),
    CLASSICAL("Classical", "हर साज़ साफ़, कोई ज़ोर नहीं", false, listOf(60 to 0f, 230 to 0f, 910 to 1f, 3600 to 1f, 14000 to 2f), 0, 8),
    ACOUSTIC("Acoustic", "बिना बिजली वाले साज़ साफ़", true, listOf(60 to 1f, 230 to 0f, 910 to 2f, 3600 to 2f, 14000 to 1f), 8, 8),
    NIGHT_LISTENING("Night", "रात के लिए धीमी, नरम", false, listOf(60 to -2f, 230 to 0f, 910 to 1f, 3600 to 0f, 14000 to -2f), 0, 0)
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
     * Real 39-band EQ via DynamicsProcessing pre-EQ (Android 9+). The system
     * Equalizer only exposes ~5 hardware bands, so 39 bands need this DSP.
     * On older Android the panel falls back to the hardware bands honestly.
     */
    private val dynamics: DynamicsProcessing? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        createEffect {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2, // stereo channels
                true, EQ39_FREQUENCIES_HZ.size, // pre-EQ in use, 39 bands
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
    val has39BandEq: Boolean get() = hasLimiter
    val has12BandEq: Boolean get() = has39BandEq // legacy alias
    val hasLevel: Boolean get() = loudness != null

    private val eq39LevelsMb = IntArray(EQ39_FREQUENCIES_HZ.size)

    /** The 39 log-spaced EQ bands (20 Hz to 20 kHz), real DSP bands. */
    fun eq39Bands(): List<AudioFxBand> = EQ39_FREQUENCIES_HZ.mapIndexed { index, hz ->
        AudioFxBand(index, hz, -1200, 1200, eq39LevelsMb[index])
    }
    fun eq12Bands(): List<AudioFxBand> = eq39Bands() // legacy alias, now 39

    fun setEq39BandLevel(index: Int, levelMb: Int) {
        if (index !in eq39LevelsMb.indices) return
        val bounded = levelMb.coerceIn(-1200, 1200)
        eq39LevelsMb[index] = bounded
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val effect = dynamics ?: return
        val hz = EQ39_FREQUENCIES_HZ.getOrNull(index) ?: return
        runCatching {
            effect.setPreEqBandAllChannelsTo(
                index,
                DynamicsProcessing.EqBand(true, hz.toFloat(), bounded / 100f)
            )
        }
    }

    fun setEq12BandLevel(index: Int, levelMb: Int) = setEq39BandLevel(index, levelMb)

    /**
     * Boost 0..300% (100 = unity, 300 = +9.5 dB). Safety: above 100% the
     * DynamicsProcessing limiter is forced on with a -1 dB ceiling so peaks
     * cannot blast the speaker; LoudnessEnhancer gain is capped at +9.5 dB.
     */
    fun setBoostPercent(percent: Float) {
        val bounded = percent.coerceIn(0f, 300f)
        val db = if (bounded <= 0f) -24f
            else (20.0 * kotlin.math.log10(bounded / 100.0)).toFloat()
        runCatching { loudness?.setTargetGain((db.coerceIn(-24f, 9.54f) * 100f).toInt()) }
        if (bounded > 100f) enableLimiter(true)
    }

    fun setLevelDb(db: Float) =
        setBoostPercent(100f * Math.pow(10.0, db.coerceIn(-24f, 9.54f) / 20.0).toFloat())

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
            // DynamicsProcessing carries both the 39-band EQ and the limiter.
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
        if (has39BandEq) {
            // Reset legacy 5-band EQ to flat so both DSPs never double-stack gain.
            bands().forEach { band -> setBandLevel(band.index, 0) }
            val anchors = preset.gainsDb.sortedBy { it.first }
            eq39Bands().forEach { band ->
                val x = kotlin.math.ln(band.centerFrequencyHz.toDouble())
                val gainDb = when {
                    preset == AudioFxPreset.FLAT || anchors.isEmpty() -> 0f
                    x <= kotlin.math.ln(anchors.first().first.toDouble()) -> anchors.first().second
                    x >= kotlin.math.ln(anchors.last().first.toDouble()) -> anchors.last().second
                    else -> {
                        val hi = anchors.first { kotlin.math.ln(it.first.toDouble()) >= x }
                        val lo = anchors.last { kotlin.math.ln(it.first.toDouble()) <= x }
                        if (hi.first == lo.first) hi.second else {
                            val t = ((x - kotlin.math.ln(lo.first.toDouble())) /
                                (kotlin.math.ln(hi.first.toDouble()) - kotlin.math.ln(lo.first.toDouble()))).toFloat()
                            lo.second + (hi.second - lo.second) * t
                        }
                    }
                }
                setEq39BandLevel(band.index, (gainDb * 100f).toInt())
            }
        } else {
            bands().forEach { band ->
                val gainDb = if (preset == AudioFxPreset.FLAT) {
                    0f
                } else {
                    preset.gainsDb.minByOrNull { (frequency, _) ->
                        abs(frequency - band.centerFrequencyHz)
                    }?.second ?: 0f
                }
                setBandLevel(band.index, (gainDb * 100f).toInt())
            }
        }
        setBassStrength(if (has39BandEq) 0 else preset.bassBoostPercent)
        setVirtualizerStrength(preset.virtualizerPercent)
    }

    fun enableLimiter(enabled: Boolean) {
        limiterOn = enabled
        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Brick-wall safety limiter: fast attack, -1 dB threshold ceiling.
            runCatching {
                val limiter = dynamics?.getLimiterByChannelIndex(0)
                if (limiter != null) {
                    limiter.isEnabled = true
                    limiter.attackTime = 1f
                    limiter.releaseTime = 60f
                    limiter.ratio = 20f
                    limiter.threshold = -1f
                    limiter.postGain = 0f
                    dynamics?.setLimiterAllChannelsTo(limiter)
                }
            }
        }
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
        /** 39 log-spaced centre frequencies, 20 Hz to 20 kHz. */
        val EQ39_FREQUENCIES_HZ = listOf(
            20, 24, 29, 35, 41, 50, 60, 71, 86, 103, 123, 148, 177, 212, 255, 306, 367, 440, 527, 632, 759, 910, 1091, 1309, 1570, 1882, 2258, 2708, 3248, 3895, 4671, 5603, 6720, 8059, 9666, 11593, 13904, 16676, 20000
        )
        val EQ12_FREQUENCIES_HZ = EQ39_FREQUENCIES_HZ // legacy alias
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
