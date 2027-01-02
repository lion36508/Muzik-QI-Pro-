package org.schabi.newpipe.dj

import android.media.AudioFormat
import com.google.android.exoplayer2.audio.AudioProcessor
import com.google.android.exoplayer2.audio.AudioProcessor.AudioFormat as ProcessorAudioFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/**
 * QPlay's own 39-band DJ equalizer: a cascade of RBJ peaking biquads running
 * inside ExoPlayer's audio pipeline (Qiume DJ design, 2026-12-26).
 *
 * Gain staging (2026-12-28 loudness + quality fix, Bikash device reports:
 * "300% real me badh nahi raha, app ka sound bahut kam hai", degraded
 * quality, EQ control stuck/not smooth):
 *  - 100% boost = unity, exactly as loud as the phone with no DSP. Boost
 *    only ADDS gain on top of the existing sound (200% = +6.0 dB,
 *    300% = +9.5 dB broadband). The old chain subtracted the full stacked
 *    EQ peak as headroom AND capped boost by the same peak, subtracting
 *    it twice, so a hot preset at 300% could net ~0 dB.
 *  - A peak limiter catches actual peaks. There is NO broadband 4:1
 *    compressor squashing dynamics below the ceiling any more.
 *  - Slow per-source loudness normalisation lifts quiet sources.
 *
 * Gain staging (2026-12-31 distortion fix, "bass badhane se sound phat
 * jata hai"; maths in DjGainStaging): the overlapping cascade turned a
 * +6 dB bass macro into a ~+17.7 dB real peak, headroom was 0 dB at
 * boost <= 100%, and the soft clipper was discontinuous at its knee.
 * Now band gains are overlap-compensated (cascade peak = highest band
 * gain asked for), an auto-headroom preamp before the EQ turns down by
 * the peak above 3 dB, capped makeup after the EQ gives most of it
 * back into a ~2 ms lookahead peak limiter, and a continuous tanh
 * soft clipper holds the -1 dBFS ceiling. All gains are continuous in
 * boost/bass/treble (no dip crossing 100%, no normalisation jump) and
 * are interpolated per sample. This processor instance is the shared
 * chain for BOTH online and local players (DjDspController registers
 * every pipeline); master off / everything flat bypasses untouched.
 *  - Smoothness: settings are copy-on-write snapshots swapped atomically
 *    (UI thread never tears a half-updated curve into the audio thread),
 *    coefficient/gain smoothing is time-constant based and updated every
 *    256-frame sub-block, output gain and widening are interpolated
 *    per-sample inside the sub-block (no zipper steps), and the audio
 *    thread allocates nothing per block (preallocated frame/gain/active
 *    arrays, cached macro weights) so rapid fader/preset changes cannot
 *    GC-stall into buffer underruns or a stuck sound. A state watchdog
 *    resets any biquad whose state runs away instead of ringing forever.
 *
 * Bypass: master off (or everything flat) and spectrum tap off => the input
 * buffer is handed through untouched, zero DSP cost.
 */
class DjEqualizerProcessor : AudioProcessor {

    companion object {
        /** 39 log-spaced centre frequencies, 20 Hz to 20 kHz (matches panel). */
        val FREQUENCIES_HZ = intArrayOf(
            20, 24, 29, 35, 41, 50, 60, 71, 86, 103, 123, 148, 177, 212, 255, 306, 367, 440, 527, 632, 759, 910, 1091, 1309, 1570, 1882, 2258, 2708, 3248, 3895, 4671, 5603, 6720, 8059, 9666, 11593, 13904, 16676, 20000
        )
        const val BAND_COUNT = 39
        private const val Q = 2.6 // narrower: 39 bands are ~1/4 octave apart
        private const val MAX_GAIN_DB = 12f
        const val MAX_BOOST_PERCENT = 300f
        // Speaker-safety ceiling: -1 dBFS. Nothing leaves hotter, ever.
        private const val CEILING = DjGainStaging.CEILING
        // Frames per control sub-block: smoothing updates ~187x/sec at
        // 48 kHz regardless of how large ExoPlayer's buffers are.
        private const val SUB_BLOCK_FRAMES = 256
        // Macro weights cached once (were ln() per band per block).
        private val BASS_WEIGHTS = FloatArray(BAND_COUNT) { band ->
            val hz = FREQUENCIES_HZ[band].toDouble()
            when {
                hz <= 100.0 -> 1f
                hz >= 500.0 -> 0f
                else -> (ln(500.0 / hz) / ln(5.0)).toFloat()
            }
        }
        private val TREBLE_WEIGHTS = FloatArray(BAND_COUNT) { band ->
            val hz = FREQUENCIES_HZ[band].toDouble()
            when {
                hz >= 8000.0 -> 1f
                hz <= 2000.0 -> 0f
                else -> (ln(hz / 2000.0) / ln(4.0)).toFloat()
            }
        }
    }

