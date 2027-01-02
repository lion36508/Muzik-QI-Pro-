package org.schabi.newpipe.dj

import android.content.Context
import android.media.AudioManager
import androidx.preference.PreferenceManager
import com.google.android.exoplayer2.DefaultRenderersFactory
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import com.google.android.exoplayer2.audio.AudioSink
import com.google.android.exoplayer2.audio.DefaultAudioSink

/**
 * Bridges the DJ panel (UI) and the [DjEqualizerProcessor] instances living
 * inside BOTH players' audio pipelines (online CustomRenderersFactory and
 * local DjRenderersFactory). The spectrum is a tap on the app's own decoded
 * PCM only: it reacts to QPlay's internal sound, never the microphone, and
 * needs no Visualizer API / RECORD_AUDIO permission. Settings are kept here
 * so a new file/player inherits the last DJ state without reopening the panel.
 */
object DjDspController {

    // Most recently registered processor: the spectrum panel reads its PCM tap.
    @Volatile
    private var latestProcessor: WeakReference<DjEqualizerProcessor>? = null

    val processor: DjEqualizerProcessor?
        get() = latestProcessor?.get()

    // Every live player pipeline (online + local may both exist). Weak keys:
    // released players drop out on their own, no leak, no stacking of two
    // different DSP engines on one stream (one processor per pipeline).
    private val processors: MutableSet<DjEqualizerProcessor> =
        Collections.newSetFromMap(WeakHashMap())

    private var masterEnabled = false
    // Smart management default ON (2026-12-28): auto gain-staging, soft
    // limits, loudness-first boost, auto DSP on/off. Persisted as .smart.
    private var smartMode = true
    private val bandGainDb = FloatArray(DjEqualizerProcessor.BAND_COUNT)
    private var bassDb = 0f
    private var trebleDb = 0f
    private var widen = 1f
    private var boostPercent = 100f
    private var spectrumTap = false

    @Synchronized
    fun register(newProcessor: DjEqualizerProcessor) {
        processors.add(newProcessor)
        latestProcessor = WeakReference(newProcessor)
        applyTo(newProcessor)
    }

    @Synchronized
    fun unregister(oldProcessor: DjEqualizerProcessor) {
        processors.remove(oldProcessor)
        if (latestProcessor?.get() === oldProcessor) {
            // Fall back to another live pipeline (e.g. online player after
            // local playback closes) so the spectrum does not go flat.
            latestProcessor = processors.firstOrNull()?.let { WeakReference(it) }
        }
    }

