package org.schabi.newpipe.dj

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tanh

/**
 * Pure gain-staging maths for the DJ DSP chain (2026-12-31 distortion fix:
 * "bass badhane se sound phat jata hai").
 *
 * Root causes this addresses, all measured on the 39-band cascade
 * (Q = 2.6, bands ~1/4 octave apart, so neighbours overlap heavily):
 *  - A +6 dB bass macro is applied to ~9 overlapping bands at once; the
 *    cascade's real peak response is ~+17.7 dB at 60 Hz, not +6 dB.
 *    Treble +6 dB peaks ~+13.3 dB, all-faders +6 dB peaks ~+18.2 dB.
 *    With only 0-2 dB of partial headroom (and none at boost <= 100%)
 *    that slammed the limiter/clipper on every bass hit.
 *  - The old soft clipper switched to `ceiling * tanh(x / ceiling)` only
 *    above 0.95 * ceiling, which is discontinuous there (0.846 in ->
 *    0.66 out): a notch folded into every loud peak = crackle.
 *  - Output gain subtracted headroom only when boost > 100%, so crossing
 *    100% with a hot curve dipped the volume by up to 2 dB in one step.
 *  - Normalisation switched on/off hard at -50 dBFS RMS and at boost
 *    100%, jumping its target by up to 6 dB.
 *
 * The staging now is: overlap compensation (scale band gains so the
 * cascade peak equals the highest band gain the user actually asked
 * for) -> auto-headroom preamp BEFORE the EQ -> boost + capped makeup
 * AFTER the EQ -> lookahead peak limiter -> continuous soft clip at
 * -1 dBFS. Every term is a continuous function of boost/bass/treble, so
 * dragging a control can never step the gain.
 */
object DjGainStaging {

    /** Speaker-safety ceiling: -1 dBFS. Nothing leaves hotter, ever. */
    const val CEILING = 0.89f

    /** Soft-clip knee: identity below this (~-3.1 dBFS), tanh above. */
    const val SOFT_KNEE = 0.70f

    /** Cascade peak up to here needs no preamp headroom (limiter's job). */
    const val FREE_PEAK_DB = 3f
    const val MAX_HEADROOM_DB = 12f

    /** Makeup after the EQ, into the limiter, capped for safety. */
    const val MAX_MAKEUP_DB = 5f
    private const val MAKEUP_FRACTION = 0.75f

    private fun Float.finiteOr(fallback: Float): Float =
        if (isFinite()) this else fallback

    /**
     * Estimated real peak response (dB) of the overlapping cascade.
     * [stackedPeakDb] is DjSmartManager's weighted neighbour sum and
     * [maxBandGainDb] the highest single effective band gain. Breadth
     * (stacked / max, 1 for a lone band, ~2.5 for a broad curve) maps to
     * the measured overlap: lone band peaks at its own gain, a broad
     * +6 dB curve peaks at ~2.95x its band gain in dB (17.7 dB).
     */
    fun estimatedCascadePeakDb(stackedPeakDb: Float, maxBandGainDb: Float): Float {
        val maxBand = maxBandGainDb.finiteOr(0f)
        val stacked = stackedPeakDb.finiteOr(0f)
        if (maxBand <= 0f || stacked <= 0f) return 0f
        val breadth = (stacked / maxBand).coerceIn(1f, 2.5f)
        return maxBand * (1f + 1.3f * (breadth - 1f))
    }

    /**
     * Factor to scale ALL effective band gains by (shape preserved) so
     * the cascade peak equals the highest band gain requested: bass
     * macro +6 dB then really is +6 dB of bass, not +17.7 dB. A lone
     * fader is untouched (factor 1).
     */
    fun overlapCompensationFactor(stackedPeakDb: Float, maxBandGainDb: Float): Float {
        val maxBand = maxBandGainDb.finiteOr(0f)
        if (maxBand <= 0f) return 1f
        val estimated = estimatedCascadePeakDb(stackedPeakDb, maxBand)
        if (estimated <= maxBand) return 1f
        return (maxBand / estimated).coerceIn(0.25f, 1f)
    }

    /** Cascade peak after overlap compensation (~= max band gain). */
    fun compensatedPeakDb(stackedPeakDb: Float, maxBandGainDb: Float): Float =
        estimatedCascadePeakDb(stackedPeakDb, maxBandGainDb) *
            overlapCompensationFactor(stackedPeakDb, maxBandGainDb)

    /**
     * Auto-headroom (dB, positive = amount the preamp turns down) for a
     * compensated cascade peak plus stereo widening (side gain can add
     * peak level; 70% of its dB value is budgeted). Continuous in every
     * input, including across boost 100% (boost is not an input here).
     */
    fun headroomDb(compensatedPeakDb: Float, widen: Float = 1f): Float {
        val widenDb = 20f * log10(widen.finiteOr(1f).coerceIn(1f, 1.5f).toDouble()).toFloat()
        val peak = compensatedPeakDb.finiteOr(0f).coerceAtLeast(0f) + widenDb * 0.7f
        return (peak - FREE_PEAK_DB).coerceIn(0f, MAX_HEADROOM_DB)
    }

