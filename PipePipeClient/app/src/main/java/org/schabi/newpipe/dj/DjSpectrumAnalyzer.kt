package org.schabi.newpipe.dj

import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Spectrum from the PCM that already flows through [DjEqualizerProcessor]
 * (post-EQ tap). No Visualizer API, no RECORD_AUDIO permission.
 *
 * Audio thread writes mono samples into a ring buffer; UI thread calls
 * [computeBars] at ~30 fps. FFT is 2048-point iterative Cooley-Tukey with a
 * Hann window; buffers are preallocated, computeBars allocates nothing.
 *
 * Honesty rules (2026-12-31, "volume 0 par bhi bars nach rahe hain"): bars
 * come ONLY from PCM written here. No fresh PCM (paused/stopped/buffering),
 * a stale tap, or a silent window (< -60 dBFS peak) decays the bars to
 * exact zero — there is no demo/idle animation anywhere in this path.
 * System-volume scaling lives in DjDspController.fillSpectrumBars, since
 * this tap sits before the device volume stage.
 */
class DjSpectrumAnalyzer {

    companion object {
        const val FFT_SIZE = 2048
        const val BAR_COUNT = 36
        // No PCM for this long => stream is paused/stopped/stalled: flat.
        // Generous vs. normal sink burst gaps, short vs. human perception.
        private const val STALE_AFTER_MS = 350L
        // Window peak below this (-60 dBFS) is silence, not a quiet bar.
        private const val SILENCE_PEAK = 0.001f
    }

    @Volatile var sampleRate: Int = 48000

    private val ring = FloatArray(FFT_SIZE)
    @Volatile private var writeIndex = 0
    // Monotonic sample count + wall time of the last PCM block. writeIndex
    // alone wraps every 2048 samples (~43 ms), so it cannot prove freshness.
    @Volatile private var totalWritten = 0L
    @Volatile private var lastWriteMs = 0L
    private var lastComputeTotal = -1L

    private val real = FloatArray(FFT_SIZE)
    private val imag = FloatArray(FFT_SIZE)
    private val window = FloatArray(FFT_SIZE) { i ->
        (0.5 - 0.5 * cos(2.0 * PI * i / (FFT_SIZE - 1))).toFloat()
    }

    fun write(sample: Float) {
        ring[writeIndex] = sample
        writeIndex = (writeIndex + 1) and (FFT_SIZE - 1)
        val total = ++totalWritten
        // Timestamp at most every 512 samples (~94x/sec at 48 kHz): the
        // audio thread never pays a clock call per sample.
        if ((total and 511L) == 0L || lastWriteMs == 0L) {
            lastWriteMs = SystemClock.elapsedRealtime()
        }
    }

    /**
     * Drop every buffered sample (seek/track change/flush/new stream) so
     * the FFT can never replay the previous track's tail as if it were
     * live. Bars then decay to zero until fresh PCM refills the ring.
     */
    fun clear() {
        ring.fill(0f)
        writeIndex = 0
        totalWritten = 0L
        lastWriteMs = 0L
        lastComputeTotal = -1L
    }

    private fun decayToZero(bars: FloatArray, factor: Float) {
        for (i in bars.indices) {
            val next = bars[i] * factor
            bars[i] = if (next < 0.01f) 0f else next
        }
    }

    /**
     * Fill [bars] (length [BAR_COUNT], values 0..1) with log-spaced,
     * dB-scaled magnitudes, smoothed with fast attack / slow release.
     * Call only while the spectrum is on screen; otherwise zero cost.
     */
    fun computeBars(bars: FloatArray) {
        val total = totalWritten
        val lastWrite = lastWriteMs
        // Paused/stopped/stalled stream: no fresh internal PCM, bars fall
        // to exact zero instead of freezing or animating on their own.
        // The timestamp check also catches "muted while playing, paused,
        // then unmuted": the ring still holds loud samples, but they are
        // old, so they must not resurrect as a live spectrum.
        if (total == 0L || lastWrite == 0L ||
            SystemClock.elapsedRealtime() - lastWrite > STALE_AFTER_MS
        ) {
            decayToZero(bars, 0.55f)
            return
        }
        if (total == lastComputeTotal) {
            // Fresh stream, just no new block since the last UI frame
            // (sink feeds in bursts): ease down gently, no flicker.
            decayToZero(bars, 0.85f)
            return
        }
        lastComputeTotal = total
        val start = writeIndex
        var windowPeak = 0f
        for (i in 0 until FFT_SIZE) {
            val sample = ring[(start + i) and (FFT_SIZE - 1)]
            val magnitude = abs(sample)
            if (magnitude > windowPeak) windowPeak = magnitude
            real[i] = sample * window[i]
            imag[i] = 0f
        }
        // Silent passage: flat, and skip the FFT entirely.
        if (windowPeak < SILENCE_PEAK) {
            decayToZero(bars, 0.55f)
            return
        }
        fft(real, imag)
        val binHz = sampleRate.toFloat() / FFT_SIZE
        val minHz = 20f
        val maxHz = minOf(20000f, sampleRate / 2f)
        if (maxHz <= minHz) return
        val logMin = kotlin.math.ln(minHz.toDouble())
        val logMax = kotlin.math.ln(maxHz.toDouble())
        for (bar in 0 until BAR_COUNT) {
            val f0 = kotlin.math.exp(logMin + (logMax - logMin) * bar / BAR_COUNT).toFloat()
            val f1 = kotlin.math.exp(logMin + (logMax - logMin) * (bar + 1) / BAR_COUNT).toFloat()
            val bin0 = (f0 / binHz).toInt().coerceIn(1, FFT_SIZE / 2 - 1)
            val bin1 = (f1 / binHz).toInt().coerceIn(bin0 + 1, FFT_SIZE / 2)
            var peak = 0f
            for (bin in bin0 until bin1) {
                val magnitude = sqrt(real[bin] * real[bin] + imag[bin] * imag[bin])
                if (magnitude > peak) peak = magnitude
            }
            // Normalise: Hann-windowed full-scale sine peaks near FFT_SIZE/4.
            val db = 20f * log10((peak / (FFT_SIZE / 4f)).coerceAtLeast(1e-6f))
            val level = ((db + 60f) / 60f).coerceIn(0f, 1f)
            // Fast attack, slow release TOWARD the real level. The old
            // release decayed below the level and bounced back up next
            // frame — motion the audio never made.
            val released = bars[bar] * 0.78f
            bars[bar] = if (level > released) level else released
        }
    }

    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                var tmp = re[i]; re[i] = re[j]; re[j] = tmp
                tmp = im[i]; im[i] = im[j]; im[j] = tmp
            }
        }
        var length = 2
        while (length <= n) {
            val angle = -2.0 * PI / length
            val wRe = cos(angle).toFloat()
            val wIm = sin(angle).toFloat()
            var i = 0
            while (i < n) {
                var curRe = 1f
                var curIm = 0f
                val half = length / 2
                for (k in 0 until half) {
                    val even = i + k
                    val odd = i + k + half
                    val oddRe = re[odd] * curRe - im[odd] * curIm
                    val oddIm = re[odd] * curIm + im[odd] * curRe
                    re[odd] = re[even] - oddRe
                    im[odd] = im[even] - oddIm
                    re[even] += oddRe
                    im[even] += oddIm
                    val nextRe = curRe * wRe - curIm * wIm
                    curIm = curRe * wIm + curIm * wRe
                    curRe = nextRe
                }
                i += length
            }
            length = length shl 1
        }
    }
}