    /**
     * Load persisted panel settings so playback (online or local) honours the
     * last 39-band / boost / safety state even before the panel is opened.
     * Keys match AudioFxPanel's "muzik_dj_audio_fx" preference namespace.
     */
    @Synchronized
    fun seedFromPreferences(context: Context) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(
            context.applicationContext
        )
        val key = "muzik_dj_audio_fx"
        smartMode = prefs.getBoolean(key + ".smart", true)
        masterEnabled = prefs.getBoolean(key + ".enabled", false)
        for (i in bandGainDb.indices) {
            bandGainDb[i] = prefs.getInt(key + ".eq39." + i, 0) / 100f
        }
        bassDb = prefs.getInt(key + ".bass", 0) / 100f * 6f
        trebleDb = if (prefs.contains(key + ".treble")) {
            (prefs.getInt(key + ".treble", 50) - 50) / 50f * 6f
        } else 0f
        widen = 1f + prefs.getInt(key + ".surround", 0) / 100f * 0.35f
        boostPercent = if (prefs.contains(key + ".boostPercent")) {
            prefs.getInt(key + ".boostPercent", 100).toFloat()
        } else if (prefs.contains(key + ".level")) {
            val oldDb = (prefs.getInt(key + ".level", 50) - 50) / 50f * 12f
            (100f * Math.pow(10.0, oldDb / 20.0).toFloat()).coerceIn(0f, 300f)
        } else 100f
        processors.toList().forEach { applyTo(it) }
    }

    private fun forEachProcessor(block: (DjEqualizerProcessor) -> Unit) {
        processors.toList().forEach(block)
    }

    private fun applyTo(p: DjEqualizerProcessor) {
        p.smartMode = smartMode
        p.masterEnabled = masterEnabled
        for (i in bandGainDb.indices) p.setBandGainDb(i, bandGainDb[i])
        p.setBassDb(bassDb)
        p.setTrebleDb(trebleDb)
        p.setWiden(widen)
        p.setBoostPercent(boostPercent)
        p.spectrumTapEnabled = spectrumTap
    }

    @Synchronized fun setSmartMode(enabled: Boolean) {
        smartMode = enabled
        forEachProcessor { it.smartMode = enabled }
    }

    @Synchronized fun setMasterEnabled(enabled: Boolean) {
        masterEnabled = enabled
        forEachProcessor { it.masterEnabled = enabled }
    }

    @Synchronized fun setBandGainDb(index: Int, db: Float) {
        if (index in bandGainDb.indices) bandGainDb[index] = db
        forEachProcessor { it.setBandGainDb(index, db) }
    }

    @Synchronized fun setAllBandGainsDb(gains: FloatArray) {
        val count = minOf(gains.size, bandGainDb.size)
        for (i in 0 until count) bandGainDb[i] = gains[i]
        for (i in count until bandGainDb.size) bandGainDb[i] = 0f
        val snapshot = bandGainDb.copyOf()
        forEachProcessor { it.setAllBandGainsDb(snapshot) }
    }

    @Synchronized fun setBassDb(db: Float) {
        bassDb = db
        forEachProcessor { it.setBassDb(db) }
    }

    @Synchronized fun setTrebleDb(db: Float) {
        trebleDb = db
        forEachProcessor { it.setTrebleDb(db) }
    }

    @Synchronized fun setWiden(factor: Float) {
        widen = factor
        forEachProcessor { it.setWiden(factor) }
    }

    @Synchronized fun setBoostPercent(percent: Float) {
        boostPercent = percent.coerceIn(0f, DjEqualizerProcessor.MAX_BOOST_PERCENT)
        forEachProcessor { it.setBoostPercent(boostPercent) }
    }

    @Synchronized fun setSpectrumTapEnabled(enabled: Boolean) {
        spectrumTap = enabled
        forEachProcessor { it.spectrumTapEnabled = enabled }
    }

    // Raw (pre-volume) bar state, UI thread only, preallocated: volume
    // scaling must not corrupt the analyzer's attack/release smoothing.
    private val rawSpectrumBars = FloatArray(DjSpectrumAnalyzer.BAR_COUNT)

    /**
     * Current system media volume as 0..1 (0 when muted). No permission
     * needed. The PCM tap sits before the device volume stage, so without
     * this factor the spectrum dances at full height at volume 0.
     */
    fun systemVolumeFraction(context: Context): Float {
        val audioManager = context.applicationContext
            .getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return 0f
        if (audioManager.isStreamMute(AudioManager.STREAM_MUSIC)) return 0f
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return 0f
        return (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            .toFloat() / max).coerceIn(0f, 1f)
    }

    /**
     * Fill [bars] with the live spectrum: real post-EQ PCM from the most
     * recent processor, scaled by [volumeFraction]. Guaranteed flat
     * (exact zeros) when there is no live processor, when the system
     * volume is 0/muted, and — via the analyzer's freshness/silence
     * gates — when paused, stopped or playing silence. Call from the UI
     * thread at ~30 fps while the panel is visible; allocates nothing.
     */
    fun fillSpectrumBars(bars: FloatArray, volumeFraction: Float) {
        val scale = if (volumeFraction.isFinite()) {
            volumeFraction.coerceIn(0f, 1f)
        } else 0f
        val liveProcessor = processor
        if (liveProcessor == null || scale <= 0f) {
            bars.fill(0f)
            // Let the raw smoothing state fall too, so unmuting (or a new
            // player registering) cannot resurrect the pre-mute frame;
            // also skips the FFT entirely while inaudible.
            for (i in rawSpectrumBars.indices) rawSpectrumBars[i] *= 0.7f
            return
        }
        liveProcessor.spectrum.computeBars(rawSpectrumBars)
        for (i in bars.indices) {
            bars[i] = if (i < rawSpectrumBars.size) {
                rawSpectrumBars[i] * scale
            } else 0f
        }
    }
}

/**
 * Local-player renderers factory injecting the DJ processor into the sink.
 * Online playback gets the same processor via CustomRenderersFactory, so
 * both players share own-DSP 39-band EQ, 300% boost safety chain and the
 * internal-PCM spectrum tap (no microphone, no Visualizer).
 */
class DjRenderersFactory(
    context: Context,
    private val processor: DjEqualizerProcessor
) : DefaultRenderersFactory(context) {

    init {
        DjDspController.seedFromPreferences(context)
        // Register so the panel/spectrum/settings reach this pipeline too;
        // without this the local processor never received any DJ state.
        DjDspController.register(processor)
    }

    // Quality fix (2026-12-28): the old hand-built sink silently dropped
    // float output, AudioCapabilities (surround/passthrough) and playback
    // params, forcing a 16-bit path. Float output keeps the whole DSP
    // chain in float until AudioTrack; capabilities/params are forwarded.
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean, enableOffload: Boolean): AudioSink =
        DefaultAudioSink.Builder()
            .setAudioCapabilities(
                com.google.android.exoplayer2.audio.AudioCapabilities.getCapabilities(context)
            )
            .setEnableFloatOutput(true)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            // Offload bypasses custom AudioProcessors on many devices, leaving EQ dead.
            .setOffloadMode(
                com.google.android.exoplayer2.audio.DefaultAudioSink.OFFLOAD_MODE_DISABLED
            )
            .setAudioProcessors(arrayOf(processor))
            .build()
}
