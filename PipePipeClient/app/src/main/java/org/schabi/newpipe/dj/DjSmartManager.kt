package org.schabi.newpipe.dj

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

/**
 * Smart management for the DJ/EQ system (2026-12-28, Bikash device video:
 * "management ko ekdam achhe se manage karo, smart system design karo").
 *
 * One pure-logic place, used by BOTH the audio processor (what the sound
 * actually does) and the panel (what the user is shown), so the display can
 * never promise something the DSP does not do.
 *
 * When Smart is ON (the default) the user can drag anything anywhere and the
 * system still cannot produce the dangerous hiss/distortion of the old panel:
 *  - band gains are neighbour-smoothed (one fader slammed to +12 no longer
 *    makes a single 12 dB spike) and soft-limited past +/-6 dB;
 *  - bass/treble macros are capped at +/-8 dB instead of +/-12 dB;
 *  - boost is NEVER pulled down by Smart (2026-12-28 loudness fix: the old
 *    dynamic boost ceiling plus full stacked-peak headroom subtracted the
 *    EQ peak twice, so 300% could net ~0 dB and the app sounded quieter
 *    than the phone). 100% = unity, exactly as loud as no DSP; boost only
 *    ADDS gain on top of the phone's existing sound;
 *  - only a small PARTIAL headroom (0 dB up to a 6 dB stacked peak, then
 *    25% of the excess, max 2 dB) is subtracted; the peak limiter catches
 *    actual peaks instead of pre-attenuating everything, and air-band
 *    hiss caps stay.
 * When Smart is OFF the old raw behaviour returns (manual expert mode), but
 * the hard safety chain (ceiling limiter, hiss caps, speaker bass cap) is
 * never disabled: that part is protection, not management.
 */
object DjSmartManager {

    /** Gains up to this pass untouched; beyond it they are soft-compressed. */
    const val SOFT_KNEE_DB = 6f
    /** A raw +12 dB fader becomes about +8.7 dB effective in Smart mode. */
    const val SOFT_SLOPE = 0.45f
    const val SMART_MACRO_CAP_DB = 8f
    /** Stacked EQ peak up to here costs no headroom at all (loudness first). */
    const val HEADROOM_FREE_PEAK_DB = 6f
    /** Beyond that, only this fraction of the excess is subtracted. */
    const val HEADROOM_FRACTION = 0.25f
    const val MAX_PARTIAL_HEADROOM_DB = 2f
    /** Slow loudness-normalisation target (input RMS, dBFS). */
    const val NORMALIZATION_TARGET_RMS_DB = -16f
    const val MAX_NORMALIZATION_DB = 6f

    private fun Float.finiteOr(fallback: Float): Float =
        if (isFinite()) this else fallback

    /** Soft-limit one gain value (dB) in Smart mode; identity when off. */
    fun softLimitGainDb(db: Float, smart: Boolean): Float {
        val value = db.finiteOr(0f).coerceIn(-12f, 12f)
        if (!smart) return value
        val magnitude = abs(value)
        if (magnitude <= SOFT_KNEE_DB) return value
        val limited = SOFT_KNEE_DB + (magnitude - SOFT_KNEE_DB) * SOFT_SLOPE
        return if (value < 0f) -limited else limited
    }

    /**
     * Neighbour-smooth raw fader gains in Smart mode: each band keeps 60%
     * of its own value and takes 20% from each neighbour, so a single
     * extreme fader becomes a gentle hill instead of a spike, while a
     * preset curve (already smooth) is barely changed.
     */
    fun smoothedBandGainDb(raw: FloatArray, index: Int, smart: Boolean): Float {
        if (index !in raw.indices) return 0f
        val own = raw[index].finiteOr(0f)
        if (!smart) return own
        val left = if (index > 0) raw[index - 1].finiteOr(0f) else own
        val right = if (index < raw.lastIndex) raw[index + 1].finiteOr(0f) else own
        return own * 0.6f + left * 0.2f + right * 0.2f
    }

    /** Bass/treble macro cap: +/-8 dB smart, +/-12 dB manual. */
    fun managedMacroDb(db: Float, smart: Boolean): Float {
        val cap = if (smart) SMART_MACRO_CAP_DB else 12f
        return db.finiteOr(0f).coerceIn(-cap, cap)
    }

    /**
     * Real peak gain of overlapping peaking bands: weighted sum around each
     * band (centre 1.0, neighbours 0.5, next 0.25), positive gains only.
     * This is the number auto-headroom subtracts.
     */
    fun stackedPeakDb(effectiveGainsDb: FloatArray): Float {
        var peak = 0f
        for (band in effectiveGainsDb.indices) {
            var stacked = 0f
            for (offset in -2..2) {
                val idx = band + offset
                if (idx in effectiveGainsDb.indices && effectiveGainsDb[idx] > 0f) {
                    stacked += effectiveGainsDb[idx] * when (abs(offset)) {
                        0 -> 1f
                        1 -> 0.5f
                        else -> 0.25f
                    }
                }
            }
            if (stacked > peak) peak = stacked
        }
        return peak.finiteOr(0f)
    }