    /**
     * Makeup gain (dB) applied after the EQ, before the limiter: gives
     * back most of the headroom as loudness while the limiter holds the
     * ceiling, but never more than [MAX_MAKEUP_DB] and it fades out as
     * boost itself rises (boost already adds the gain). Continuous in
     * boost, so crossing 100% cannot dip or jump.
     */
    fun makeupDb(headroomDb: Float, boostPercent: Float): Float {
        val headroom = headroomDb.finiteOr(0f).coerceIn(0f, MAX_HEADROOM_DB)
        val boostDb = DjSmartManager.boostDb(boostPercent)
        val boostAllowance = (6f - boostDb).coerceAtLeast(0f)
        return minOf(headroom * MAKEUP_FRACTION, MAX_MAKEUP_DB, boostAllowance)
    }

    /** Preamp gain (dB, <= 0) applied to the input, before the EQ. */
    fun preampGainDb(stackedPeakDb: Float, maxBandGainDb: Float, widen: Float = 1f): Float =
        -headroomDb(compensatedPeakDb(stackedPeakDb, maxBandGainDb), widen)

    /** Post-EQ gain (dB): requested boost plus capped makeup. */
    fun postEqGainDb(
        boostPercent: Float,
        stackedPeakDb: Float,
        maxBandGainDb: Float,
        widen: Float = 1f
    ): Float {
        val headroom = headroomDb(compensatedPeakDb(stackedPeakDb, maxBandGainDb), widen)
        return DjSmartManager.boostDb(boostPercent) + makeupDb(headroom, boostPercent)
    }

    /**
     * Net broadband gain (dB) a flat signal sees: boost - headroom +
     * makeup. Flat EQ at 100% is exactly 0 dB; a hot curve at 100% pays
     * only the un-made-up quarter of its headroom instead of clipping.
     */
    fun broadbandGainDb(
        boostPercent: Float,
        stackedPeakDb: Float,
        maxBandGainDb: Float,
        widen: Float = 1f
    ): Float = preampGainDb(stackedPeakDb, maxBandGainDb, widen) +
        postEqGainDb(boostPercent, stackedPeakDb, maxBandGainDb, widen)

    /** Net broadband gain as a percent, for honest panel display. */
    fun effectiveBoostPercent(
        boostPercent: Float,
        stackedPeakDb: Float,
        maxBandGainDb: Float,
        widen: Float = 1f
    ): Float = (100.0 * 10.0.pow(
        broadbandGainDb(boostPercent, stackedPeakDb, maxBandGainDb, widen) / 20.0
    )).toFloat().finiteOr(0f)

    /**
     * Continuous soft clipper: identity up to [SOFT_KNEE], then a tanh
     * knee asymptoting to [CEILING]. Value AND slope are continuous at
     * the knee (slope 1), monotonic everywhere, odd-symmetric, and the
     * output can never reach or exceed the ceiling. This replaces the
     * old discontinuous `ceiling * tanh(x / ceiling)` switch.
     */
    fun softClip(sample: Float): Float {
        val x = sample.finiteOr(0f)
        val magnitude = abs(x)
        if (magnitude <= SOFT_KNEE) return x
        val range = CEILING - SOFT_KNEE
        // Cap a hair under the ceiling: tanh saturates to exactly 1.0
        // in floating point for huge inputs, and the bound must hold.
        val clipped = (SOFT_KNEE + range *
            tanh(((magnitude - SOFT_KNEE) / range).toDouble()).toFloat())
            .coerceAtMost(CEILING * 0.999f)
        return if (x < 0f) -clipped else clipped
    }

    /** Limiter gain-reduction target for a peak envelope (linear). */
    fun limiterTargetGain(envelope: Float): Float {
        val peak = envelope.finiteOr(0f)
        if (peak <= CEILING) return 1f
        return (CEILING / peak).coerceIn(0.05f, 1f)
    }

    private fun smoothStep(edge0: Float, edge1: Float, value: Float): Float {
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * Slow loudness normalisation with NO hard switches: the lift fades
     * in smoothly as the source rises out of silence (-56..-44 dBFS RMS,
     * instead of jumping 0 -> +6 dB at -50) and fades out smoothly as
     * boost is turned below 100% (over -6..0 dB of boost, instead of
     * vanishing in one step at 100%). The lift cap also shrinks with
     * boost and with EQ headroom, so normalisation never stacks a full
     * +6 dB on top of a hot curve into the limiter.
     */
    fun normalizationDb(inputRmsDb: Float, boostPercent: Float, headroomDb: Float = 0f): Float {
        val rms = inputRmsDb.finiteOr(-60f)
        val boostDb = DjSmartManager.boostDb(boostPercent)
        val error = DjSmartManager.NORMALIZATION_TARGET_RMS_DB - rms
        val raw = if (error > 0f) {
            val liftCap = (DjSmartManager.MAX_NORMALIZATION_DB - boostDb * 0.5f -
                headroomDb.finiteOr(0f).coerceAtLeast(0f) * 0.35f).coerceAtLeast(0f)
            (error - 1f).coerceIn(0f, liftCap)
        } else {
            (error + 1f).coerceIn(-3f, 0f)
        }
        val silenceFade = smoothStep(-56f, -44f, rms)
        val boostFade = smoothStep(-6f, 0f, boostDb)
        return raw * silenceFade * boostFade
    }
}
