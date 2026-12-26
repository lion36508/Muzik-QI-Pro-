package org.schabi.newpipe.dj

import android.media.AudioFormat
import com.google.android.exoplayer2.audio.AudioProcessor
import com.google.android.exoplayer2.audio.AudioProcessor.AudioFormat as ProcessorAudioFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.tanh

/**
 * QPlay's own 39-band DJ equalizer: a cascade of RBJ peaking biquads running
 * inside ExoPlayer's audio pipeline (Qiume DJ design, 2026-12-26).
 *
 * Why not DynamicsProcessing / system Equalizer: the system Equalizer exposes
 * ~5 device-dependent bands and DynamicsProcessing depends on the OEM audio
 * HAL. This processor behaves identically on every phone, needs no
 * permission, and costs ~2-4% (flat bands skipped) of one core at 48 kHz stereo (estimate; to be
 * measured on device after build).
 *
 * Bass/Treble are macros over the same bands (one source of truth, they never
 * fight the faders). 3D is mid-side stereo widening (1.0..1.5). Auto-headroom
 * subtracts the largest positive band gain so boosting cannot clip; a soft
 * clipper catches any remaining peaks.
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
        private const val CEILING = 0.89f
        private const val COMP_THRESHOLD = 0.70f // ~-3.1 dBFS, compressor knee start
    }

    // ---- user settings (written from UI thread, read on audio thread) ----
    @Volatile var masterEnabled: Boolean = false
    @Volatile var spectrumTapEnabled: Boolean = false
    private val bandGainDb = FloatArray(BAND_COUNT)
    @Volatile private var bassDb = 0f
    @Volatile private var trebleDb = 0f
    @Volatile private var widenTarget = 1f
    @Volatile private var boostPercent = 100f // 100 = unity, 300 = max safe boost

    // coerceIn() passes NaN straight through, and one NaN would poison the
    // biquad state / limiter for the rest of the stream: sanitise first.
    private fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback

    fun setBandGainDb(index: Int, db: Float) {
        if (index in 0 until BAND_COUNT) {
            bandGainDb[index] = db.finiteOr(0f).coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB)
        }
    }

    fun setBassDb(db: Float) { bassDb = db.finiteOr(0f).coerceIn(0f, MAX_GAIN_DB) }
    fun setTrebleDb(db: Float) { trebleDb = db.finiteOr(0f).coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB) }
    fun setWiden(factor: Float) { widenTarget = factor.finiteOr(1f).coerceIn(1f, 1.5f) }
    fun setBoostPercent(percent: Float) {
        boostPercent = percent.finiteOr(100f).coerceIn(0f, MAX_BOOST_PERCENT)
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
    // Unsupported format (non-PCM16/float, bad rate/channels): hand buffers
    // through untouched instead of throwing and killing playback.
    private var passthrough = false
    // Compressor envelope coefficients, precomputed in configure() from the
    // sample rate instead of exp() per frame on the audio thread.
    private var attackCoeff = 0f
    private var releaseCoeff = 0f

    // coefficients[band] = b0,b1,b2,a1,a2 (a0 normalised to 1)
    private val coefficients = Array(BAND_COUNT) { FloatArray(5) }
    private val currentGainDb = FloatArray(BAND_COUNT) { Float.NaN }
    // state[channel][band] = x1,x2,y1,y2
    private var state: Array<Array<FloatArray>> = emptyArray()
    private var activeBands = IntArray(0) // only non-flat bands run (39-band cost control)
    private var currentWiden = 1f
    private var currentOutputGain = 1f
    private var limiterGain = 1f
    private var envelope = 0f
    private var gateGain = 1f
    private var hissRisk = false
    private var ditherState = 0x2545F491
    private var dcState = FloatArray(0) // per-channel DC-blocker memory

    private var outputBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var inputEnded = false

    private fun isBypassed(): Boolean {
        if (!masterEnabled) return true
        if (bassDb != 0f || trebleDb != 0f || widenTarget != 1f || boostPercent != 100f) return false
        for (gain in bandGainDb) if (gain != 0f) return false
        return true
    }

    /** Effective per-band gain: fader + bass/treble macro weights, clamped. */
    private fun effectiveGainDb(band: Int): Float {
        // Bass macro: full weight <=100 Hz, tapering to 0 at 500 Hz.
        // Treble macro: 0 at 2 kHz, full weight >=8 kHz. Log-frequency taper.
        val hz = FREQUENCIES_HZ[band].toDouble()
        val bassWeight = when {
            hz <= 100.0 -> 1f
            hz >= 500.0 -> 0f
            else -> (kotlin.math.ln(500.0 / hz) / kotlin.math.ln(5.0)).toFloat()
        }
        val trebleWeight = when {
            hz >= 8000.0 -> 1f
            hz <= 2000.0 -> 0f
            else -> (kotlin.math.ln(hz / 2000.0) / kotlin.math.ln(4.0)).toFloat()
        }
        var gain = (bandGainDb[band] + bassDb * bassWeight + trebleDb * trebleWeight)
            .coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB)
        // Hiss guard: the top bands sit where source hiss/codec noise
        // lives and 39 overlapping peaking filters stack there, so positive
        // gain is capped harder the higher the band (air bands max +3 dB).
        // This was the dangerous background-noise cause at treble +12.
        if (gain > 0f) {
            val hissCap = when {
                hz >= 16000.0 -> 3f
                hz >= 12000.0 -> 5f
                hz >= 8000.0 -> 8f
                else -> MAX_GAIN_DB
            }
            if (gain > hissCap) gain = hissCap
        }
        // Speaker protection: deep-bass boost is what blows small phone
        // speakers, so positive low-frequency gain is capped harder as the
        // overall boost rises (<=100%: +12 dB, 200%: +6 dB, 300%: +3 dB below
        // 100 Hz, tapering out by 250 Hz). Cuts are never limited.
        if (gain > 0f && hz < 250.0 && boostPercent > 100f) {
            val capAtBoost = (12f - (boostPercent - 100f) / 200f * 9f).coerceAtLeast(3f)
            val lowWeight = if (hz <= 100.0) 1f
                else (kotlin.math.ln(250.0 / hz) / kotlin.math.ln(2.5)).toFloat()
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

    /** Smooth gain changes per block to avoid zipper noise; recompute only on change. */
    private fun updateCoefficientsIfNeeded() {
        for (band in 0 until BAND_COUNT) {
            val target = effectiveGainDb(band)
            val current = currentGainDb[band]
            val next = if (current.isNaN()) target else current + (target - current) * 0.2f
            if (current.isNaN() || abs(next - current) > 0.02f) {
                currentGainDb[band] = next
                computeCoefficients(band, next)
            }
        }
        activeBands = (0 until BAND_COUNT).filter { abs(currentGainDb[it]) > 0.01f }.toIntArray()
        currentWiden += (widenTarget - currentWiden) * 0.2f
        // Auto-headroom: subtract largest positive effective gain, then level.
        // Cumulative headroom: neighbouring peaking bands overlap, so the
        // real peak gain is the weighted sum around each band, not the
        // single largest fader. Subtracting only maxGain left +12-everywhere
        // ~10 dB hot into the limiter, which pumped hiss up audibly.
        var maxGain = 0f
        val gains = FloatArray(BAND_COUNT) { effectiveGainDb(it) }
        for (band in 0 until BAND_COUNT) {
            var stacked = 0f
            for (offset in -2..2) {
                val idx = band + offset
                if (idx in 0 until BAND_COUNT && gains[idx] > 0f) {
                    stacked += gains[idx] * when (kotlin.math.abs(offset)) {
                        0 -> 1f; 1 -> 0.5f; else -> 0.25f
                    }
                }
            }
            if (stacked > maxGain) maxGain = stacked
        }
        hissRisk = boostPercent > 130f || maxGain > 6f
        // Makeup gain: boost% minus auto-headroom for EQ peaks. The limiter
        // below is the real safety net; headroom keeps it from pumping.
        val boostDb = if (boostPercent <= 0f) -60.0 else 20.0 * log10(boostPercent.toDouble() / 100.0)
        val targetGain = 10.0.pow((boostDb - maxGain.toDouble()) / 20.0).toFloat().finiteOr(1f)
        if (!currentOutputGain.isFinite()) currentOutputGain = 1f
        if (!currentWiden.isFinite()) currentWiden = 1f
        // Gradual ramp up (speaker/ear safety), fast ramp down.
        val ramp = if (targetGain > currentOutputGain) 0.05f else 0.35f
        currentOutputGain += (targetGain - currentOutputGain) * ramp
    }

    override fun configure(inputAudioFormat: ProcessorAudioFormat): ProcessorAudioFormat {
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        encoding = inputAudioFormat.encoding
        passthrough = !((encoding == AudioFormat.ENCODING_PCM_16BIT ||
            encoding == AudioFormat.ENCODING_PCM_FLOAT) &&
            sampleRate > 0 && channelCount in 1..32)
        if (passthrough) {
            // e.g. PCM 24/32-bit or an encoded/passthrough format: play it
            // untouched rather than throwing UnhandledAudioFormatException.
            state = emptyArray()
            dcState = FloatArray(0)
        } else {
            state = Array(channelCount) { Array(BAND_COUNT) { FloatArray(4) } }
            dcState = FloatArray(channelCount)
            // Fast attack ~1 ms, slow release ~120 ms (see safety chain).
            attackCoeff = (1.0 - kotlin.math.exp(-1.0 / (0.001 * sampleRate))).toFloat()
            releaseCoeff = (1.0 - kotlin.math.exp(-1.0 / (0.120 * sampleRate))).toFloat()
            spectrum.sampleRate = sampleRate
        }
        currentGainDb.fill(Float.NaN)
        envelope = 0f
        limiterGain = 1f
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
            // Not configured (or unsupported format): untouched pass-through,
            // never divide by a zero frame size or index empty DSP state.
            outputBuffer = inputBuffer
            return
        }
        if (isBypassed()) {
            if (spectrumTapEnabled) tapSpectrum(inputBuffer.duplicate())
            // Untouched pass-through: zero DSP cost when bypassed.
            outputBuffer = inputBuffer
            return
        }
        updateCoefficientsIfNeeded()
        if (outputBuffer.capacity() < remaining) {
            outputBuffer = ByteBuffer.allocateDirect(remaining).order(ByteOrder.nativeOrder())
        }
        outputBuffer.clear()
        val order = inputBuffer.order()
        outputBuffer.order(order)
        val bytesPerSample = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
        val frameSize = bytesPerSample * channelCount
        val frames = remaining / frameSize
        val frame = FloatArray(channelCount)
        for (i in 0 until frames) {
            for (ch in 0 until channelCount) {
                var sample = (if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                    inputBuffer.float
                } else {
                    inputBuffer.short / 32768f
                }).finiteOr(0f)
                val channelState = state[ch]
                for (band in activeBands) {
                    val c = coefficients[band]
                    val s = channelState[band]
                    // Sanitise: a NaN/Inf here would poison this band's
                    // state (and every later sample) permanently.
                    val y = (c[0] * sample + c[1] * s[0] + c[2] * s[1] -
                        c[3] * s[2] - c[4] * s[3]).finiteOr(0f)
                    // Flush denormal tails: they ring as faint hiss and
                    // can be very slow on some ARM cores.
                    val flushed = if (abs(y) < 1e-15f) 0f else y
                    s[1] = s[0]; s[0] = sample
                    s[3] = s[2]; s[2] = flushed
                    sample = flushed
                }
                frame[ch] = sample
            }
            if (channelCount == 2 && currentWiden != 1f) {
                val mid = (frame[0] + frame[1]) * 0.5f
                val side = (frame[0] - frame[1]) * 0.5f * currentWiden
                frame[0] = mid + side
                frame[1] = mid - side
            }
            // --- Premium safety chain: compressor -> limiter -> soft clip ---
            // Peak envelope (fast attack ~1 ms, slow release ~120 ms).
            var peak = 0f
            for (ch in 0 until channelCount) {
                val v = abs(frame[ch] * currentOutputGain)
                if (v > peak) peak = v
            }
            envelope += (peak - envelope) *
                if (peak > envelope) attackCoeff else releaseCoeff
            if (!envelope.isFinite()) envelope = 0f
            if (!limiterGain.isFinite()) limiterGain = 1f
            // 4:1 soft-knee compression above threshold, then hard ceiling:
            // gain reduction aims to land peaks at CEILING, never above.
            var targetLimiter = 1f
            if (envelope > COMP_THRESHOLD) {
                val compressed = COMP_THRESHOLD +
                    (envelope - COMP_THRESHOLD) / 4f
                targetLimiter = (compressed / envelope).coerceAtMost(1f)
                if (envelope * targetLimiter > CEILING) {
                    targetLimiter = CEILING / envelope
                }
            }
            val limiterRamp = if (targetLimiter < limiterGain) 0.5f else 0.002f
            limiterGain += (targetLimiter - limiterGain) * limiterRamp
            // Soft noise gate / downward expander, only when hiss risk is
            // real (high boost or heavy EQ): quiet passages below about
            // -52 dBFS are eased down to 18% so amplified hiss between
            // sounds drops away; opens fast on real signal, closes slowly
            // so it never chops reverb tails audibly.
            val gateTarget = if (!hissRisk || envelope > 0.0025f) 1f else 0.18f
            val gateCoeff = if (gateTarget > gateGain) 0.01f else 0.00014f
            gateGain += (gateTarget - gateGain) * gateCoeff
            if (!gateGain.isFinite()) gateGain = 1f
            var mono = 0f
            for (ch in 0 until channelCount) {
                // DC blocker: removes subsonic offset that wastes excursion.
                val raw = frame[ch] * currentOutputGain * limiterGain * gateGain
                var out = raw - dcState[ch]
                if (!out.isFinite()) {
                    out = 0f
                    dcState[ch] = 0f
                }
                dcState[ch] += out * 0.001f
                // Soft clip into the ceiling; tanh never exceeds it.
                if (out > CEILING * 0.9f || out < -CEILING * 0.9f) {
                    out = (CEILING * tanh((out / CEILING).toDouble())).toFloat()
                }
                out = out.coerceIn(-CEILING, CEILING)
                mono += out
                if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                    outputBuffer.putFloat(out)
                } else {
                    // TPDF dither at +-0.5 LSB: plain truncation turns
                    // quiet tails into correlated quantization hiss.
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
        // Consume any trailing partial frame bytes so the decoder buffer drains.
        inputBuffer.position(inputBuffer.limit())
        outputBuffer.flip()
    }

    /** Read-only mono tap for the spectrum when DSP itself is bypassed. */
    private fun tapSpectrum(buffer: ByteBuffer) {
        if (passthrough || channelCount <= 0) return
        val bytesPerSample = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
        val frameSize = bytesPerSample * channelCount
        if (frameSize <= 0) return
        val start = buffer.position()
        val frames = buffer.remaining() / frameSize
        // Stride so a big buffer cannot stall the audio thread for the tap.
        // Index by absolute frame: the old relative skip overshot the limit
        // (BufferUnderflow) when frames was not a multiple of the stride.
        val stride = maxOf(1, frames / 2048)
        var frameIndex = 0
        while (frameIndex < frames) {
            buffer.position(start + frameIndex * frameSize)
            var mono = 0f
            for (ch in 0 until channelCount) {
                mono += if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                    buffer.float
                } else {
                    buffer.short / 32768f
                }
            }
            spectrum.write((mono / channelCount).finiteOr(0f))
            frameIndex += stride
        }
    }

    override fun queueEndOfStream() {
        inputEnded = true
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
    }

    override fun reset() {
        flush()
        configured = false
        passthrough = false
        attackCoeff = 0f
        releaseCoeff = 0f
        sampleRate = 0
        channelCount = 0
        encoding = 0
        state = emptyArray()
        currentGainDb.fill(Float.NaN)
    }
}
