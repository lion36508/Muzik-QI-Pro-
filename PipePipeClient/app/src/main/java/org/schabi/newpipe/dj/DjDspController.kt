package org.schabi.newpipe.dj

import android.content.Context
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
        if (latestProcessor?.get() === oldProcessor) latestProcessor = null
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
        masterEnabled = prefs.getBoolean(key + ".enabled", false)
        for (i in bandGainDb.indices) {
            bandGainDb[i] = prefs.getInt(key + ".eq39." + i, 0) / 100f
        }
        bassDb = prefs.getInt(key + ".bass", 0) / 100f * 12f
        trebleDb = if (prefs.contains(key + ".treble")) {
            (prefs.getInt(key + ".treble", 50) - 50) / 50f * 12f
        } else 0f
        widen = 1f + prefs.getInt(key + ".surround", 0) / 100f * 0.5f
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
        p.masterEnabled = masterEnabled
        for (i in bandGainDb.indices) p.setBandGainDb(i, bandGainDb[i])
        p.setBassDb(bassDb)
        p.setTrebleDb(trebleDb)
        p.setWiden(widen)
        p.setBoostPercent(boostPercent)
        p.spectrumTapEnabled = spectrumTap
    }

    @Synchronized fun setMasterEnabled(enabled: Boolean) {
        masterEnabled = enabled
        forEachProcessor { it.masterEnabled = enabled }
    }

    @Synchronized fun setBandGainDb(index: Int, db: Float) {
        if (index in bandGainDb.indices) bandGainDb[index] = db
        forEachProcessor { it.setBandGainDb(index, db) }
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

    // Only supply the processor: DefaultRenderersFactory.buildAudioSink()
    // then keeps AudioCapabilities (surround/passthrough) and the float /
    // playback-params flags, which a hand-built DefaultAudioSink dropped.
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean, enableOffload: Boolean): AudioSink =
        DefaultAudioSink.Builder().setAudioProcessors(arrayOf(processor)).build()
}
