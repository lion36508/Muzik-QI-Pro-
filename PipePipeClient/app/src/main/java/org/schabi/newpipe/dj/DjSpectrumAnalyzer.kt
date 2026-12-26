package org.schabi.newpipe.dj

import kotlin.math.PI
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
 */
class DjSpectrumAnalyzer {

    companion object {
        const val FFT_SIZE = 2048
        const val BAR_COUNT = 36
    }

    @Volatile var sampleRate: Int = 48000

    private val ring = FloatArray(FFT_SIZE)
    @Volatile private var writeIndex = 0
    private var lastComputeWriteIndex = -1

    private val real = FloatArray(FFT_SIZE)
    private val imag = FloatArray(FFT_SIZE)
    private val window = FloatArray(FFT_SIZE) { i ->
        (0.5 - 0.5 * cos(2.0 * PI * i / (FFT_SIZE - 1))).toFloat()
    }

    fun write(sample: Float) {
        ring[writeIndex] = sample
        writeIndex = (writeIndex + 1) and (FFT_SIZE - 1)
    }

    /**
     * Fill [bars] (length [BAR_COUNT], values 0..1) with log-spaced,
     * dB-scaled magnitudes, smoothed with fast attack / slow release.
     * Call only while the spectrum is on screen; otherwise zero cost.
     */
    fun computeBars(bars: FloatArray) {
        // Paused/stalled stream: no new internal PCM, bars fall to rest
        // instead of freezing on the last frame.
        if (writeIndex == lastComputeWriteIndex) {
            for (i in bars.indices) bars[i] *= 0.78f
            return
        }
        lastComputeWriteIndex = writeIndex
        val start = writeIndex
        for (i in 0 until FFT_SIZE) {
            real[i] = ring[(start + i) and (FFT_SIZE - 1)] * window[i]
            imag[i] = 0f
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
            bars[bar] = if (level > bars[bar]) level else bars[bar] * 0.78f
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