    /**
     * Boost the DSP actually applies. Smart NEVER reduces the requested
     * boost (loudness-first rule, 2026-12-28): the old ceiling
     * (boost + stacked peak <= 9.5 dB) combined with full-peak headroom
     * subtracted the EQ peak twice and made 300% inaudible. Peak safety is
     * the limiter's job, applied only to actual peaks. [stackedPeakDb] and
     * [smart] stay in the signature so panel/processor share one call.
     */
    fun managedBoostPercent(
        requestedPercent: Float,
        @Suppress("UNUSED_PARAMETER") stackedPeakDb: Float,
        @Suppress("UNUSED_PARAMETER") smart: Boolean
    ): Float = requestedPercent.finiteOr(100f).coerceIn(0f, 300f)

    /**
     * Partial headroom subtracted from broadband gain: 0 dB while the
     * stacked EQ peak is <= 6 dB (every preset), then 25% of the excess,
     * capped at 2 dB (only all-faders-slammed curves pay anything).
     */
    fun partialHeadroomDb(stackedPeakDb: Float): Float {
        val excess = stackedPeakDb.finiteOr(0f) - HEADROOM_FREE_PEAK_DB
        if (excess <= 0f) return 0f
        return (excess * HEADROOM_FRACTION).coerceAtMost(MAX_PARTIAL_HEADROOM_DB)
    }

    /**
     * Broadband output gain in dB: boost on top of unity minus partial
     * headroom. Flat EQ: 100% = 0 dB (same loudness as the phone / no
     * DSP), 200% = +6.0 dB, 300% = +9.5 dB. Turning boost down is exact.
     */
    fun outputGainDb(boostPercent: Float, stackedPeakDb: Float): Float {
        val boost = boostDb(boostPercent)
        if (boost <= 0f) return boost
        return boost - partialHeadroomDb(stackedPeakDb)
    }

    /** Effective boost % after partial headroom, for honest display. */
    fun effectiveBoostPercent(boostPercent: Float, stackedPeakDb: Float): Float =
        (100.0 * 10.0.pow(outputGainDb(boostPercent, stackedPeakDb) / 20.0)).toFloat()

    /**
     * Slow per-source loudness normalisation: quiet sources are lifted
     * toward [NORMALIZATION_TARGET_RMS_DB] RMS, loud sources eased down a
     * little, with a 1 dB deadband so normal music is untouched. The lift
     * shrinks as boost rises (boost already adds the gain) and never
     * fights a user who turned boost below 100% on purpose.
     */
    fun normalizationDb(inputRmsDb: Float, boostPercent: Float): Float {
        val rms = inputRmsDb.finiteOr(-60f)
        if (rms < -50f) return 0f // silence/pause: hold, never pump hiss up
        val boost = boostDb(boostPercent)
        if (boost < 0f) return 0f
        val error = NORMALIZATION_TARGET_RMS_DB - rms
        if (abs(error) <= 1f) return 0f
        val liftCap = (MAX_NORMALIZATION_DB - boost * 0.5f).coerceAtLeast(0f)
        return if (error > 0f) (error - 1f).coerceAtMost(liftCap)
        else (error + 1f).coerceAtLeast(-3f)
    }

    /** dB value of a boost percent (100% = 0 dB, 300% = about +9.5 dB). */
    fun boostDb(percent: Float): Float {
        val value = percent.finiteOr(100f)
        if (value <= 0f) return -60f
        return (20.0 * log10(value.toDouble() / 100.0)).toFloat()
    }

    /**
     * True when nothing audible is being asked for: flat faders, neutral
     * macros, unity boost, no widening. Smart mode auto-bypasses the DSP
     * then (zero cost, untouched audio) and auto-enables it the moment any
     * control leaves neutral.
     */
    fun hasAudibleEffect(
        bandGainDb: FloatArray,
        bassDb: Float,
        trebleDb: Float,
        widen: Float,
        boostPercent: Float
    ): Boolean {
        if (abs(bassDb.finiteOr(0f)) > 0.05f) return true
        if (abs(trebleDb.finiteOr(0f)) > 0.05f) return true
        if (abs(widen.finiteOr(1f) - 1f) > 0.005f) return true
        if (abs(boostPercent.finiteOr(100f) - 100f) > 0.5f) return true
        for (gain in bandGainDb) if (abs(gain.finiteOr(0f)) > 0.05f) return true
        return false
    }
}