    // ---- user settings (written from UI thread, read on audio thread) ----
    @Volatile var masterEnabled: Boolean = false
        set(value) { field = value; settingsVersion.incrementAndGet() }
    @Volatile var spectrumTapEnabled: Boolean = false
    @Volatile var smartMode: Boolean = true
        set(value) { field = value; settingsVersion.incrementAndGet() }
    // Live status for the panel (written on audio thread, read on UI).
    @Volatile var statusStackedPeakDb: Float = 0f
        private set
    @Volatile var statusHeadroomDb: Float = 0f
        private set
    @Volatile var statusManagedBoostPercent: Float = 100f
        private set
    @Volatile var statusEffectiveBoostPercent: Float = 100f
        private set
    @Volatile var statusNormalizationDb: Float = 0f
        private set
    @Volatile var statusLimiterGain: Float = 1f
        private set

    // Copy-on-write band gains: the audio thread always sees one complete
    // curve, never a half-applied preset. 39-float copy per UI change is
    // trivial; the audio thread never locks.
    private val bandGainRef = AtomicReference(FloatArray(BAND_COUNT))
    private val bandWriteLock = Any()
    private val settingsVersion = AtomicInteger(0)
    @Volatile private var bassDb = 0f
    @Volatile private var trebleDb = 0f
    @Volatile private var widenTarget = 1f
    @Volatile private var boostPercent = 100f // 100 = unity, 300 = +9.5 dB on top

    private fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback

    fun setBandGainDb(index: Int, db: Float) {
        if (index !in 0 until BAND_COUNT) return
        synchronized(bandWriteLock) {
            val next = bandGainRef.get().copyOf()
            next[index] = db.finiteOr(0f).coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB)
            bandGainRef.set(next)
        }
        settingsVersion.incrementAndGet()
    }

    /** Atomically replace all 39 band gains in one copy-on-write snapshot. */
    fun setAllBandGainsDb(gains: FloatArray) {
        synchronized(bandWriteLock) {
            val next = FloatArray(BAND_COUNT)
            val count = minOf(gains.size, BAND_COUNT)
            for (i in 0 until count) {
                next[i] = gains[i].finiteOr(0f).coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB)
            }
            bandGainRef.set(next)
        }
        settingsVersion.incrementAndGet()
    }

    fun setBassDb(db: Float) {
        bassDb = db.finiteOr(0f).coerceIn(0f, MAX_GAIN_DB)
        settingsVersion.incrementAndGet()
    }
    fun setTrebleDb(db: Float) {
        trebleDb = db.finiteOr(0f).coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB)
        settingsVersion.incrementAndGet()
    }
    fun setWiden(factor: Float) {
        widenTarget = factor.finiteOr(1f).coerceIn(1f, 1.5f)
        settingsVersion.incrementAndGet()
    }
    fun setBoostPercent(percent: Float) {
        boostPercent = percent.finiteOr(100f).coerceIn(0f, MAX_BOOST_PERCENT)
        settingsVersion.incrementAndGet()
    }
    /** Legacy dB entry point, mapped onto the 0..300% boost scale. */
    fun setLevelDb(db: Float) {
        setBoostPercent(100f * 10.0.pow(db.finiteOr(0f).coerceIn(-24f, 9.54f) / 20.0).toFloat())
    }

    /** Post-EQ mono ring buffer feeding the spectrum FFT (no mic permission). */
    val spectrum = DjSpectrumAnalyzer()

    // ---- stream format / DSP state (audio thread only) ----
    private var sampleRate = 0
    private var channelCount = 0
    private var encoding = 0
    private var configured = false
    private var passthrough = false
    // Time-constant coefficients precomputed in configure() from sample rate.
    private var coeffAlpha = 0.2f       // band-gain smoothing, tau ~30 ms
    private var gainUpAlpha = 0.1f      // output gain rise, tau ~60 ms
    private var gainDownAlpha = 0.3f    // output gain fall, tau ~20 ms
    private var widenAlpha = 0.1f       // widening, tau ~50 ms
    private var envelopeRelease = 0.999f // peak envelope decay, tau ~120 ms
    private var limiterAttack = 0.02f   // limiter gain fall, tau ~1 ms
    private var limiterRelease = 0.0002f // limiter gain recovery, tau ~100 ms
    private var gateOpenAlpha = 0.01f
    private var gateCloseAlpha = 0.0002f
    private var rmsAlpha = 0.001f       // input RMS fall, tau ~2 s
    private var rmsUpAlpha = 0.01f      // input RMS rise, tau ~0.3 s
    private var normAlpha = 0.002f      // normalisation lift, tau ~1.5 s
    private var normDownAlpha = 0.01f   // normalisation duck, tau ~0.25 s

    private val coefficients = Array(BAND_COUNT) { FloatArray(5) }
    private val currentGainDb = FloatArray(BAND_COUNT) { Float.NaN }
    private val targetGainDb = FloatArray(BAND_COUNT)
    private var state: Array<Array<FloatArray>> = emptyArray()
    private val activeBandIndices = IntArray(BAND_COUNT)
    private var activeBandCount = 0
    private val frame = FloatArray(32)
    private var lastSettingsVersion = -1
    private var smoothingSettled = true
    private var currentWiden = 1f
    private var currentPreampGain = 1f
    private var targetPreampGain = 1f
    private var currentHeadroomDb = 0f
    private var currentOutputGain = 1f
    private var targetOutputGain = 1f
    // Limiter lookahead delay line (~2 ms): the envelope sees peaks
    // before the delayed audio reaches the gain stage, so attack
    // smoothing finishes before the peak instead of after it.
    private var lookaheadFrames = 0
    private var delayBuffer = FloatArray(0)
    private var delayIndex = 0
    private var wasBypassed = true
    private val delayedFrame = FloatArray(32)
    private var limiterGain = 1f
    private var envelope = 0f
    private var gateGain = 1f
    private var hissRisk = false
    private var inputRms = 0f
    private var normalizationGain = 1f
    private var ditherState = 0x2545F491
    private var dcState = FloatArray(0)

    private var outputBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var inputEnded = false

    private fun isBypassed(): Boolean {
        if (!masterEnabled) return true
        return !DjSmartManager.hasAudibleEffect(
            bandGainRef.get(), bassDb, trebleDb, widenTarget, boostPercent
        )
    }

    /** Effective per-band gain: fader + bass/treble macro weights, clamped. */
    private fun effectiveGainDb(band: Int, rawBands: FloatArray, smart: Boolean): Float {
        var gain = DjSmartManager.softLimitGainDb(
            DjSmartManager.smoothedBandGainDb(rawBands, band, smart) +
                DjSmartManager.managedMacroDb(bassDb, smart) * BASS_WEIGHTS[band] +
                DjSmartManager.managedMacroDb(trebleDb, smart) * TREBLE_WEIGHTS[band],
            smart
        ).coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB)
        val hz = FREQUENCIES_HZ[band]
        // Hiss guard: positive gain capped harder the higher the band.
        if (gain > 0f) {
            val hissCap = when {
                hz >= 16000 -> 3f
                hz >= 12000 -> 5f
                hz >= 8000 -> 8f
                else -> MAX_GAIN_DB
            }
            if (gain > hissCap) gain = hissCap
        }
        // Speaker protection: deep-bass cap as boost rises (<=100%: +12 dB,
        // 300%: +5 dB below 100 Hz, tapering out by 250 Hz). Cuts unlimited.
        if (gain > 0f && hz < 250 && boostPercent > 100f) {
            val capAtBoost = (12f - (boostPercent - 100f) / 200f * 7f).coerceAtLeast(5f)
            val lowWeight = if (hz <= 100) 1f
                else (ln(250.0 / hz) / ln(2.5)).toFloat()
            val cap = MAX_GAIN_DB - (MAX_GAIN_DB - capAtBoost) * lowWeight
            if (gain > cap) gain = cap
        }
        return gain.finiteOr(0f)
    }

    private fun computeCoefficients(band: Int, gainDb: Float) {
        val fs = sampleRate.toDouble()
        val f = FREQUENCIES_HZ[band].toDouble().coerceAtMost(fs * 0.45)
        val a = 10.0.pow(gainDb / 40.0)
        val w = 2.0 * PI * f / fs
        val alpha = sin(w) / (2.0 * Q)
        val cosW = cos(w)
        val b0 = 1.0 + alpha * a
        val b1 = -2.0 * cosW
        val b2 = 1.0 - alpha * a
        val a0 = 1.0 + alpha / a
        val a1 = -2.0 * cosW
        val a2 = 1.0 - alpha / a
        val c = coefficients[band]
        c[0] = (b0 / a0).toFloat()
        c[1] = (b1 / a0).toFloat()
        c[2] = (b2 / a0).toFloat()
        c[3] = (a1 / a0).toFloat()
        c[4] = (a2 / a0).toFloat()
    }

    /**
     * One control step per sub-block. Targets are recomputed only when a
     * setting actually changed; smoothing then glides current gains to the
     * targets with a fixed time constant, so rapid fader/preset changes
     * merge into one smooth move instead of zipper steps or stuck state.
     */
    private fun controlStep() {
        val version = settingsVersion.get()
        if (version != lastSettingsVersion) {
            lastSettingsVersion = version
            val rawBands = bandGainRef.get()
            val smart = smartMode
            for (band in 0 until BAND_COUNT) {
                targetGainDb[band] = effectiveGainDb(band, rawBands, smart)
            }
            val stackedPeak = DjSmartManager.stackedPeakDb(targetGainDb)
            var maxBandGain = 0f
            for (gain in targetGainDb) if (gain > maxBandGain) maxBandGain = gain
            // Overlap compensation: scale every band gain (shape kept)
            // so the cascade's real peak equals the highest band gain
            // requested. Without this a +6 dB bass macro peaks ~+17.7 dB
            // and no limiter can save it from crackling.
            val compensation = DjGainStaging.overlapCompensationFactor(
                stackedPeak, maxBandGain
            )
            if (compensation != 1f) {
                for (band in 0 until BAND_COUNT) targetGainDb[band] *= compensation
            }
            val compensatedPeak = DjGainStaging.compensatedPeakDb(
                stackedPeak, maxBandGain
            )
            val managedBoost = DjSmartManager.managedBoostPercent(
                boostPercent, stackedPeak, smart
            )
            val headroom = DjGainStaging.headroomDb(compensatedPeak, widenTarget)
            currentHeadroomDb = headroom
            statusStackedPeakDb = stackedPeak
            statusHeadroomDb = headroom
            statusManagedBoostPercent = managedBoost
            statusEffectiveBoostPercent = DjGainStaging.effectiveBoostPercent(
                managedBoost, stackedPeak, maxBandGain, widenTarget
            )
            hissRisk = managedBoost > 130f || compensatedPeak > 6f
            // Auto-headroom preamp BEFORE the EQ (biquad states stay
            // sane, watchdog never trips on bass hits), boost + capped
            // makeup AFTER it into the limiter. Both are continuous in
            // boost/bass/treble: no dip crossing 100%, and flat EQ at
            // 100% is exactly unity, same loudness as no DSP.
            targetPreampGain = 10.0.pow(-headroom.toDouble() / 20.0)
                .toFloat().finiteOr(1f)
            val postEqDb = DjGainStaging.postEqGainDb(
                managedBoost, stackedPeak, maxBandGain, widenTarget
            )
            targetOutputGain = 10.0.pow(postEqDb.toDouble() / 20.0).toFloat().finiteOr(1f)
            smoothingSettled = false
        }
        if (!smoothingSettled) {
            var maxDelta = 0f
            for (band in 0 until BAND_COUNT) {
                val current = currentGainDb[band]
                val next = if (current.isNaN()) targetGainDb[band]
                    else current + (targetGainDb[band] - current) * coeffAlpha
                if (current.isNaN() || abs(next - current) > 0.005f) {
                    currentGainDb[band] = next
                    computeCoefficients(band, next)
                }
                val delta = abs(targetGainDb[band] - currentGainDb[band])
                if (delta > maxDelta) maxDelta = delta
            }
            // Rebuild active list in place (no allocation).
            var count = 0
            for (band in 0 until BAND_COUNT) {
                if (abs(currentGainDb[band]) > 0.01f) activeBandIndices[count++] = band
            }
            activeBandCount = count
            if (maxDelta < 0.02f) smoothingSettled = true
        }
        currentWiden += (widenTarget - currentWiden) * widenAlpha
        if (!currentWiden.isFinite()) currentWiden = 1f
        if (!currentPreampGain.isFinite()) currentPreampGain = 1f
        // Headroom engages fast (protects peaks) and releases slowly;
        // makeup does the reverse, so the pair never dips or jumps.
        val preampRamp =
            if (targetPreampGain < currentPreampGain) gainDownAlpha else gainUpAlpha
        currentPreampGain += (targetPreampGain - currentPreampGain) * preampRamp
        if (!currentOutputGain.isFinite()) currentOutputGain = 1f
        val ramp = if (targetOutputGain > currentOutputGain) gainUpAlpha else gainDownAlpha
        currentOutputGain += (targetOutputGain - currentOutputGain) * ramp
    }

    override fun configure(inputAudioFormat: ProcessorAudioFormat): ProcessorAudioFormat {
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        encoding = inputAudioFormat.encoding
        passthrough = !((encoding == AudioFormat.ENCODING_PCM_16BIT ||
            encoding == AudioFormat.ENCODING_PCM_FLOAT) &&
            sampleRate > 0 && channelCount in 1..32)
        if (passthrough) {
            state = emptyArray()
            dcState = FloatArray(0)
            delayBuffer = FloatArray(0)
            lookaheadFrames = 0
            delayIndex = 0
        } else {
            state = Array(channelCount) { Array(BAND_COUNT) { FloatArray(4) } }
            dcState = FloatArray(channelCount)
            // alpha for a one-pole with time constant tau, stepped per
            // sub-block (control) or per sample (limiter/gate).
            fun subAlpha(tauSec: Double) =
                (1.0 - exp(-SUB_BLOCK_FRAMES / (tauSec * sampleRate))).toFloat()
            fun sampleAlpha(tauSec: Double) =
                (1.0 - exp(-1.0 / (tauSec * sampleRate))).toFloat()
            coeffAlpha = subAlpha(0.030)
            gainUpAlpha = subAlpha(0.060)
            gainDownAlpha = subAlpha(0.020)
            widenAlpha = subAlpha(0.050)
            rmsAlpha = subAlpha(2.0)
            rmsUpAlpha = subAlpha(0.3)
            normAlpha = subAlpha(1.5)
            normDownAlpha = subAlpha(0.25)
            // Envelope release ~250 ms and limiter release ~180 ms: the
            // gain must not ride individual bass cycles (that modulation
            // is itself distortion); attack ~0.7 ms inside the 2 ms
            // lookahead, so reduction is in place before the peak.
            envelopeRelease = exp(-1.0 / (0.250 * sampleRate)).toFloat()
            limiterAttack = sampleAlpha(0.0007)
            limiterRelease = sampleAlpha(0.180)
            lookaheadFrames = (sampleRate * 0.002).toInt().coerceIn(32, 256)
            delayBuffer = FloatArray(lookaheadFrames * channelCount)
            delayIndex = 0
            gateOpenAlpha = sampleAlpha(0.005)
            gateCloseAlpha = sampleAlpha(0.300)
            spectrum.sampleRate = sampleRate
        }
        // New stream/format: never let the spectrum FFT replay the
        // previous stream's samples as if they were live.
        spectrum.clear()
        currentGainDb.fill(Float.NaN)
        lastSettingsVersion = -1
        smoothingSettled = false
        envelope = 0f
        limiterGain = 1f
        gateGain = 1f
        inputRms = 0f
        normalizationGain = 1f
        configured = true
        return inputAudioFormat
    }

    override fun isActive(): Boolean = configured

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        if (!configured || passthrough || channelCount <= 0 || sampleRate <= 0 ||
            state.size != channelCount
        ) {
            outputBuffer = inputBuffer
            return
        }
        if (isBypassed()) {
            // True bypass: input handed through untouched. Remember it so
            // re-engaging clears the lookahead ring instead of replaying
            // a stale 2 ms snippet from before the bypass.
            wasBypassed = true
            if (spectrumTapEnabled) tapSpectrum(inputBuffer.duplicate())
            outputBuffer = inputBuffer
            return
        }
        if (wasBypassed) {
            wasBypassed = false
            delayBuffer.fill(0f)
            delayIndex = 0
            envelope = 0f
            limiterGain = 1f
        }
        if (outputBuffer.capacity() < remaining) {
            outputBuffer = ByteBuffer.allocateDirect(remaining).order(ByteOrder.nativeOrder())
        }
        outputBuffer.clear()
        outputBuffer.order(inputBuffer.order())
        val bytesPerSample = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
        val frameSize = bytesPerSample * channelCount
        val totalFrames = remaining / frameSize
        var framesDone = 0
        while (framesDone < totalFrames) {
            val blockFrames = minOf(SUB_BLOCK_FRAMES, totalFrames - framesDone)
            // Per-sample interpolation endpoints for this sub-block: gain
            // and widening glide sample by sample, no zipper steps.
            val gainStart = currentOutputGain * normalizationGain
            val preampStart = currentPreampGain
            val widenStart = currentWiden
            controlStep()
            updateNormalization(inputBuffer, blockFrames, frameSize, bytesPerSample)
            val gainEnd = currentOutputGain * normalizationGain
            val preampEnd = currentPreampGain
            val widenEnd = currentWiden
            for (i in 0 until blockFrames) {
                val t = (i + 1).toFloat() / blockFrames
                val outputGain = gainStart + (gainEnd - gainStart) * t
                val preampGain = preampStart + (preampEnd - preampStart) * t
                val widen = widenStart + (widenEnd - widenStart) * t
                for (ch in 0 until channelCount) {
                    var sample = (if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                        inputBuffer.float
                    } else {
                        inputBuffer.short / 32768f
                    }).finiteOr(0f) * preampGain
                    val channelState = state[ch]
                    for (a in 0 until activeBandCount) {
                        val band = activeBandIndices[a]
                        val c = coefficients[band]
                        val s = channelState[band]
                        var y = c[0] * sample + c[1] * s[0] + c[2] * s[1] -
                            c[3] * s[2] - c[4] * s[3]
                        if (y != y || y > 16f || y < -16f) {
                            // Watchdog: true instability/NaN runaway resets this band
                            // without popping on normal loud bass peaks.
                            s.fill(0f)
                            y = sample.coerceIn(-1f, 1f)
                        } else {
                            if (abs(y) < 1e-15f) y = 0f // flush denormal tails
                            s[1] = s[0]; s[0] = sample
                            s[3] = s[2]; s[2] = y
                        }
                        sample = y
                    }
                    frame[ch] = sample
                }
                if (channelCount == 2 && widen != 1f) {
                    val mid = (frame[0] + frame[1]) * 0.5f
                    val side = (frame[0] - frame[1]) * 0.5f * widen
                    frame[0] = mid + side
                    frame[1] = mid - side
                }
                // --- Lookahead peak limiter + continuous soft clip ---
                // Post-EQ gain and DC blocking happen on the undelayed
                // signal; the envelope/gain therefore react ~2 ms before
                // the delayed audio is scaled, so transients are caught
                // instead of overshooting into the clipper. Gain
                // reduction only happens above the -1 dB ceiling, so
                // dynamics below it pass untouched (no pumping).
                for (ch in 0 until channelCount) {
                    var v = frame[ch] * outputGain
                    v -= dcState[ch]
                    if (!v.isFinite()) {
                        v = 0f
                        dcState[ch] = 0f
                    }
                    dcState[ch] += v * 0.001f
                    frame[ch] = v
                }
                var peak = 0f
                for (ch in 0 until channelCount) {
                    val v = abs(frame[ch])
                    if (v > peak) peak = v
                }
                envelope = maxOf(peak, envelope * envelopeRelease)
                if (!envelope.isFinite()) envelope = 0f
                if (!limiterGain.isFinite()) limiterGain = 1f
                val targetLimiter = DjGainStaging.limiterTargetGain(envelope)
                val limiterAlpha =
                    if (targetLimiter < limiterGain) limiterAttack else limiterRelease
                limiterGain += (targetLimiter - limiterGain) * limiterAlpha
                // Gentle noise guard: only true silence (< -60 dBFS) under
                // hiss risk eases down to 50% (-6 dB), never chopping tails.
                val gateTarget = if (!hissRisk || envelope > 0.001f) 1f else 0.5f
                val gateAlpha = if (gateTarget > gateGain) gateOpenAlpha else gateCloseAlpha
                gateGain += (gateTarget - gateGain) * gateAlpha
                if (!gateGain.isFinite()) gateGain = 1f
                // Swap the current frame into the lookahead ring and take
                // the delayed frame out (zeros until the ring first fills,
                // i.e. 2 ms of silence when DSP engages or after a flush).
                if (lookaheadFrames > 0 && delayBuffer.size >= lookaheadFrames * channelCount) {
                    val base = delayIndex * channelCount
                    for (ch in 0 until channelCount) {
                        delayedFrame[ch] = delayBuffer[base + ch]
                        delayBuffer[base + ch] = frame[ch]
                    }
                    delayIndex = (delayIndex + 1) % lookaheadFrames
                } else {
                    for (ch in 0 until channelCount) delayedFrame[ch] = frame[ch]
                }
                var mono = 0f
                for (ch in 0 until channelCount) {
                    // Continuous tanh knee (identity below -3.1 dBFS,
                    // asymptote at the -1 dB ceiling): the last safety
                    // net, never a hard clip and never the old
                    // discontinuous switch that notched every peak.
                    val out = DjGainStaging.softClip(
                        delayedFrame[ch] * limiterGain * gateGain
                    ).coerceIn(-CEILING, CEILING)
                    mono += out
                    if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                        outputBuffer.putFloat(out)
                    } else {
                        ditherState = ditherState * 1103515245 + 12345
                        val dither = ((ditherState ushr 16) and 0xFF) / 255f - 0.5f
                        outputBuffer.putShort(
                            (out.coerceIn(-1f, 1f) * 32767f + dither).toInt()
                                .coerceIn(-32768, 32767).toShort()
                        )
                    }
                }
                if (spectrumTapEnabled && channelCount > 0) {
                    spectrum.write((mono / channelCount).finiteOr(0f))
                }
            }
            statusLimiterGain = limiterGain
            framesDone += blockFrames
        }
        inputBuffer.position(inputBuffer.limit())
        outputBuffer.flip()
    }

    /**
     * Slow input-RMS estimate from the upcoming sub-block (read-only peek,
     * position restored), feeding DjGainStaging.normalizationDb. Quiet
     * sources get lifted over ~seconds; silence holds the last gain.
     */
    private fun updateNormalization(
        inputBuffer: ByteBuffer,
        blockFrames: Int,
        frameSize: Int,
        bytesPerSample: Int
    ) {
        if (blockFrames <= 0 || channelCount <= 0) return
        val start = inputBuffer.position()
        var sumSquares = 0.0
        var samples = 0
        val stride = maxOf(1, blockFrames / 64)
        var f = 0
        while (f < blockFrames) {
            inputBuffer.position(start + f * frameSize)
            for (ch in 0 until channelCount) {
                val v = if (bytesPerSample == 4) inputBuffer.float
                    else inputBuffer.short / 32768f
                if (v.isFinite()) {
                    sumSquares += v.toDouble() * v
                    samples++
                }
            }
            f += stride
        }
        inputBuffer.position(start)
        if (samples == 0) return
        val blockRms = kotlin.math.sqrt(sumSquares / samples).toFloat()
        // RMS rises fast / falls slow and the gain ducks fast / lifts
        // slow, so a loud track after a quiet one cannot blast through
        // at the previous track's normalisation lift.
        inputRms += (blockRms - inputRms) *
            (if (blockRms > inputRms) rmsUpAlpha else rmsAlpha)
        if (!inputRms.isFinite()) inputRms = 0f
        val rmsDb = if (inputRms > 1e-6f) (20.0 * log10(inputRms.toDouble())).toFloat()
            else -60f
        // Smooth-fade maths (DjGainStaging): no target jump at the
        // silence boundary or when boost crosses 100%.
        val normDb = DjGainStaging.normalizationDb(rmsDb, boostPercent, currentHeadroomDb)
        statusNormalizationDb = normDb
        val targetNormGain = 10.0.pow(normDb.toDouble() / 20.0).toFloat().finiteOr(1f)
        normalizationGain += (targetNormGain - normalizationGain) *
            (if (targetNormGain < normalizationGain) normDownAlpha else normAlpha)
        if (!normalizationGain.isFinite()) normalizationGain = 1f
    }

    /**
     * Read-only mono tap for the spectrum when DSP itself is bypassed.
     * Every frame is written, exactly like the DSP path: the old stride
     * decimation fed the ring at a fraction of the sample rate while the
     * FFT still assumed full rate, shifting every bar's frequency down.
     * Only runs while the panel is open (spectrumTapEnabled).
     */
    private fun tapSpectrum(buffer: ByteBuffer) {
        if (passthrough || channelCount <= 0) return
        val bytesPerSample = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
        val frameSize = bytesPerSample * channelCount
        if (frameSize <= 0) return
        val frames = buffer.remaining() / frameSize
        for (frameIndex in 0 until frames) {
            var mono = 0f
            for (ch in 0 until channelCount) {
                mono += if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                    buffer.float
                } else {
                    buffer.short / 32768f
                }
            }
            spectrum.write((mono / channelCount).finiteOr(0f))
        }
    }

    override fun queueEndOfStream() {
        inputEnded = true
        spectrum.clear()
    }

    override fun getOutput(): ByteBuffer {
        val out = outputBuffer
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        return out
    }

    override fun isEnded(): Boolean = inputEnded && outputBuffer === AudioProcessor.EMPTY_BUFFER

    override fun flush() {
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
        for (channel in state) for (band in channel) band.fill(0f)
        envelope = 0f; limiterGain = 1f; gateGain = 1f; dcState.fill(0f)
        delayBuffer.fill(0f); delayIndex = 0
        // Seek/stop/pause flush: drop tapped PCM so the spectrum goes
        // flat instead of replaying the pre-seek tail.
        spectrum.clear()
        // Keep currentOutputGain/normalisation: resetting them on every
        // seek/track change would dip the volume audibly.
    }

    override fun reset() {
        flush()
        configured = false
        passthrough = false
        sampleRate = 0
        channelCount = 0
        encoding = 0
        state = emptyArray()
        currentGainDb.fill(Float.NaN)
        lastSettingsVersion = -1
        currentPreampGain = 1f
        targetPreampGain = 1f
        currentHeadroomDb = 0f
        delayBuffer = FloatArray(0)
        lookaheadFrames = 0
        delayIndex = 0
        currentOutputGain = 1f
        targetOutputGain = 1f
        normalizationGain = 1f
        inputRms = 0f
    }
}
